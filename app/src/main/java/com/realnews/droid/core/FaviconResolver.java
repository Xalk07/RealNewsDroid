package com.realnews.droid.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the best favicon for a site.
 *
 * Quality-first resolution (the "no feed may end up with a worse icon than
 * before" rule): instead of returning the first icon declaration found, all
 * candidates are collected -
 *
 *   - every <link rel="icon|shortcut icon"> declaration with its sizes
 *     attribute,
 *   - apple-touch-icons (at least 180px in practice),
 *   - the last-resort scan for any favicon-like URL in the page code
 *     (klgd.ru points at /bitrix/templates/.../favicon_klgd.png this way),
 *   - the /favicon.ico guess and the Yandex/Google favicon mirrors (added
 *     by the caller),
 *
 * then every candidate is downloaded and measured by its REAL pixel size
 * (parsed straight from the image bytes), and the largest one wins. A
 * previously saved icon participates in the same comparison, so an upgrade
 * can only improve a feed's icon, never degrade it.
 *
 * Pure Java so it runs in the JVM test suite.
 */
public final class FaviconResolver {

    private FaviconResolver() {
    }

    /** One downloadable icon candidate. */
    public static final class Candidate {
        public final String url;
        /** Declared pixel width from the sizes attribute (0 = unknown). */
        public final int declared;
        /** True for the Yandex/Google mirror services. */
        public final boolean mirror;

        public Candidate(String url, int declared, boolean mirror) {
            this.url = url;
            this.declared = declared;
            this.mirror = mirror;
        }
    }

    private static final Pattern LINK_TAG =
            Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern REL_ICON = Pattern.compile(
            "rel\\s*=\\s*[\"'](?:shortcut\\s+icon|icon|apple-touch-icon|apple-touch-icon-precomposed|mask-icon)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF = Pattern.compile(
            "href\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern SIZES_ATTR = Pattern.compile(
            "sizes\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern SVG_TYPE = Pattern.compile(
            "type\\s*=\\s*[\"']image/svg\\+xml[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern IS_ICON_URL = Pattern.compile(
            "\\.ico|\\.png|\\.gif|\\.jpe?g|\\.svg|\\.webp|favicon", Pattern.CASE_INSENSITIVE);
    /**
     * Last-resort scan: any href/src/content whose URL mentions a favicon
     * (favicon_klgd.png, /favicon.ico, ...), whatever element carries it.
     */
    private static final Pattern ANY_ICON_REF = Pattern.compile(
            "(?:href|src|content)\\s*=\\s*[\"']([^\"'\\s]*(?:favicon|\\.ico)[^\"'\\s]*)[\"']",
            Pattern.CASE_INSENSITIVE);

    /** Icons above this pixel width are considered perfect; stop searching. */
    public static final int PERFECT_SIZE = 256;

    // Service bases are package-static so the JVM test suite can point them
    // at a local server; production uses the real mirrors.
    static String yandexFaviconBase = "https://favicon.yandex.net/favicon/";
    static String googleFaviconBase = "https://www.google.com/s2/favicons?domain=";

    /**
     * Download the page and return the icon URL it declares (the largest
     * declared candidate), or null when the page is unreachable or declares
     * nothing usable.
     */
    public static String findIconLink(String pageUrl, int timeoutSeconds) {
        Http.Response resp = Http.getBounded(pageUrl, timeoutSeconds, timeoutSeconds + 8L);
        if (resp.error != null || resp.status < 200 || resp.status >= 400
                || resp.body == null || resp.body.length < 1) {
            return null;
        }
        String html = FeedParser.decodeBytes(resp.body);
        return findIconLinkInHtml(html, pageUrl);
    }

    /** The best (largest declared) candidate from one page's HTML. */
    public static String findIconLinkInHtml(String html, String baseUrl) {
        List<Candidate> all = collectCandidates(html, baseUrl);
        return all.isEmpty() ? null : all.get(0).url;
    }

    /**
     * All icon candidates one page declares, best-declared first:
     * rel="icon" declarations ordered by their sizes attribute, with
     * apple-touch-icons counted as at least 180px. SVG declarations are
     * skipped (BitmapFactory cannot decode them). When nothing standard is
     * declared, the whole-page favicon scan runs as a size-unknown
     * candidate.
     */
    public static List<Candidate> collectCandidates(String html, String baseUrl) {
        List<Candidate> out = new ArrayList<Candidate>();
        if (html == null || html.length() == 0) return out;

        List<Candidate> declared = new ArrayList<Candidate>();
        Matcher tags = LINK_TAG.matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            if (SVG_TYPE.matcher(tag).find()) continue; // undecodable on device
            Matcher rel = REL_ICON.matcher(tag);
            if (!rel.find()) continue;
            Matcher href = HREF.matcher(tag);
            if (!href.find()) continue;
            String raw = href.group(1).trim();
            if (raw.length() == 0 || raw.startsWith("data:")) continue;
            String abs = Http.resolveUrl(baseUrl, raw);
            if (!IS_ICON_URL.matcher(abs).find()) continue;

            int size = declaredSize(tag);
            boolean apple = tag.toLowerCase(Locale.US).contains("apple-touch");
            if (apple && size < 180) size = 180;
            declared.add(new Candidate(abs, size, false));
        }

        if (declared.isEmpty()) {
            // Some sites ship their icon with no standard rel attribute at
            // all; scan every referenced URL for favicon-like names.
            Matcher any = ANY_ICON_REF.matcher(html);
            while (any.find()) {
                String raw = any.group(1).trim();
                if (raw.length() == 0 || raw.startsWith("data:")) continue;
                out.add(new Candidate(Http.resolveUrl(baseUrl, raw), 0, false));
                break;
            }
            return out;
        }

        // Largest declared first; Collections.sort is stable, so among equal
        // declared sizes the earlier declaration keeps priority.
        Collections.sort(declared, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return Integer.compare(b.declared, a.declared);
            }
        });
        out.addAll(declared);
        return out;
    }

    /** Max numeric width from a sizes="16x16 192x192 …/any" attribute. */
    private static int declaredSize(String tag) {
        Matcher m = SIZES_ATTR.matcher(tag);
        if (!m.find()) return 0;
        int best = 0;
        for (String tok : m.group(1).trim().split("\\s+")) {
            if (tok.equalsIgnoreCase("any")) {
                best = Math.max(best, PERFECT_SIZE);
                continue;
            }
            int x = tok.indexOf('x');
            if (tok.indexOf('X') >= 0 && (x < 0 || tok.indexOf('X') < x)) x = tok.indexOf('X');
            if (x <= 0) continue;
            try {
                best = Math.max(best, Integer.parseInt(tok.substring(0, x).trim()));
            } catch (NumberFormatException ignore) {
            }
        }
        // Declared sizes are only an ordering hint; cap like imageScore so
        // a "sizes=512x512" lie cannot distort the comparison.
        return Math.min(best, PERFECT_SIZE);
    }

    // ------------------------------------------------------------- measuring

    /**
     * The real pixel size of an image, parsed straight from its bytes
     * (PNG, GIF, JPEG, BMP, ICO - largest frame - and WEBP). Capped at
     * PERFECT_SIZE so a mis-declared photo can never masquerade as a
     * favicon. Returns 0 for SVG and unknown formats.
     */
    public static int imageScore(byte[] b) {
        if (b == null || b.length < 8) return 0;
        int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
        try {
            if (b0 == 0x89 && b1 == 0x50) return pngSize(b);      // PNG
            if (b0 == 'G' && b1 == 'I') return gifSize(b);        // GIF
            if (b0 == 0xFF && b1 == 0xD8) return jpegSize(b);     // JPEG
            if (b0 == 'B' && b1 == 'M') return bmpSize(b);        // BMP
            if (b0 == 0x00 && b1 == 0x00) return icoSize(b);      // ICO
            if (b0 == 'R' && b1 == 'I') return webpSize(b);       // WEBP
        } catch (Throwable ignore) {
        }
        return 0;
    }

    private static int cap(int w, int h) {
        int m = Math.max(w, h);
        return Math.min(m, PERFECT_SIZE);
    }

    private static int pngSize(byte[] b) {
        if (b.length < 24) return 0;
        return cap(be32(b, 16), be32(b, 20));
    }

    private static int gifSize(byte[] b) {
        if (b.length < 10) return 0;
        return cap(le16(b, 6), le16(b, 8));
    }

    private static int bmpSize(byte[] b) {
        if (b.length < 26) return 0;
        return cap(le32(b, 18), le32(b, 22));
    }

    /** ICO: the largest frame in the directory (0 means 256). */
    private static int icoSize(byte[] b) {
        if (b.length < 8 || le16(b, 2) != 1) return 0;
        int count = le16(b, 4);
        int best = 0;
        for (int i = 0; i < count; i++) {
            int off = 6 + i * 16;
            if (off + 2 >= b.length) break;
            int w = b[off] & 0xFF;
            if (w == 0) w = 256;
            best = Math.max(best, w);
        }
        return Math.min(best, PERFECT_SIZE);
    }

    private static int jpegSize(byte[] b) {
        int n = b.length;
        int i = 2;
        while (i + 9 < n) {
            if (b[i] != (byte) 0xFF) {
                i++;
                continue;
            }
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
                continue;
            }
            if (marker == 0xD9) break; // EOI without SOF
            if (i + 3 >= n) break;
            int segLen = ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
            boolean sof = (marker >= 0xC0 && marker <= 0xC3)
                    || (marker >= 0xC5 && marker <= 0xC7)
                    || (marker >= 0xC9 && marker <= 0xCB)
                    || (marker >= 0xCD && marker <= 0xCF);
            if (sof) {
                if (i + 8 < n) {
                    int h = ((b[i + 5] & 0xFF) << 8) | (b[i + 6] & 0xFF);
                    int w = ((b[i + 7] & 0xFF) << 8) | (b[i + 8] & 0xFF);
                    return cap(w, h);
                }
                break;
            }
            i += 2 + segLen;
        }
        return 0;
    }

    private static int webpSize(byte[] b) {
        // RIFF....WEBP
        if (b.length < 30) return 0;
        String fourcc = new String(b, 12, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
        if (fourcc.equals("VP8X")) {
            // 24-bit little-endian width-1 at payload offset 4, height-1 at 7
            int w = ((b[24] & 0xFF) | ((b[25] & 0xFF) << 8) | ((b[26] & 0xFF) << 16)) + 1;
            int h = ((b[27] & 0xFF) | ((b[28] & 0xFF) << 8) | ((b[29] & 0xFF) << 16)) + 1;
            return cap(w, h);
        }
        if (fourcc.equals("VP8L")) {
            // 1-byte signature then 32 bits: 14 width-1, 14 height-1
            long v = (b[21] & 0xFFL) | ((b[22] & 0xFFL) << 8)
                    | ((b[23] & 0xFFL) << 16) | ((b[24] & 0xFFL) << 24);
            return cap((int) ((v & 0x3FFF) + 1), (int) (((v >> 14) & 0x3FFF) + 1));
        }
        if (fourcc.equals("VP8 ")) {
            // 3-byte frame tag, 3-byte sync 0x9D012A, then 14-bit sizes
            int off = 20 + 6;
            if (off + 3 < b.length) {
                return cap(le16(b, off) & 0x3FFF, le16(b, off + 2) & 0x3FFF);
            }
        }
        return 0;
    }

    private static int be32(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static int le16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static int le32(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    // ------------------------------------------------------ content checking

    /**
     * Sniff the first bytes of a downloaded icon candidate. Servers answer
     * failed /favicon.ico requests with "200 + HTML error page" too, and
     * that must not be mistaken for a working icon.
     */
    public static boolean looksLikeImageBytes(byte[] body) {
        if (body == null || body.length < 4) return false;
        int b0 = body[0] & 0xFF, b1 = body[1] & 0xFF;
        if (b0 == 0x00 && b1 == 0x00) return true;   // ICO
        if (b0 == 0x89 && b1 == 0x50) return true;   // PNG
        if (b0 == 0xFF && b1 == 0xD8) return true;   // JPEG
        if (b0 == 'G' && b1 == 'I') return true;     // GIF
        if (b0 == 'B' && b1 == 'M') return true;     // BMP
        if (b0 == 'R' && b1 == 'I') return true;     // WEBP (RIFF)
        String head = new String(body, 0, Math.min(1024, body.length),
                java.nio.charset.StandardCharsets.ISO_8859_1).toLowerCase(Locale.US);
        return head.contains("<svg");
    }

    // ------------------------------------------------------ mirror services

    /**
     * Favicon mirror services, best first. These know a site's icon even
     * when the site itself hides it behind anti-bot protection or serves a
     * page without any <link rel="icon"> to non-browser clients - the exact
     * klgd.ru situation. Yandex comes first: it is the most reliably
     * reachable service for Russian-language sites (verified: it serves
     * www.klgd.ru's PNG).
     */
    public static List<String> serviceIconCandidates(String host) {
        List<String> out = new ArrayList<String>(2);
        if (host == null || host.length() == 0) return out;
        out.add(yandexFaviconBase + host);
        out.add(googleFaviconBase + host + "&sz=64");
        return out;
    }

    /** Extract the host (with optional port) from an absolute URL. */
    public static String hostOf(String url) {
        if (url == null) return null;
        int schemeEnd = url.indexOf("://");
        if (schemeEnd <= 0) return null;
        String rest = url.substring(schemeEnd + 3);
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String host = rest.substring(0, end);
        return host.length() > 0 ? host : null;
    }
}
