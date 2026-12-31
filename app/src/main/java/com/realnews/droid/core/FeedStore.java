package com.realnews.droid.core;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Central feed repository, ported from RNFeedStore: JSON persistence, feed
 * refresh with bounded concurrency, item merge that preserves read/starred
 * state, retention purging and the All Unread / Starred smart views.
 *
 * Pure Java on purpose: the same class runs inside JVM tests against a local
 * HTTP server. Android supplies the storage directory and looper marshaling.
 */
public class FeedStore {

    public interface Listener {
        /** Any global change of the feed set. */
        void onFeedsChanged();

        /** One feed was refreshed (or failed with lastError set). */
        void onFeedUpdated(Feed feed);

        /** Read/starred state of one item changed. */
        void onItemChanged(FeedItem item);
    }

    public interface Callback<T> {
        void onResult(T result);
    }

    public static class AddResult {
        public Feed feed;      // non-null on success
        public String error;   // non-null on failure
    }

    private static final Object SAVE_LOCK = new Object();

    private final File baseDir;
    private final File storeFile;
    private final File settingsFile;
    private final File cacheDir;

    private final List<Feed> feeds = new ArrayList<Feed>();
    private final List<Listener> listeners = new ArrayList<Listener>();

    private final ExecutorService saveExecutor = Executors.newSingleThreadExecutor(daemonFactory("rn-save"));
    private final ExecutorService refreshExecutor = Executors.newFixedThreadPool(2, daemonFactory("rn-fetch"));

    private volatile boolean refreshing;

    // Settings (persisted)
    private int retentionDays = 14;
    private int maxItemsPerFeed = 50;
    private int networkTimeout = 10;

    public FeedStore(File baseDir) {
        this.baseDir = baseDir;
        this.storeFile = new File(baseDir, "feeds.json");
        this.settingsFile = new File(baseDir, "settings.json");
        this.cacheDir = new File(baseDir, "image-cache");
        if (!baseDir.exists()) baseDir.mkdirs();
        if (!cacheDir.exists()) cacheDir.mkdirs();
        loadSettings();
        loadFeeds();
    }

    private static ThreadFactory daemonFactory(final String name) {
        return new ThreadFactory() {
            private final AtomicInteger counter = new AtomicInteger();

            @Override
            public Thread newThread(final Runnable r) {
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        r.run();
                    }
                }, name + "-" + counter.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
    }

    // ------------------------------------------------------------- settings

    public int getRetentionDays() {
        return retentionDays;
    }

    public void setRetentionDays(int days) {
        retentionDays = days;
    }

    public int getMaxItemsPerFeed() {
        return maxItemsPerFeed;
    }

    public void setMaxItemsPerFeed(int max) {
        maxItemsPerFeed = max;
    }

    public int getNetworkTimeout() {
        return networkTimeout;
    }

    public void setNetworkTimeout(int seconds) {
        if (seconds < 1) seconds = 1;
        if (seconds > 30) seconds = 30;
        networkTimeout = seconds;
    }

    private void loadSettings() {
        try {
            String text = readText(settingsFile);
            if (text.length() > 0) {
                java.util.Map<String, Object> m = MiniJson.parseObject(text);
                retentionDays = (int) MiniJson.lng(m, "retentionDays");
                maxItemsPerFeed = (int) MiniJson.lng(m, "maxItemsPerFeed");
                networkTimeout = (int) MiniJson.lng(m, "networkTimeout");
                if (networkTimeout < 1) networkTimeout = 10;
            }
        } catch (Exception ignore) {
        }
    }

    private void saveSettings() {
        try {
            java.util.Map<String, Object> m = new java.util.HashMap<String, Object>();
            m.put("retentionDays", retentionDays);
            m.put("maxItemsPerFeed", maxItemsPerFeed);
            m.put("networkTimeout", networkTimeout);
            writeText(settingsFile, MiniJson.write(m));
        } catch (Exception ignore) {
        }
    }

    // ------------------------------------------------------------------ feeds

    public synchronized List<Feed> feeds() {
        return new ArrayList<Feed>(feeds);
    }

    public synchronized Feed feedAt(int index) {
        return (index >= 0 && index < feeds.size()) ? feeds.get(index) : null;
    }

    public synchronized int feedCount() {
        return feeds.size();
    }

    public void addListener(Listener l) {
        synchronized (listeners) {
            if (!listeners.contains(l)) listeners.add(l);
        }
    }

    public void removeListener(Listener l) {
        synchronized (listeners) {
            listeners.remove(l);
        }
    }

