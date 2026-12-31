package com.realnews.droid.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regex-based full-text extraction, ported from RNReadabilityExtractor:
 * og:title/og:image, article body candidates and substantive paragraphs.
 */
public final class Readability {

    public static final class Article {
        public String title;
        public String leadImageURL;
        public String contentHTML;
    }

    private Readability() {
    }

    private static final int MIN_PARAGRAPH_TEXT = 25;

    public static Article extract(String rawHtml, String baseURL) {
        Article res = new Article();
        if (rawHtml == null || rawHtml.length() == 0) return res;

        // Title
        String ogTitle = firstMatch(rawHtml,
                "<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']", 1);
        if (ogTitle == null) {
            ogTitle = firstMatch(rawHtml,
                    "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+property=[\"']og:title[\"']", 1);
        }
        if (ogTitle == null) {
            ogTitle = firstMatch(rawHtml, "<title[^>]*>([^<]+)</title>", 1);
        }
        res.title = ogTitle == null ? "" : HtmlUtil.unescapeHtml(ogTitle).trim();

        // Lead image
        String leadImg = firstMatch(rawHtml,
                "<meta[^>]+property=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']", 1);
        if (leadImg == null) {
            leadImg = firstMatch(rawHtml,
                    "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+property=[\"']og:image[\"']", 1);
        }
        if (leadImg == null) {
            leadImg = firstMatch(rawHtml,
                    "<meta[^>]+name=[\"']twitter:image[\"'][^>]+content=[\"']([^\"']+)[\"']", 1);
        }
        if (leadImg != null) {
            res.leadImageURL = resolveUrl(leadImg, baseURL);
        }

        // Strip non-content blocks
        String html = rawHtml;
        html = removeAll(html, "<!--[\\s\\S]*?-->");
        html = removeAll(html, "<script[\\s\\S]*?</script>");
        html = removeAll(html, "<style[\\s\\S]*?</style>");
        html = removeAll(html, "<noscript[\\s\\S]*?</noscript>");
        html = removeAll(html, "<header[\\s\\S]*?</header>");
        html = removeAll(html, "<footer[\\s\\S]*?</footer>");
        html = removeAll(html, "<nav[\\s\\S]*?</nav>");
        html = removeAll(html, "<aside[\\s\\S]*?</aside>");
        html = removeAll(html, "<form[\\s\\S]*?</form>");
        html = removeAll(html, "<svg[\\s\\S]*?</svg>");
        html = removeAll(html, "<button[\\s\\S]*?</button>");
        html = removeAll(html, "<iframe[\\s\\S]*?</iframe>");

        // Article container candidates
        String candidate = firstMatch(html, "<article[^>]*>([\\s\\S]*?)</article>", 1);
        if (candidate == null || candidate.length() < 200) {
            candidate = firstMatch(html,
                    "<div[^>]+(?:class|id)=[\"'][^\"']*(?:article-body|story-body|entry-content|post-body"
                            + "|art-body|content-article|article__body|article__text|article-text"
                            + "|b-article__body)[^\"']*[\"'][^>]*>([\\s\\S]*?)</div>", 1);
            if (candidate != null && candidate.length() < 200) candidate = null;
        }

        StringBuilder clean = new StringBuilder();
        if (res.leadImageURL != null && res.leadImageURL.length() > 0
                && !res.leadImageURL.toLowerCase().endsWith(".svg")) {
            clean.append("<p><img src=\"").append(HtmlUtil.escapeHtml(res.leadImageURL))
                    .append("\" class=\"lead-image\" alt=\"\" onerror=\"this.style.display='none'\"/></p>\n");
        }

        String source = candidate != null ? candidate : html;
        List<String> paragraphs = new ArrayList<String>();
        Matcher pm = Pattern.compile("<p[^>]*>([\\s\\S]*?)</p>", Pattern.CASE_INSENSITIVE).matcher(source);
        while (pm.find()) {
            String inner = pm.group(1);
            String plain = HtmlUtil.stripHtml(inner);
            if (plain.length() >= MIN_PARAGRAPH_TEXT || inner.toLowerCase().contains("<img")) {
                inner = removeAll(inner, "<svg[\\s\\S]*?</svg>");
                inner = removeAll(inner, "<button[\\s\\S]*?</button>");
                inner = absolutizeImages(inner, baseURL);
                paragraphs.add(inner);
            }
        }

        for (String p : paragraphs) {
            clean.append("<p>").append(p).append("</p>\n");
        }

        if (paragraphs.isEmpty()) {
            if (candidate != null) clean.append(candidate);
        }

        res.contentHTML = clean.toString();
        return res;
    }

    private static String absolutizeImages(String html, String baseURL) {
        if (html == null || baseURL == null || !html.contains("<img")) return html;
        Matcher m = Pattern.compile("<img[^>]+src=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String abs = resolveUrl(m.group(1), baseURL);
            String replaced = m.group().replace(m.group(1), abs.replace("$", "$$"));
            m.appendReplacement(sb, Matcher.quoteReplacement(replaced));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String resolveUrl(String rel, String base) {
        if (rel == null) return "";
        String r = rel.trim();
        if (r.startsWith("http://") || r.startsWith("https://") || r.startsWith("data:")) return r;
        return Http.resolveUrl(base, r);
    }

    private static String removeAll(String s, String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(s).replaceAll("");
    }

    private static String firstMatch(String s, String regex, int group) {
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(s);
        if (m.find() && m.groupCount() >= group) return m.group(group);
        return null;
    }
}
