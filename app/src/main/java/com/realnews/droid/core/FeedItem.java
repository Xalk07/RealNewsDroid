package com.realnews.droid.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A single feed article (RSS item / Atom entry), ported from RNFeedItem.
 * Keeps every custom metadata field found in the XML in extraData.
 */
public class FeedItem {

    public String identifier;
    public String feedURL;
    public String title;
    public String link;
    public String author;
    public long publishDate;          // epoch millis, 0 = unknown
    public String publishDateString;
    public String summary;
    public String content;
    public String thumbnailURL;
    public String enclosureURL;
    public String enclosureType;
    public long enclosureLength;
    public boolean isRead;
    public boolean isFavorite;
    public String fullTextContent;
    public String leadImageURL;
    /** All extra/custom XML fields: key = raw tag name, value = String or List of String. */
    public Map<String, Object> extraData = new HashMap<String, Object>();

    public Object toJsonObject() {
        Map<String, Object> m = new HashMap<String, Object>();
        MiniJson.put(m, "identifier", identifier);
        MiniJson.put(m, "feedURL", feedURL);
        MiniJson.put(m, "title", title);
        MiniJson.put(m, "link", link);
        MiniJson.put(m, "author", author);
        if (publishDate > 0) MiniJson.put(m, "publishDate", publishDate);
        MiniJson.put(m, "publishDateString", publishDateString);
        MiniJson.put(m, "summary", summary);
        MiniJson.put(m, "content", content);
        MiniJson.put(m, "thumbnailURL", thumbnailURL);
        MiniJson.put(m, "enclosureURL", enclosureURL);
        MiniJson.put(m, "enclosureType", enclosureType);
        MiniJson.put(m, "enclosureLength", enclosureLength);
        MiniJson.put(m, "isRead", isRead);
        MiniJson.put(m, "isFavorite", isFavorite);
        MiniJson.put(m, "fullTextContent", fullTextContent);
        MiniJson.put(m, "leadImageURL", leadImageURL);
        MiniJson.put(m, "extraData", extraData);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static FeedItem fromJsonObject(Object o) {
        if (!(o instanceof Map)) return null;
        Map<String, Object> m = (Map<String, Object>) o;
        FeedItem it = new FeedItem();
        it.identifier = MiniJson.str(m, "identifier");
        it.feedURL = MiniJson.str(m, "feedURL");
        it.title = MiniJson.str(m, "title");
        it.link = MiniJson.str(m, "link");
        it.author = MiniJson.str(m, "author");
        it.publishDate = MiniJson.lng(m, "publishDate");
        it.publishDateString = MiniJson.str(m, "publishDateString");
        it.summary = MiniJson.str(m, "summary");
        it.content = MiniJson.str(m, "content");
        it.thumbnailURL = MiniJson.str(m, "thumbnailURL");
        it.enclosureURL = MiniJson.str(m, "enclosureURL");
        it.enclosureType = MiniJson.str(m, "enclosureType");
        it.enclosureLength = MiniJson.lng(m, "enclosureLength");
        it.isRead = MiniJson.bool(m, "isRead");
        it.isFavorite = MiniJson.bool(m, "isFavorite");
        it.fullTextContent = MiniJson.str(m, "fullTextContent");
        it.leadImageURL = MiniJson.str(m, "leadImageURL");
        Object extra = m.get("extraData");
        if (extra instanceof Map) {
            it.extraData = (Map<String, Object>) extra;
        }
        return it;
    }

    /** Sort key: newest first, undated items last. */
    public long sortKey() {
        return publishDate;
    }

    public String displayDate() {
        if (publishDate > 0) {
            return HtmlUtil.relativeDate(publishDate);
        }
        return publishDateString != null && publishDateString.length() > 0 ? publishDateString : "";
    }

    public String snippetText() {
        if (summary != null && summary.length() > 0) {
            return HtmlUtil.stripHtml(summary);
        }
        if (content != null && content.length() > 0) {
            String s = HtmlUtil.stripHtml(content);
            if (s.length() > 200) s = s.substring(0, 200);
            return s;
        }
        return "";
    }

    public boolean hasAudioEnclosure() {
        if (enclosureURL == null || enclosureURL.length() == 0) return false;
        String t = enclosureType == null ? "" : enclosureType.toLowerCase();
        String u = enclosureURL.toLowerCase();
        return t.startsWith("audio/")
                || u.endsWith(".mp3") || u.endsWith(".m4a") || u.endsWith(".aac")
                || u.endsWith(".wav") || u.endsWith(".ogg") || u.endsWith(".opus");
    }
}