    private void notifyFeedsChanged() {
        List<Listener> copy;
        synchronized (listeners) {
            copy = new ArrayList<Listener>(listeners);
        }
        for (Listener l : copy) {
            try {
                l.onFeedsChanged();
            } catch (Throwable ignore) {
            }
        }
    }

    private void notifyFeedUpdated(Feed feed) {
        List<Listener> copy;
        synchronized (listeners) {
            copy = new ArrayList<Listener>(listeners);
        }
        for (Listener l : copy) {
            try {
                l.onFeedUpdated(feed);
            } catch (Throwable ignore) {
            }
        }
    }

    private void notifyItemChanged(FeedItem item) {
        List<Listener> copy;
        synchronized (listeners) {
            copy = new ArrayList<Listener>(listeners);
        }
        for (Listener l : copy) {
            try {
                l.onItemChanged(item);
            } catch (Throwable ignore) {
            }
        }
    }

    // ------------------------------------------------------------ persistence

    private void loadFeeds() {
        try {
            String text = readText(storeFile);
            if (text.length() > 0) {
                Object parsed = MiniJson.parse(text);
                if (parsed instanceof List) {
                    synchronized (this) {
                        feeds.clear();
                        for (Object o : (List<?>) parsed) {
                            Feed f = Feed.fromJsonObject(o);
                            if (f != null && f.url != null && f.url.length() > 0) feeds.add(f);
                        }
                    }
                }
            }
        } catch (Exception ignore) {
        }
        if (!storeFile.exists()) {
            populateDefaultFeeds();
            save();
        }
    }

    private void populateDefaultFeeds() {
        Object[][] defaults = {
                {"https://ct24.ceskatelevize.cz/rss/hlavni-zpravy", "ČT24 - Hlavní zprávy", "Zprávy"},
                {"https://www.irozhlas.cz/rss/irozhlas/zpravy-domov", "iROZHLAS - Domov", "Zprávy"},
                {"https://podcasts.files.bbci.co.uk/p02nq0gn.rss", "BBC Global News Podcast", "Podcasty"},
                {"https://feeds.bbci.co.uk/news/world/rss.xml", "BBC News - World", "News"},
                {"https://news.ycombinator.com/rss", "Hacker News", "Tech"},
                {"https://www.nasa.gov/news-release/feed/", "NASA News Releases", "Science"},
        };
        synchronized (this) {
            for (Object[] d : defaults) {
                Feed f = new Feed((String) d[0], (String) d[1]);
                f.category = (String) d[2];
                feeds.add(f);
            }
        }
    }

    /** Asynchronous save (settings + feeds). */
    public void save() {
        saveSettings();
        final String snapshot;
        synchronized (this) {
            List<Object> arr = new ArrayList<Object>(feeds.size());
            for (Feed f : feeds) arr.add(f.toJsonObject());
            snapshot = MiniJson.write(arr);
        }
        lastSave = saveExecutor.submit(new Runnable() {
            @Override
            public void run() {
                synchronized (SAVE_LOCK) {
                    writeText(storeFile, snapshot);
                }
            }
        });
    }

    private volatile java.util.concurrent.Future<?> lastSave;

