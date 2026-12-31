package com.realnews.droid.core;

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

/**
 * Universal RSS 2.0 / Atom / RDF feed parser, ported from RNFeedParser.
 *
 * Where the original used NSXMLParser and recovered parse failures through
 * libxml2, this implementation parses with a strict SAX parser but runs the
 * input through XmlSanitizer first (and again in salvage mode on failure),
 * so the "NSXMLParserErrorDomain" class of failures - BOMs, undeclared HTML
 * entities, bare ampersands, truncated XML - produce a parsed feed instead
 * of an error.
 */
public final class FeedParser {

    public static final class Result {
        public Feed feed;
        public String error;       // human-readable error, null on success
        public String errorDetail; // extra diagnostic context, null on success

        public boolean ok() {
            return feed != null && error == null;
        }
    }

    private FeedParser() {
    }

    // ------------------------------------------------------------ public API

    public static Result parse(byte[] data, String feedURL) {
        Result r = new Result();
        if (data == null || data.length == 0) {
            r.error = "Empty feed data";
            return r;
        }

        String text = decodeBytes(data);
        if (text == null || text.trim().length() == 0) {
            r.error = "Feed data could not be decoded";
            return r;
        }

        // Pass 1: strict parse of the raw document (valid feeds need no repair).
        Handler h = tryParse(text, feedURL);
        if (h != null && h.feed != null) {
            h.finish();
            r.feed = h.feed;
            return r;
        }

        // Pass 2: sanitized parse (entities, BOM, control chars, truncation).
        String sanitized = XmlSanitizer.sanitize(text);
        if (sanitized != null) {
            h = tryParse(sanitized, feedURL);
            if (h != null && h.feed != null) {
                h.finish();
                r.feed = h.feed;
                return r;
            }
        }

        // Pass 3: salvage - cut back to the last complete item and close the doc.
        if (sanitized != null) {
            String salvaged = XmlSanitizer.salvageItems(sanitized);
            if (salvaged != null) {
                h = tryParse(salvaged, feedURL);
                if (h != null && h.feed != null) {
                    h.finish();
                    r.feed = h.feed;
                    return r;
                }
            }
        }

        r.error = "This address does not contain an RSS or Atom feed.";
        r.errorDetail = describe(text);
        return r;
    }

    public static Result parse(String xmlText, String feedURL) {
        byte[] bytes;
        try {
            bytes = xmlText.getBytes("UTF-8");
        } catch (Exception e) {
            bytes = xmlText.getBytes();
        }
        return parse(bytes, feedURL);
    }

    /** True when the bytes decode and parse as a feed with a title or items. */
    public static boolean looksLikeFeed(byte[] data, String url) {
        Result r = parse(data, url);
        if (!r.ok()) return false;
        Feed f = r.feed;
        return (f.title != null && f.title.length() > 0) || !f.items.isEmpty();
    }

    // ------------------------------------------------------------- decoding

    /** Decode feed bytes: honor BOM and the XML declaration's encoding claim. */
    public static String decodeBytes(byte[] data) {
        if (data == null || data.length == 0) return null;

        // BOM detection
        if (data.length >= 4) {
            if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
                return decodeBom16(data, false);
            }
            if ((data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
                return decodeBom16(data, true);
            }
        }
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            return decodeStrict(data, 3, Charset.forName("UTF-8"));
        }

        // Encoding declared in the prolog?
        String declared = declaredEncoding(data);
        if (declared != null) {
            try {
                String cs = normalizeCharset(declared);
                return decodeStrict(data, 0, Charset.forName(cs));
            } catch (Exception ignore) {
            }
        }

