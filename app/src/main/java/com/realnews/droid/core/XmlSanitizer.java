package com.realnews.droid.core;

/**
 * Repairs the broken XML that real-world feeds emit, which is what made the
 * original iOS app fail with "NSXMLParserErrorDomain error". This is the
 * Android replacement for the libxml2-based RNRecoverFeedXML recovery pass,
 * extended with the defects NSXMLParser choked on:
 *
 *   - UTF-8/UTF-16 byte order marks (handled in FeedParser.decodeBytes)
 *   - undeclared HTML entities (&nbsp; &mdash; ...), fatal in strict XML
 *   - bare ampersands in URLs ("...?a=1&b=2"), fatal in strict XML
 *   - control characters illegal in XML 1.0
 *   - truncated documents (connection cut mid-item)
 *   - stray junk before the XML declaration
 *
 * All transforms are no-ops for well-formed XML except that they copy the
 * string once; CDATA sections are never modified.
 */
public final class XmlSanitizer {

    private XmlSanitizer() {
    }

    /**
     * Full repair pass. Returns sanitized XML text, or null when the input
     * does not look like an XML document at all.
     */
    public static String sanitize(String xml) {
        if (xml == null || xml.length() == 0) return null;

        // 1. Strip a leading BOM if it survived byte decoding (U+FEFF).
        if (xml.charAt(0) == '\uFEFF') xml = xml.substring(1);

        // 2. Drop leading junk before the first '<' of the declaration/root.
        int firstLt = xml.indexOf('<');
        if (firstLt < 0) return null;
        if (firstLt > 0) {
            // Allow only whitespace before the document; anything else (PHP
            // warnings, blank lines with BOMs) is cut away.
            String head = xml.substring(0, firstLt);
            boolean allWs = true;
            for (int i = 0; i < head.length(); i++) {
                char c = head.charAt(i);
                if (c != ' ' && c != '\n' && c != '\r' && c != '\t' && c != '\uFEFF') {
                    allWs = false;
                    break;
                }
            }
            if (!allWs) xml = xml.substring(firstLt);
        }

        StringBuilder sb = new StringBuilder(xml.length() + 64);
        boolean modified = false;

        // 3. Walk the document: fix entities outside CDATA, drop illegal
        //    control characters, and record the open-tag stack for recovery.
        TagStack stack = new TagStack();
        int n = xml.length();
        int i = 0;
        while (i < n) {
            char c = xml.charAt(i);

            if (c == '<') {
                if (xml.startsWith("<![CDATA[", i)) {
                    int end = xml.indexOf("]]>", i + 9);
                    if (end < 0) {
                        // Unterminated CDATA: terminate it ourselves.
                        sb.append(xml, i, n).append("]]>");
                        modified = true;
                        i = n;
                        break;
                    }
                    sb.append(xml, i, end + 3);
                    i = end + 3;
                    continue;
                }
                if (xml.startsWith("<!--", i)) {
                    int end = xml.indexOf("-->", i + 4);
                    if (end < 0) {
                        sb.append(xml, i, n).append("-->");
                        modified = true;
                        i = n;
                        break;
                    }
                    sb.append(xml, i, end + 3);
                    i = end + 3;
                    continue;
                }
                // Regular tag: find its end, copying verbatim; track nesting.
                int gt = indexTagEnd(xml, i);
                if (gt < 0) {
                    // Document truncated in the middle of a tag: drop the tail.
                    modified = true;
                    break;
                }
                String tag = xml.substring(i, gt + 1);
                processTag(sb, stack, tag);
                i = gt + 1;
                continue;
            }

            if (c == '&') {
                int semi = xml.indexOf(';', i + 1);
                if (semi > i && semi - i <= 11) {
                    String body = xml.substring(i + 1, semi);
                    String rep = entityReplacement(body);
                    if (rep != null) {
                        sb.append(rep);
                        modified = true;
                        i = semi + 1;
                        continue;
                    }
                    // Valid XML entity (predefined or numeric): copy as-is.
                    sb.append(xml, i, semi + 1);
                    i = semi + 1;
                    continue;
                }
                // Bare "&" with no ";" nearby -> escape it.
                sb.append("&amp;");
                modified = true;
                i++;
                continue;
            }

            if (isIllegalXmlChar(c)) {
                modified = true;
                i++;
                continue;
            }

            sb.append(c);
            i++;
        }

        String out = sb.toString();

        // 4. Truncation recovery: close elements that were still open.
        if (!stack.isEmpty()) {
            StringBuilder closing = new StringBuilder();
            while (!stack.isEmpty()) {
                closing.append("</").append(stack.pop()).append('>');
            }
            out = out + closing.toString();
            modified = true;
        }

        return out;
    }

