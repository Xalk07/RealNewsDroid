package com.realnews.droid.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A subscribed feed, ported from RNFeed.
 */
public class Feed {

    public String url;
    public String title;
    public String siteURL;
    public String feedDescription;
    public String category;
    public long lastUpdated;          // epoch millis, 0 = never
    public String lastError;
    public String iconURL;
    public boolean iconBackgroundEnabled = true;
    /** Items that arrived with the last refresh ("Обновлено: … Новых: N"). */
    public int newCount;
    /** Built-in feed: cannot be deleted, but can be reordered. */
    public boolean pinned;
    public List<FeedItem> items = new ArrayList<FeedItem>();
    public Map<String, Object> channelExtraData = new HashMap<String, Object>();

    public Feed() {
    }

    public Feed(String url, String title) {
        this.url = url;
        this.title = (title != null && title.length() > 0) ? title : url;
    }

    public Object toJsonObject() {
        Map<String, Object> m = new HashMap<String, Object>();
        MiniJson.put(m, "url", url);
        MiniJson.put(m, "title", title);
        MiniJson.put(m, "siteURL", siteURL);
        MiniJson.put(m, "feedDescription", feedDescription);
        MiniJson.put(m, "category", category);
        MiniJson.put(m, "lastError", lastError);
        MiniJson.put(m, "iconURL", iconURL);
        MiniJson.put(m, "iconBackgroundEnabled", iconBackgroundEnabled);
        if (lastUpdated > 0) MiniJson.put(m, "lastUpdated", lastUpdated);
        if (newCount > 0) MiniJson.put(m, "newCount", newCount);
        MiniJson.put(m, "pinned", pinned);
        MiniJson.put(m, "channelExtraData", channelExtraData);
        List<Object> arr = new ArrayList<Object>(items.size());
        for (FeedItem it : items) arr.add(it.toJsonObject());
        m.put("items", arr);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Feed fromJsonObject(Object o) {
        if (!(o instanceof Map)) return null;
        Map<String, Object> m = (Map<String, Object>) o;
        Feed f = new Feed();
        f.url = MiniJson.str(m, "url");
        f.title = MiniJson.str(m, "title");
        f.siteURL = MiniJson.str(m, "siteURL");
        f.feedDescription = MiniJson.str(m, "feedDescription");
        f.category = MiniJson.str(m, "category");
        f.lastError = MiniJson.str(m, "lastError");
        f.iconURL = MiniJson.str(m, "iconURL");
        f.iconBackgroundEnabled = m.containsKey("iconBackgroundEnabled")
                ? MiniJson.bool(m, "iconBackgroundEnabled") : true;
        f.lastUpdated = MiniJson.lng(m, "lastUpdated");
        f.newCount = (int) MiniJson.lng(m, "newCount");
        f.pinned = MiniJson.bool(m, "pinned");
        Object extra = m.get("channelExtraData");
        if (extra instanceof Map) f.channelExtraData = (Map<String, Object>) extra;
        Object its = m.get("items");
        if (its instanceof List) {
            for (Object io : (List<Object>) its) {
                FeedItem fi = FeedItem.fromJsonObject(io);
                if (fi != null) f.items.add(fi);
            }
        }
        return f;
    }

    public String effectiveIconURL() {
        if (iconURL != null && iconURL.length() > 0) return iconURL;
        String base = (siteURL != null && siteURL.length() > 0) ? siteURL : url;
        if (base == null || base.length() == 0) return null;
        int schemeEnd = base.indexOf("://");
        if (schemeEnd <= 0) return null;
        String rest = base.substring(schemeEnd + 3);
        String host = rest.split("/")[0];
        if (host.length() == 0) return null;
        return base.substring(0, schemeEnd + 3) + host + "/favicon.ico";
    }

    public int unreadCount() {
        int c = 0;
        for (FeedItem it : items) {
            if (!it.isRead) c++;
        }
        return c;
    }

    /**
     * Merge freshly parsed items into the stored list, preserving read/starred
     * state of articles that already existed (ported from RNFeed.mergeItems).
     */
    public void mergeItems(List<FeedItem> newItems, int maxItems) {
        if (newItems == null || newItems.isEmpty()) return;

        Map<String, FeedItem> existingMap = new HashMap<String, FeedItem>();
        for (FeedItem it : items) {
            String key = it.identifier != null && it.identifier.length() > 0 ? it.identifier : it.link;
            if (key != null && key.length() > 0) existingMap.put(key, it);
        }

        List<FeedItem> merged = new ArrayList<FeedItem>(newItems.size() + items.size());
        for (FeedItem newItem : newItems) {
            if (newItem.feedURL == null) newItem.feedURL = url;
            String key = newItem.identifier != null && newItem.identifier.length() > 0
                    ? newItem.identifier : newItem.link;
            FeedItem existing = (key != null && key.length() > 0) ? existingMap.remove(key) : null;
            if (existing != null) {
                newItem.isRead = existing.isRead;
                newItem.isFavorite = existing.isFavorite;
            }
            merged.add(newItem);
        }

        // Keep older stored items that were not in the incoming feed
        for (FeedItem remaining : items) {
            String key = remaining.identifier != null && remaining.identifier.length() > 0
                    ? remaining.identifier : remaining.link;
            if (key != null && key.length() > 0 && existingMap.containsKey(key)) {
                merged.add(remaining);
            }
        }

        sortByDateDesc(merged);

        if (maxItems > 0 && merged.size() > maxItems) {
            merged = new ArrayList<FeedItem>(merged.subList(0, maxItems));
        }
        items = merged;
    }

    public static void sortByDateDesc(List<FeedItem> list) {
        java.util.Collections.sort(list, new java.util.Comparator<FeedItem>() {
            @Override
            public int compare(FeedItem a, FeedItem b) {
                return Long.compare(b.sortKey(), a.sortKey());
            }
        });
    }
}