    /** Block until the queued write (if any) is on disk; called from onPause. */
    public void flushPendingSaves() {
        java.util.concurrent.Future<?> f = lastSave;
        if (f == null) return;
        try {
            f.get(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Throwable ignore) {
        }
        lastSave = null;
    }

    /** Synchronous save, used on app exit. */
    public void saveNow() {
        saveSettings();
        String snapshot;
        synchronized (this) {
            List<Object> arr = new ArrayList<Object>(feeds.size());
            for (Feed f : feeds) arr.add(f.toJsonObject());
            snapshot = MiniJson.write(arr);
        }
        synchronized (SAVE_LOCK) {
            writeText(storeFile, snapshot);
        }
    }

    private static String readText(File f) {
        try {
            if (!f.exists()) return "";
            Reader r = new InputStreamReader(new FileInputStream(f), Charset.forName("UTF-8"));
            StringBuilder sb = new StringBuilder(4096);
            char[] buf = new char[2048];
            int n;
            try {
                while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            } finally {
                r.close();
            }
            return sb.toString();
        } catch (IOException e) {
            return "";
        }
    }

    private static void writeText(File f, String text) {
        try {
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            Writer w = new OutputStreamWriter(new FileOutputStream(tmp), Charset.forName("UTF-8"));
            try {
                w.write(text);
            } finally {
                w.close();
            }
            if (!tmp.renameTo(f)) {
                // Rename can fail on some filesystems; fall back to direct write.
                File old = new File(f.getParentFile(), f.getName() + ".old");
                if (f.exists()) {
                    f.renameTo(old);
                    tmp.renameTo(f);
                    old.delete();
                }
            }
        } catch (IOException ignore) {
        }
    }

    // -------------------------------------------------------------- mutations

    /** Runs on the caller's thread; callback also on the caller's thread. */
    public synchronized void removeFeed(Feed feed) {
        feeds.remove(feed);
        save();
        notifyFeedsChanged();
    }

    public synchronized void moveFeed(int from, int to) {
        if (from < 0 || from >= feeds.size() || to < 0 || to >= feeds.size()) return;
        Feed f = feeds.remove(from);
        feeds.add(to, f);
        save();
        notifyFeedsChanged();
    }

    /**
     * Add a feed: fetches it first and only stores it when the feed parses,
     * exactly like the original app. The callback receives AddResult.
     */
    public void addFeed(final String rawUrl, final String title, final String category,
                        final Callback<AddResult> completion) {
        final String url = rawUrl == null ? "" : rawUrl.trim();
        if (url.length() == 0) {
            if (completion != null) {
                AddResult r = new AddResult();
                r.error = "Empty URL";
                completion.onResult(r);
            }
            return;
        }

        // Duplicate check
        synchronized (this) {
            for (Feed f : feeds) {
                if (f.url != null && f.url.toLowerCase().equals(url.toLowerCase())) {
                    if (completion != null) {
                        AddResult r = new AddResult();
                        r.feed = f;
                        completion.onResult(r);
                    }
                    return;
                }
            }
        }

        refreshExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final Feed candidate = new Feed(url, title);
                candidate.category = category;
                FeedParser.Result parsed = fetchAndParse(url);
                final AddResult r = new AddResult();
                if (parsed.ok()) {
                    applyParsedFeed(candidate, parsed.feed);
                    synchronized (FeedStore.this) {
                        boolean exists = false;
                        for (Feed f : feeds) {
                            if (f.url != null && f.url.equalsIgnoreCase(candidate.url)) {
                                exists = true;
                                break;
                            }
                        }
                        if (!exists) feeds.add(candidate);
                    }
                    save();
                    notifyFeedsChanged();
                    r.feed = candidate;
                } else {
                    candidate.lastError = parsed.error;
                    r.error = parsed.error;
                }
                if (completion != null) completion.onResult(r);
            }
        });
    }

    /** Fetch + parse; never throws and never blocks beyond the hard cap. */
    private FeedParser.Result fetchAndParse(String url) {
        FeedParser.Result out = new FeedParser.Result();
        Http.Response resp = Http.getBounded(url, networkTimeout, networkTimeout + 8L);
        if (resp.error != null) {
            out.error = resp.error;
            return out;
        }
        if (resp.status != 200) {
            out.error = "HTTP status " + resp.status;
            return out;
        }
        if (resp.body == null || resp.body.length == 0) {
            out.error = "The server sent an incomplete or invalid response.";
            return out;
        }
        return FeedParser.parse(resp.body, url);
    }

    private void applyParsedFeed(Feed target, Feed parsed) {
        if (parsed.title != null && parsed.title.length() > 0
                && (target.title == null || target.title.equals(target.url) || target.title.length() == 0)) {
            target.title = parsed.title;
        }
        target.siteURL = parsed.siteURL;
        target.feedDescription = parsed.feedDescription;
        target.channelExtraData = parsed.channelExtraData;
        if (parsed.iconURL != null && parsed.iconURL.length() > 0) {
            target.iconURL = parsed.iconURL;
        }
        target.lastUpdated = System.currentTimeMillis();
        target.lastError = null;
        target.mergeItems(parsed.items, maxItemsPerFeed);
    }

    public void refreshFeed(final Feed feed, final boolean saveAfter, final Callback<Boolean> completion) {
        refreshExecutor.execute(new Runnable() {
            @Override
            public void run() {
                FeedParser.Result parsed = fetchAndParse(feed.url);
                if (parsed.ok()) {
                    synchronized (FeedStore.this) {
                        applyParsedFeed(feed, parsed.feed);
                    }
                    if (saveAfter) save();
                    notifyFeedUpdated(feed);
                    if (completion != null) completion.onResult(Boolean.TRUE);
                } else {
                    feed.lastError = parsed.error != null ? parsed.error : "Failed to update feed";
                    if (completion != null) completion.onResult(Boolean.FALSE);
                    notifyFeedUpdated(feed);
                }
            }
        });
    }

    public boolean isRefreshing() {
        return refreshing;
    }

    /**
     * Refresh every feed. Returns false without starting when a refresh is
     * already running or there are no feeds, so the UI can avoid showing a
     * spinner that would never finish. Each fetch is hard-capped, so the
     * completion callback always fires.
     */
    public boolean refreshAll(final Callback<Boolean> completion) {
        List<Feed> toRefresh;
        synchronized (this) {
            if (refreshing || feeds.isEmpty()) {
                if (completion != null) completion.onResult(Boolean.FALSE);
                return false;
            }
            refreshing = true;
            toRefresh = new ArrayList<Feed>(feeds);
        }

        // Bounded two-at-a-time refresh, like the original's maxConcurrent=2.
        final AtomicInteger remaining = new AtomicInteger(toRefresh.size());
        for (final Feed f : toRefresh) {
            try {
                refreshExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            FeedParser.Result parsed = fetchAndParse(f.url);
                            if (parsed.ok()) {
                                synchronized (FeedStore.this) {
                                    applyParsedFeed(f, parsed.feed);
                                }
                            } else {
                                f.lastError = parsed.error != null ? parsed.error : "Failed to update feed";
                            }
                        } finally {
                            if (remaining.decrementAndGet() == 0) {
                                synchronized (FeedStore.this) {
                                    refreshing = false;
                                }
                                purgeOldArticles();
                                save();
                                notifyFeedsChanged();
                                if (completion != null) completion.onResult(Boolean.TRUE);
                            }
                        }
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException rejected) {
                if (remaining.decrementAndGet() == 0) {
                    synchronized (FeedStore.this) {
                        refreshing = false;
                    }
                    if (completion != null) completion.onResult(Boolean.FALSE);
                }
            }
        }
        return true;
    }

    // -------------------------------------------------------------- item state

    public void markItemRead(FeedItem item, boolean read) {
        if (item == null) return;
        item.isRead = read;
        save();
        notifyItemChanged(item);
    }

    public void markAllReadInFeed(Feed feed) {
        if (feed == null) return;
        for (FeedItem it : feed.items) it.isRead = true;
        save();
        notifyFeedUpdated(feed);
    }

    public void toggleFavorite(FeedItem item) {
        if (item == null) return;
        item.isFavorite = !item.isFavorite;
        save();
        notifyItemChanged(item);
    }

    public synchronized List<FeedItem> allUnreadItems() {
        List<FeedItem> res = new ArrayList<FeedItem>();
        for (Feed f : feeds) {
            for (FeedItem it : f.items) {
                if (!it.isRead) res.add(it);
            }
        }
        Feed.sortByDateDesc(res);
        return res;
    }

    public synchronized List<FeedItem> starredItems() {
        List<FeedItem> res = new ArrayList<FeedItem>();
        for (Feed f : feeds) {
            for (FeedItem it : f.items) {
                if (it.isFavorite) res.add(it);
            }
        }
        Feed.sortByDateDesc(res);
        return res;
    }

    public synchronized int totalUnreadCount() {
        int c = 0;
        for (Feed f : feeds) c += f.unreadCount();
        return c;
    }

    /** Remove articles older than the retention window; starred items are kept. */
    public void purgeOldArticles() {
        if (retentionDays <= 0) return;
        long cutoff = System.currentTimeMillis() - retentionDays * 86400000L;
        synchronized (this) {
            for (Feed f : feeds) {
                List<FeedItem> kept = new ArrayList<FeedItem>(f.items.size());
                for (FeedItem it : f.items) {
                    if (it.isFavorite || it.publishDate == 0 || it.publishDate >= cutoff) {
                        kept.add(it);
                    }
                }
                f.items = kept;
            }
        }
    }

    // ------------------------------------------------------------------- cache

    public File cacheDir() {
        return cacheDir;
    }

    public long cacheSizeBytes() {
        long total = 0;
        File[] files = cacheDir.listFiles();
        if (files != null) {
            for (File f : files) total += f.length();
        }
        return total;
    }

    public void clearImageCache() {
        File[] files = cacheDir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
    }

    public synchronized List<FeedItem> itemsForMode(String mode, Feed feed) {
        if ("unread".equals(mode)) return allUnreadItems();
        if ("starred".equals(mode)) return starredItems();
        if (feed != null) return new ArrayList<FeedItem>(feed.items);
        return Collections.emptyList();
    }
}
