package com.realnews.droid.core;

import java.util.HashMap;
import java.util.Map;

/**
 * HTML helpers: entity tables, tag stripping, plain-text detection and
 * relative date formatting. Ported from RNUtils with additions needed by
 * the Android reader (e.g. plain-text feeds like the CBR currency feed).
 */
public final class HtmlUtil {

    private HtmlUtil() {
    }

    /** Well-known HTML named entities that frequently appear undeclared in feeds. */
    private static final Map<String, String> NAMED_ENTITIES = new HashMap<String, String>();

    static {
        String[][] pairs = {
                {"amp", "&"}, {"lt", "<"}, {"gt", ">"}, {"quot", "\""}, {"apos", "'"},
                {"nbsp", "\u00A0"}, {"iexcl", "\u00A1"}, {"cent", "\u00A2"}, {"pound", "\u00A3"},
                {"curren", "\u00A4"}, {"yen", "\u00A5"}, {"brvbar", "\u00A6"}, {"sect", "\u00A7"},
                {"uml", "\u00A8"}, {"copy", "\u00A9"}, {"ordf", "\u00AA"}, {"laquo", "\u00AB"},
                {"not", "\u00AC"}, {"shy", "\u00AD"}, {"reg", "\u00AE"}, {"macr", "\u00AF"},
                {"deg", "\u00B0"}, {"plusmn", "\u00B1"}, {"sup2", "\u00B2"}, {"sup3", "\u00B3"},
                {"acute", "\u00B4"}, {"micro", "\u00B5"}, {"para", "\u00B6"}, {"middot", "\u00B7"},
                {"cedil", "\u00B8"}, {"sup1", "\u00B9"}, {"ordm", "\u00BA"}, {"raquo", "\u00BB"},
                {"frac14", "\u00BC"}, {"frac12", "\u00BD"}, {"frac34", "\u00BE"}, {"iquest", "\u00BF"},
                {"Agrave", "\u00C0"}, {"Aacute", "\u00C1"}, {"Acirc", "\u00C2"}, {"Atilde", "\u00C3"},
                {"Auml", "\u00C4"}, {"Aring", "\u00C5"}, {"AElig", "\u00C6"}, {"Ccedil", "\u00C7"},
                {"Egrave", "\u00C8"}, {"Eacute", "\u00C9"}, {"Ecirc", "\u00CA"}, {"Euml", "\u00CB"},
                {"Igrave", "\u00CC"}, {"Iacute", "\u00CD"}, {"Icirc", "\u00CE"}, {"Iuml", "\u00CF"},
                {"ETH", "\u00D0"}, {"Ntilde", "\u00D1"}, {"Ograve", "\u00D2"}, {"Oacute", "\u00D3"},
                {"Ocirc", "\u00D4"}, {"Otilde", "\u00D5"}, {"Ouml", "\u00D6"}, {"times", "\u00D7"},
                {"Oslash", "\u00D8"}, {"Ugrave", "\u00D9"}, {"Uacute", "\u00DA"}, {"Ucirc", "\u00DB"},
                {"Uuml", "\u00DC"}, {"Yacute", "\u00DD"}, {"THORN", "\u00DE"}, {"szlig", "\u00DF"},
                {"agrave", "\u00E0"}, {"aacute", "\u00E1"}, {"acirc", "\u00E2"}, {"atilde", "\u00E3"},
                {"auml", "\u00E4"}, {"aring", "\u00E5"}, {"aelig", "\u00E6"}, {"ccedil", "\u00E7"},
                {"egrave", "\u00E8"}, {"eacute", "\u00E9"}, {"ecirc", "\u00EA"}, {"euml", "\u00EB"},
                {"igrave", "\u00EC"}, {"iacute", "\u00ED"}, {"icirc", "\u00EE"}, {"iuml", "\u00EF"},
                {"eth", "\u00F0"}, {"ntilde", "\u00F1"}, {"ograve", "\u00F2"}, {"oacute", "\u00F3"},
                {"ocirc", "\u00F4"}, {"otilde", "\u00F5"}, {"ouml", "\u00F6"}, {"divide", "\u00F7"},
                {"oslash", "\u00F8"}, {"ugrave", "\u00F9"}, {"uacute", "\u00FA"}, {"ucirc", "\u00FB"},
                {"uuml", "\u00FC"}, {"yacute", "\u00FD"}, {"thorn", "\u00FE"}, {"yuml", "\u00FF"},
                {"OElig", "\u0152"}, {"oelig", "\u0153"}, {"Scaron", "\u0160"}, {"scaron", "\u0161"},
                {"Yuml", "\u0178"}, {"fnof", "\u0192"}, {"circ", "\u02C6"}, {"tilde", "\u02DC"},
                {"Alpha", "\u0391"}, {"Beta", "\u0392"}, {"Gamma", "\u0393"}, {"Delta", "\u0394"},
                {"Epsilon", "\u0395"}, {"Zeta", "\u0396"}, {"Eta", "\u0397"}, {"Theta", "\u0398"},
                {"Iota", "\u0399"}, {"Kappa", "\u039A"}, {"Lambda", "\u039B"}, {"Mu", "\u039C"},
                {"Nu", "\u039D"}, {"Xi", "\u039E"}, {"Omicron", "\u039F"}, {"Pi", "\u03A0"},
                {"Rho", "\u03A1"}, {"Sigma", "\u03A3"}, {"Tau", "\u03A4"}, {"Upsilon", "\u03A5"},
                {"Phi", "\u03A6"}, {"Chi", "\u03A7"}, {"Psi", "\u03A8"}, {"Omega", "\u03A9"},
                {"alpha", "\u03B1"}, {"beta", "\u03B2"}, {"gamma", "\u03B3"}, {"delta", "\u03B4"},
                {"epsilon", "\u03B5"}, {"zeta", "\u03B6"}, {"eta", "\u03B7"}, {"theta", "\u03B8"},
                {"iota", "\u03B9"}, {"kappa", "\u03BA"}, {"lambda", "\u03BB"}, {"mu", "\u03BC"},
                {"nu", "\u03BD"}, {"xi", "\u03BE"}, {"omicron", "\u03BF"}, {"pi", "\u03C0"},
                {"rho", "\u03C1"}, {"sigmaf", "\u03C2"}, {"sigma", "\u03C3"}, {"tau", "\u03C4"},
                {"upsilon", "\u03C5"}, {"phi", "\u03C6"}, {"chi", "\u03C7"}, {"psi", "\u03C8"},
                {"omega", "\u03C9"}, {"thetasym", "\u03D1"}, {"upsih", "\u03D2"}, {"piv", "\u03D6"},
                {"ensp", "\u2002"}, {"emsp", "\u2003"}, {"thinsp", "\u2009"}, {"zwnj", "\u200C"},
                {"zwj", "\u200D"}, {"lrm", "\u200E"}, {"rlm", "\u200F"}, {"ndash", "\u2013"},
                {"mdash", "\u2014"}, {"lsquo", "\u2018"}, {"rsquo", "\u2019"}, {"sbquo", "\u201A"},
                {"ldquo", "\u201C"}, {"rdquo", "\u201D"}, {"bdquo", "\u201E"}, {"dagger", "\u2020"},
                {"Dagger", "\u2021"}, {"bull", "\u2022"}, {"hellip", "\u2026"}, {"permil", "\u2030"},
                {"prime", "\u2032"}, {"Prime", "\u2033"}, {"lsaquo", "\u2039"}, {"rsaquo", "\u203A"},
                {"oline", "\u203E"}, {"frasl", "\u2044"}, {"euro", "\u20AC"}, {"image", "\u2111"},
                {"weierp", "\u2118"}, {"real", "\u211C"}, {"trade", "\u2122"}, {"ALEFSYM", "\u2135"},
                {"larr", "\u2190"}, {"uarr", "\u2191"}, {"rarr", "\u2192"}, {"darr", "\u2193"},
                {"harr", "\u2194"}, {"crarr", "\u2195"}, {"lArr", "\u21D0"}, {"uArr", "\u21D1"},
                {"rArr", "\u21D2"}, {"dArr", "\u21D3"}, {"hArr", "\u21D4"}, {"forall", "\u2200"},
                {"part", "\u2202"}, {"exist", "\u2203"}, {"empty", "\u2205"}, {"nabla", "\u2207"},
                {"isin", "\u2208"}, {"notin", "\u2209"}, {"ni", "\u220B"}, {"prod", "\u220F"},
                {"sum", "\u2211"}, {"minus", "\u2212"}, {"lowast", "\u2217"}, {"radic", "\u221A"},
                {"prop", "\u221D"}, {"infin", "\u221E"}, {"ang", "\u2220"}, {"and", "\u2227"},
                {"or", "\u2228"}, {"cap", "\u2229"}, {"cup", "\u222A"}, {"int", "\u222B"},
                {"there4", "\u2234"}, {"sim", "\u223C"}, {"cong", "\u2245"}, {"asymp", "\u2248"},
                {"ne", "\u2260"}, {"equiv", "\u2261"}, {"le", "\u2264"}, {"ge", "\u2265"},
                {"sub", "\u2282"}, {"sup", "\u2283"}, {"nsub", "\u2284"}, {"sube", "\u2286"},
                {"supe", "\u2287"}, {"oplus", "\u2295"}, {"otimes", "\u2297"}, {"perp", "\u22A5"},
                {"sdot", "\u22C5"}, {"lceil", "\u2308"}, {"rceil", "\u2309"}, {"lfloor", "\u230A"},
                {"rfloor", "\u230B"}, {"lang", "\u2329"}, {"rang", "\u232A"}, {"loz", "\u25CA"},
                {"spades", "\u2660"}, {"clubs", "\u2663"}, {"hearts", "\u2665"}, {"diams", "\u2666"},
        };
        for (String[] p : pairs) NAMED_ENTITIES.put(p[0], p[1]);
    }