        // Default UTF-8; fall back to windows-1251 for broken legacy feeds.
        String utf8 = decodeStrict(data, 0, Charset.forName("UTF-8"));
        if (utf8 != null) return utf8;
        try {
            return new String(data, "windows-1251");
        } catch (Exception e) {
            return null;
        }
    }

    private static String decodeBom16(byte[] data, boolean bigEndian) {
        StringBuilder sb = new StringBuilder(data.length / 2);
        int i = 2;
        while (i + 1 < data.length) {
            int b0 = data[i] & 0xFF;
            int b1 = data[i + 1] & 0xFF;
            int c = bigEndian ? (b0 << 8) | b1 : (b1 << 8) | b0;
            sb.append((char) c);
            i += 2;
        }
        return sb.toString();
    }

    /** Decode with the given charset; return null when the bytes are not valid for it. */
    private static String decodeStrict(byte[] data, int offset, Charset cs) {
        try {
            CharsetDecoder dec = cs.newDecoder();
            dec.onMalformedInput(CodingErrorAction.REPORT);
            dec.onUnmappableCharacter(CodingErrorAction.REPLACE);
            return dec.decode(java.nio.ByteBuffer.wrap(data, offset, data.length - offset)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String normalizeCharset(String raw) {
        String s = raw.trim().toUpperCase(Locale.US);
        if (s.equals("WINDOWS-1251") || s.equals("CP1251")) return "windows-1251";
        if (s.equals("1251")) return "windows-1251";
        return raw.trim();
    }

    private static String declaredEncoding(byte[] data) {
        // Read the first 200 bytes as ASCII and look for encoding="...".
        int len = Math.min(data.length, 400);
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char c = (char) (data[i] & 0xFF);
            if (c == '>') break;
            sb.append(c);
        }
        String head = sb.toString();
        Matcher m = Pattern.compile("encoding\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(head);
        if (m.find()) return m.group(1);
        return null;
    }

    private static String describe(String text) {
        String t = text.trim();
        if (t.length() > 300) t = t.substring(0, 300);
        return t;
    }

    // -------------------------------------------------------------- parsing

    private static Handler tryParse(String xml, String feedURL) {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (Exception ignore) {
            }
            try {
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            } catch (Exception ignore) {
            }
            try {
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            } catch (Exception ignore) {
            }

            SAXParser parser = factory.newSAXParser();
            Handler handler = new Handler(feedURL);
            // Feed a Reader so no second charset detection happens.
            org.xml.sax.InputSource src = new org.xml.sax.InputSource();
            src.setCharacterStream(new StringReader(xml));
            src.setEncoding("UTF-8");
            parser.parse(src, handler);
            if (handler.rootSeen && !handler.rootIsFeed) return null; // parsed OK but not a feed
            return handler;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- handler

    private static final class Handler extends DefaultHandler {

        final String feedURL;
        Feed feed;
        boolean rootSeen;
        boolean rootIsFeed;
        boolean isAtom;
        boolean inChannel;
        boolean inItem;
        FeedItem currentItem;
        Map<String, Object> itemExtra;
        Map<String, Object> channelExtra;

        final ArrayList<String> stack = new ArrayList<String>(32);
        final ArrayList<StringBuilder> textStack = new ArrayList<StringBuilder>(32);
        StringBuilder currentText;

        Handler(String feedURL) {
            this.feedURL = feedURL;
        }

        void finish() {
            if (feed != null) {
                feed.channelExtraData = channelExtra != null ? channelExtra : new HashMap<String, Object>();
            }
        }

        private String lower(String s) {
            return s == null ? "" : s.toLowerCase(Locale.US);
        }

        private String parent(int depth) {
            int idx = stack.size() - 1 - depth;
            return idx >= 0 ? lower(stack.get(idx)) : "";
        }

        /**
         * Call only from endElement AFTER the current tag was popped from the
         * stack: the direct parent is then the last remaining element.
         */
        private boolean directItemChild() {
            return parent(0).equals("item") || (isAtom && parent(0).equals("entry"));
        }

        private boolean directFeedChild() {
            return parent(0).equals("channel") || (isAtom && parent(0).equals("feed"));
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            String tag = (qName != null && qName.length() > 0) ? qName : localName;
            String ltag = lower(tag);
            stack.add(tag);
            currentText = new StringBuilder(128);
            textStack.add(currentText);

            if (!rootSeen) {
                rootSeen = true;
                if (ltag.equals("rss") || ltag.equals("feed") || ltag.equals("rdf:rdf")) {
                    rootIsFeed = true;
                    if (ltag.equals("feed")) {
                        isAtom = true;
                        inChannel = true;
                        feed = new Feed(feedURL, null);
                    }
                }
            }

            if (ltag.equals("channel")) {
                inChannel = true;
                if (feed == null) feed = new Feed(feedURL, null);
            } else if (ltag.equals("item") || (isAtom && ltag.equals("entry"))) {
                inItem = true;
                currentItem = new FeedItem();
                currentItem.feedURL = feedURL;
                itemExtra = new HashMap<String, Object>();
            }

            if (inItem && currentItem != null) {
                if (ltag.equals("enclosure")) {
                    currentItem.enclosureURL = attributes.getValue("url");
                    currentItem.enclosureType = attributes.getValue("type");
                    String len = attributes.getValue("length");
                    currentItem.enclosureLength = parseLong(len);
                    if (currentItem.enclosureType != null && currentItem.enclosureType.startsWith("image/")
                            && isEmpty(currentItem.thumbnailURL)) {
                        currentItem.thumbnailURL = currentItem.enclosureURL;
                    }
                } else if (ltag.equals("media:thumbnail")) {
                    String u = attributes.getValue("url");
                    if (u != null) currentItem.thumbnailURL = u;
                } else if (ltag.equals("media:content")) {
                    String u = attributes.getValue("url");
                    String type = attributes.getValue("type");
                    if (u != null) {
                        String utype = type == null ? "" : type.toLowerCase(Locale.US);
                        String lu = u.toLowerCase(Locale.US);
                        if (utype.startsWith("image/") || lu.endsWith(".jpg") || lu.endsWith(".jpeg") || lu.endsWith(".png")) {
                            if (isEmpty(currentItem.thumbnailURL)) currentItem.thumbnailURL = u;
                        }
                        if (isEmpty(currentItem.enclosureURL)) {
                            currentItem.enclosureURL = u;
                            currentItem.enclosureType = type;
                        }
                    }
                } else if (isAtom && ltag.equals("link")) {
                    String rel = attributes.getValue("rel");
                    String href = attributes.getValue("href");
                    if (href != null && href.length() > 0) {
                        if (rel == null || rel.length() == 0 || rel.equals("alternate")) {
                            currentItem.link = href;
                        } else if (rel.equals("enclosure")) {
                            currentItem.enclosureURL = href;
                            currentItem.enclosureType = attributes.getValue("type");
                            currentItem.enclosureLength = parseLong(attributes.getValue("length"));
                        }
                    }
                }

                // Store every attribute of every item-scope element in extraData.
                int n = attributes.getLength();
                for (int i = 0; i < n; i++) {
                    String aName = attributes.getQName(i);
                    if (aName == null || aName.length() == 0) aName = attributes.getLocalName(i);
                    if (aName == null || aName.startsWith("xmlns")) continue;
                    String value = attributes.getValue(i);
                    if (value != null && value.length() > 0) {
                        putExtra(itemExtra, tag + "[@" + aName + "]", value);
                    }
                }
            } else if (!inItem && inChannel && feed != null) {
                if (isAtom && ltag.equals("link")) {
                    String rel = attributes.getValue("rel");
                    String href = attributes.getValue("href");
                    if (href != null && href.length() > 0
                            && (rel == null || rel.length() == 0 || rel.equals("alternate"))) {
                        feed.siteURL = href;
                    }
                }
                int n = attributes.getLength();
                for (int i = 0; i < n; i++) {
                    String aName = attributes.getQName(i);
                    if (aName == null || aName.length() == 0) aName = attributes.getLocalName(i);
                    if (aName == null || aName.startsWith("xmlns")) continue;
                    String value = attributes.getValue(i);
                    if (value != null && value.length() > 0) {
                        putExtra(channelExtra(), tag + "[@" + aName + "]", value);
                    }
                }
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (currentText != null) currentText.append(ch, start, length);
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            String tag = (qName != null && qName.length() > 0) ? qName : localName;
            String ltag = lower(tag);
            String text = currentText != null ? currentText.toString().trim() : "";
            String rawText = currentText != null ? currentText.toString() : "";

            if (stack.size() > 0) stack.remove(stack.size() - 1);
            if (textStack.size() > 0) {
                textStack.remove(textStack.size() - 1);
            }
            currentText = textStack.size() > 0 ? textStack.get(textStack.size() - 1) : null;

            if (inItem && currentItem != null) {
                if (ltag.equals("item") || (isAtom && ltag.equals("entry"))) {
                    // End of the item: fill in fallbacks and collect it.
                    if (isEmpty(currentItem.identifier)) {
                        if (!isEmpty(currentItem.link)) currentItem.identifier = currentItem.link;
                        else currentItem.identifier = safe(currentItem.title) + "_" + safe(currentItem.publishDateString);
                    }
                    if (currentItem.publishDate == 0 && !isEmpty(currentItem.publishDateString)) {
                        currentItem.publishDate = DateParser.parse(currentItem.publishDateString);
                    }
                    if (isEmpty(currentItem.thumbnailURL)) {
                        String html = !isEmpty(currentItem.content) ? currentItem.content : currentItem.summary;
                        String img = firstImgSrc(html);
                        if (img != null) currentItem.thumbnailURL = img;
                    }
                    if (isEmpty(currentItem.thumbnailURL)
                            && currentItem.enclosureType != null
                            && currentItem.enclosureType.toLowerCase(Locale.US).startsWith("image/")) {
                        currentItem.thumbnailURL = currentItem.enclosureURL;
                    }
                    currentItem.extraData = itemExtra != null ? itemExtra : new HashMap<String, Object>();
                    collectedItems.add(currentItem);
                    currentItem = null;
                    inItem = false;
                } else {
                    // Child element of an item
                    if (directItemChild()) {
                        if (ltag.equals("title")) {
                            currentItem.title = text;
                        } else if (ltag.equals("link") && !isAtom) {
                            currentItem.link = text;
                        } else if (ltag.equals("description")) {
                            currentItem.summary = rawText.trim();
                        } else if (ltag.equals("content:encoded") || (isAtom && ltag.equals("content"))) {
                            currentItem.content = rawText.trim();
                        } else if (ltag.equals("author") || ltag.equals("dc:creator")) {
                            if (!isAtom || isEmpty(currentItem.author)) currentItem.author = text;
                        } else if (ltag.equals("pubdate") || ltag.equals("published")
                                || ltag.equals("updated") || ltag.equals("dc:date")) {
                            currentItem.publishDateString = text;
                            currentItem.publishDate = DateParser.parse(text);
                        } else if (ltag.equals("guid") || ltag.equals("id")) {
                            currentItem.identifier = text;
                        }
                    } else if (isAtom && ltag.equals("name") && parent(0).equals("author")) {
                        currentItem.author = text;
                    }

                    // Keep ANY custom field accessible.
                    if (text.length() > 0) {
                        putExtra(itemExtra, tag, text);
                    }
                }
            } else if (inChannel && feed != null) {
                if (directFeedChild()) {
                    if (ltag.equals("title")) {
                        feed.title = text;
                    } else if (ltag.equals("link") && !isAtom) {
                        feed.siteURL = text;
                    } else if (ltag.equals("description") || ltag.equals("subtitle")) {
                        feed.feedDescription = text;
                    } else if (ltag.equals("icon") || ltag.equals("logo")) {
                        feed.iconURL = text;
                    } else if (ltag.equals("url") && parent(0).equals("image")) {
                        feed.iconURL = text;
                    }
                }
                if (text.length() > 0) {
                    putExtra(channelExtra(), tag, text);
                }
            }

            if (ltag.equals("channel") || (isAtom && ltag.equals("feed"))) {
                inChannel = false;
            }
        }

        final List<FeedItem> collectedItems = new ArrayList<FeedItem>();

        private Map<String, Object> channelExtra() {
            if (channelExtra == null) channelExtra = new HashMap<String, Object>();
            return channelExtra;
        }

        @SuppressWarnings("unchecked")
        private void putExtra(Map<String, Object> map, String key, String value) {
            if (map == null) return;
            Object existing = map.get(key);
            if (existing == null) {
                map.put(key, value);
            } else if (existing instanceof List) {
                ((List<Object>) existing).add(value);
            } else {
                List<Object> list = new ArrayList<Object>(2);
                list.add(existing);
                list.add(value);
                map.put(key, list);
            }
        }

        @Override
        public void endDocument() {
            if (feed != null && collectedItems.size() > 0) {
                feed.items.addAll(collectedItems);
            }
        }
    }

    // --------------------------------------------------------------- helpers

    private static final Pattern IMG_SRC = Pattern.compile(
            "<img[^>]+src=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    static String firstImgSrc(String html) {
        if (html == null || html.length() == 0) return null;
        Matcher m = IMG_SRC.matcher(html);
        if (m.find()) return m.group(1);
        return null;
    }

    private static boolean isEmpty(String s) {
        return s == null || s.length() == 0;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static long parseLong(String s) {
        if (s == null) return 0;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