    /** Recovery for severely truncated feeds: cut back to the last complete top-level item. */
    public static String salvageItems(String xml) {
        if (xml == null) return null;
        int lastItemEnd = Math.max(xml.lastIndexOf("</item>"), xml.lastIndexOf("</entry>"));
        if (lastItemEnd < 0) return null;
        String cut = xml.substring(0, lastItemEnd + 1);
        // Close the channel/root wrapper elements if present.
        StringBuilder sb = new StringBuilder(cut);
        if (containsOpenTag(cut, "<channel")) sb.append("</channel>");
        if (containsOpenTag(cut, "<feed")) sb.append("</feed>");
        if (containsOpenTag(cut, "<rss")) sb.append("</rss>");
        if (containsOpenTag(cut, "<rdf:RDF")) sb.append("</rdf:RDF>");
        return sb.toString();
    }

    // ----------------------------------------------------------------- private

    private static boolean containsOpenTag(String xml, String openTag) {
        int idx = xml.indexOf(openTag);
        if (idx < 0) return false;
        // crude check that the matching close tag is not after our cut
        return xml.indexOf(closeTagFor(openTag), idx) < 0;
    }

    private static String closeTagFor(String openTag) {
        return "</" + openTag.substring(1);
    }

    /** Find the '>' ending the tag that starts at i, respecting quoted attribute values. */
    private static int indexTagEnd(String xml, int i) {
        int n = xml.length();
        int j = i + 1;
        boolean inQuote = false;
        char quoteChar = 0;
        while (j < n) {
            char c = xml.charAt(j);
            if (inQuote) {
                if (c == quoteChar) inQuote = false;
            } else {
                if (c == '"' || c == '\'') {
                    inQuote = true;
                    quoteChar = c;
                } else if (c == '>') {
                    return j;
                }
            }
            j++;
        }
        return -1;
    }

    private static void processTag(StringBuilder sb, TagStack stack, String tag) {
        sb.append(tag);
        // Ignore processing instructions, declarations and comments.
        if (tag.length() < 2) return;
        if (tag.charAt(1) == '!' || tag.charAt(1) == '?') return;

        boolean selfClosing = tag.endsWith("/>");
        int nameStart = 1;
        if (tag.charAt(1) == '/') {
            // closing tag
            int nameEnd = tagEnd(tag, 2);
            String name = tag.substring(2, nameEnd);
            stack.closedBy(name);
        } else {
            if (selfClosing) return;
            int nameEnd = tagEnd(tag, 1);
            String name = tag.substring(1, nameEnd);
            stack.opened(name);
        }
    }

    private static int tagEnd(String tag, int from) {
        int n = tag.length();
        int j = from;
        while (j < n) {
            char c = tag.charAt(j);
            if (Character.isWhitespace(c) || c == '>' || c == '/') break;
            j++;
        }
        return j;
    }

    /**
     * @return replacement markup for a named HTML entity reference, numeric
     * reference passthrough, or null when this is one of the five predefined
     * XML entities or something we should not touch.
     */
    private static String entityReplacement(String body) {
        if (body.length() == 0) return null;
        // Predefined XML entities stay untouched.
        if (body.equals("amp") || body.equals("lt") || body.equals("gt")
                || body.equals("quot") || body.equals("apos")) {
            return null;
        }
        if (body.charAt(0) == '#') {
            return null; // numeric reference, always valid
        }
        String ch = HtmlUtil.namedEntity(body);
        if (ch != null) {
            // Rewrite as a numeric reference so any XML parser accepts it.
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < ch.length(); k++) {
                sb.append("&#").append((int) ch.charAt(k)).append(';');
            }
            return sb.toString();
        }
        // Unknown named entity: drop it (an empty replacement keeps the rest
        // of the document parseable).
        return "";
    }

    private static boolean isIllegalXmlChar(char c) {
        if (c == '\t' || c == '\n' || c == '\r') return false;
        return c < 0x20;
    }

    /** Small stack of open element names, tolerant to imperfect nesting. */
    private static final class TagStack {
        private String[] names = new String[24];
        private int size = 0;

        boolean isEmpty() {
            return size == 0;
        }

        void opened(String name) {
            if (size == names.length) {
                String[] bigger = new String[names.length * 2];
                System.arraycopy(names, 0, bigger, 0, size);
                names = bigger;
            }
            names[size++] = name;
        }

        void closedBy(String name) {
            // Find the matching opener (from the top); anything above it was
            // left unclosed, so close those too. We only need the stack for
            // end-of-document recovery, so a simple pop-until-match works.
            for (int i = size - 1; i >= 0; i--) {
                if (names[i].equals(name)) {
                    size = i;
                    return;
                }
            }
            // Stray closing tag with no opener: ignore.
        }

        String pop() {
            return names[--size];
        }
    }
}