    /** Returns the replacement character for a named entity, or null if unknown. */
    public static String namedEntity(String name) {
        return NAMED_ENTITIES.get(name);
    }

    public static boolean isKnownEntity(String name) {
        return NAMED_ENTITIES.containsKey(name);
    }

    /** Decode &amp;name; / &amp;#123; / &amp;#x1F; sequences to their characters. */
    public static String unescapeHtml(String s) {
        if (s == null || s.indexOf('&') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < n) {
                int semi = s.indexOf(';', i + 2);
                if (semi > i && semi - i <= 12) {
                    String body = s.substring(i + 1, semi);
                    String rep = null;
                    if (body.length() >= 2 && body.charAt(0) == '#') {
                        try {
                            if (body.charAt(1) == 'x' || body.charAt(1) == 'X') {
                                rep = new String(Character.toChars(Integer.parseInt(body.substring(2), 16)));
                            } else {
                                rep = new String(Character.toChars(Integer.parseInt(body.substring(1))));
                            }
                        } catch (NumberFormatException ignore) {
                        }
                    } else {
                        rep = NAMED_ENTITIES.get(body);
                    }
                    if (rep != null) {
                        sb.append(rep);
                        i = semi + 1;
                        continue;
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static String removeAll(String s, String regex) {
        return java.util.regex.Pattern.compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(s).replaceAll("");
    }

    /** Remove all HTML tags and decode entities; collapses whitespace. */
    public static String stripHtml(String html) {
        if (html == null || html.length() == 0) return "";
        String s = removeAll(html, "<script[\\s\\S]*?</script>");
        s = removeAll(s, "<style[\\s\\S]*?</style>");
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0, n = s.length();
        boolean inTag = false;
        boolean lastWasSpace = true; // trim leading
        while (i < n) {
            char c = s.charAt(i);
            if (c == '<') {
                inTag = true;
                if (!lastWasSpace) { sb.append(' '); lastWasSpace = true; }
                i++;
            } else if (c == '>') {
                inTag = false;
                i++;
            } else {
                if (!inTag) {
                    if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                        if (!lastWasSpace) { sb.append(' '); lastWasSpace = true; }
                    } else {
                        sb.append(c);
                        lastWasSpace = false;
                    }
                }
                i++;
            }
        }
        return unescapeHtml(sb.toString()).trim();
    }

    /** Escape text so it can be embedded inside HTML markup. */
    public static String escapeHtml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '&': sb.append("&amp;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * The SAX parser decodes entities, so feed HTML reaches the reader with
     * bare ampersands and decoded &lt;/&gt;. Re-escape only ampersands that
     * do not start a valid entity reference, keeping tags intact.
     */
    public static String reescapeAmps(String s) {
        if (s == null || s.indexOf('&') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length() + 16);
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i && semi - i <= 11) {
                    String body = s.substring(i + 1, semi);
                    boolean valid;
                    if (body.length() > 0 && body.charAt(0) == '#') {
                        valid = true;
                    } else {
                        valid = NAMED_ENTITIES.containsKey(body)
                                || body.equals("amp") || body.equals("lt") || body.equals("gt")
                                || body.equals("quot") || body.equals("apos");
                    }
                    if (valid) {
                        sb.append(s, i, semi + 1);
                        i = semi + 1;
                        continue;
                    }
                }
                sb.append("&amp;");
                i++;
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * Remove target="_blank" attributes from links. Old WebViews silently
     * swallow clicks on such links (no onCreateWindow by default), which
     * made Habr's "Читать далее" dead; with the attribute gone the tap
     * reaches shouldOverrideUrlLoading and opens the browser.
     */
    public static String stripTargetBlank(String html) {
        if (html == null || html.indexOf("target") < 0) return html;
        return html.replaceAll("(?i)\\s+target\\s*=\\s*([\"'])_blank\\1", "");
    }

    /**
     * True when the content contains no HTML markup at all, i.e. it is plain
     * text where line breaks are meaningful (e.g. the CBR currency feed lists
     * one currency per line). Only &lt; starting a tag counts; stray bare "<3"
     * is not treated as markup when not followed by a letter, /, or !.
     */
    public static boolean isPlainTextContent(String s) {
        if (s == null) return true;
        for (int i = 0, n = s.length(); i < n; i++) {
            if (s.charAt(i) == '<' && i + 1 < n) {
                char next = s.charAt(i + 1);
                if (next == '!' || next == '/' || Character.isLetter(next)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Collapse all whitespace runs into single spaces (used for cleaned titles). */
    public static String cleanString(String s) {
        if (s == null || s.length() == 0) return "";
        String stripped = stripHtml(s);
        return stripped;
    }

    /** Trim + collapse whitespace without touching tags. */
    public static String trimAndCollapse(String s) {
        if (s == null || s.length() == 0) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean ws = false;
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                ws = true;
                i++;
            } else {
                if (ws && sb.length() > 0) sb.append(' ');
                ws = false;
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        double b = bytes;
        if (b < 1024) return bytes + " B";
        if (b < 1024 * 1024) return String.format("%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format("%.1f MB", b / (1024.0 * 1024.0));
        return String.format("%.2f GB", b / (1024.0 * 1024.0 * 1024.0));
    }

    /** English relative date ("5m ago"); localized variants are built in the UI. */
    public static String relativeDate(long epochMillis) {
        long delta = System.currentTimeMillis() - epochMillis;
        if (delta < 0) delta = 0;
        long sec = delta / 1000;
        if (sec < 60) return "Just now";
        if (sec < 3600) return (sec / 60) + "m ago";
        if (sec < 86400) return (sec / 3600) + "h ago";
        if (sec < 86400 * 7) return (sec / 86400) + "d ago";
        java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT);
        return df.format(new java.util.Date(epochMillis));
    }
}
