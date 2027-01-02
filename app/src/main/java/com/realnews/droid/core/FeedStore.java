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
import java.util.Map;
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
    /**
     * Feed refreshes run in parallel (six at a time). The original iOS app
     * refreshed two at a time on 2012 hardware; modern phones handle six
     * sockets easily, and each fetch is hard-capped in time anyway.
     */
    private final ExecutorService refreshExecutor = Executors.newFixedThreadPool(6, daemonFactory("rn-fetch"));

    private volatile boolean refreshing;

    /** Feed URLs whose site icon we already tried to resolve from HTML. */
    private final java.util.Set<String> iconResolutionTried = new java.util.HashSet<String>();

    // Settings (persisted)
    private int retentionDays = 14;
    private int maxItemsPerFeed = 50;
    private int networkTimeout = 10;
    /** Set once every feed icon has been re-measured by the quality resolver. */
    private boolean iconQualityPassDone;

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
                iconQualityPassDone = MiniJson.bool(m, "iconQualityPass");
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
            m.put("iconQualityPass", iconQualityPassDone);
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
        ensurePinnedFeed();
    }

    /**
     * The app's own release-notes feed is a permanent fixture for every
     * install (new and old): it is added when missing, cannot be deleted,
     * but moves freely through the list like any other feed.
     */
    private void ensurePinnedFeed() {
        if (!pinnedEnsureEnabled) return;
        synchronized (this) {
            for (Feed f : feeds) {
                if (PINNED_FEED_URL.equalsIgnoreCase(f.url)) {
                    if (!f.pinned) {
                        f.pinned = true;
                        save();
                    }
                    return;
                }
            }
            Feed p = new Feed(PINNED_FEED_URL, "RealNewsDroid releases");
            p.category = "News";
            p.pinned = true;
            feeds.add(p);
        }
        save();
    }

    /** Test hook: disable the pinned-feed injection for JVM tests. */
    static boolean pinnedEnsureEnabled = true;

    /** The permanent, undeletable release-notes feed. */
    public static final String PINNED_FEED_URL =
            "https://github.com/Xalk07/RealNewsDroid/releases.atom";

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
        if (feed == null || feed.pinned) return; // the pinned feed stays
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
        // "Новых: N" is the growth of the UNREAD count through this refresh,
        // measured after the retention filter: was 4 unread, a new article
        // arrived, 5 now -> "Новых: 1". Items the feed re-lists but retention
        // filters out again never count (that was the 5438 bug).
        int unreadBefore = target.unreadCount();

        target.lastUpdated = System.currentTimeMillis();
        target.lastError = null;
        target.mergeItems(parsed.items, maxItemsPerFeed);
        purgeOldArticlesInFeed(target);

        int unreadAfter = target.unreadCount();
        target.newCount = Math.max(0, unreadAfter - unreadBefore);
    }

    public void refreshFeed(final Feed feed, final boolean saveAfter, final Callback<Boolean> completion) {
        refreshExecutor.execute(new Runnable() {
            @Override
            public void run() {
                FeedParser.Result parsed = fetchAndParse(feed.url);
                if (parsed.ok()) {
                    synchronized (FeedStore.this) {
                        applyParsedFeed(feed, parsed.feed); // purges + counts inside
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

        // Parallel refresh: every finished feed is announced immediately, so
        // the feed list shows "updated N ago" / errors as they happen -
        // exactly like the original app did - instead of one final repaint.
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
                                    // Retention runs inside, BEFORE the
                                    // announcement: the unread badge shows its
                                    // final value immediately and "Новых: N"
                                    // counts only what survived the filter.
                                    applyParsedFeed(f, parsed.feed);
                                }
                            } else {
                                f.lastError = parsed.error != null ? parsed.error : "Failed to update feed";
                            }
                            // Announce this feed right away.
                            notifyFeedUpdated(f);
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
        synchronized (this) {
            for (Feed f : feeds) {
                purgeOldArticlesInFeed(f);
            }
        }
    }

    /** The retention purge for one feed (callers hold the monitor). */
    void purgeOldArticlesInFeed(Feed f) {
        if (retentionDays <= 0 || f == null) return;
        long cutoff = System.currentTimeMillis() - retentionDays * 86400000L;
        List<FeedItem> kept = new ArrayList<FeedItem>(f.items.size());
        for (FeedItem it : f.items) {
            if (it.isFavorite || it.publishDate == 0 || it.publishDate >= cutoff) {
                kept.add(it);
            }
        }
        f.items = kept;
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

    // -------------------------------------------------------- favicon fallback

    /**
     * Resolve a real favicon for a feed, quality-first.
     *
     * Candidates, all measured by their REAL pixel size parsed from the
     * downloaded bytes:
     *
     *   - the icon already saved on the feed (when force-re-resolving, so an
     *     upgrade can only improve an icon, never degrade it),
     *   - every icon the site's pages declare (feed <link> page first, then
     *     the feed origin), ordered by the declared sizes attribute,
     *   - the /favicon.ico guess,
     *   - the Yandex favicon mirror, then Google's - which know icons for
     *     sites that hide theirs from non-browser clients (klgd.ru).
     *
     * The largest measured candidate wins and is saved into feed.iconURL.
     * Downloads skip candidates that cannot beat the best found so far, and
     * stop early once a perfect (>=256px) icon is found.
     *
     * @param force re-resolve even when the feed already has a saved icon
     *              (used by the one-time quality upgrade pass); the saved
     *              icon then competes with the fresh candidates.
     */
    public void maybeResolveFeedIcon(final Feed feed) {
        maybeResolveFeedIcon(feed, false);
    }

    public void maybeResolveFeedIcon(final Feed feed, final boolean force) {
        if (feed == null || feed.url == null) return;
        if (!force && feed.iconURL != null && feed.iconURL.length() > 0) return;
        synchronized (iconResolutionTried) {
            if (!iconResolutionTried.add(feed.url.toLowerCase())) return;
        }
        refreshExecutor.execute(new Runnable() {
            @Override
            public void run() {
                resolveIconInBackground(feed, force);
            }
        });
    }

    /**
     * Long-press "Refresh favicon": re-run the full quality search for this
     * one feed, ignoring whatever icon is saved now (the site may have
     * changed it). The best candidate found is saved and announced.
     */
    public void refreshFeedIcon(final Feed feed) {
        if (feed == null || feed.url == null) return;
        synchronized (iconResolutionTried) {
            iconResolutionTried.remove(feed.url.toLowerCase());
        }
        refreshExecutor.execute(new Runnable() {
            @Override
            public void run() {
                resolveIconInBackground(feed, false);
            }
        });
    }

    private void resolveIconInBackground(Feed feed, boolean includeSaved) {
        // Icon downloads get a tighter cap than feed fetches: they are small
        // files, and a stalled candidate must not hold the whole pass.
        int t = Math.min(networkTimeout, 8);

        // Step 1: collect candidates from the site's own pages.
        List<FaviconResolver.Candidate> candidates =
                new ArrayList<FaviconResolver.Candidate>();
        java.util.Set<String> seen = new java.util.HashSet<String>();

        // The currently saved icon participates only in the one-time
        // upgrade pass (where it must not lose to a smaller fresh icon);
        // an explicit "Refresh favicon" wants a brand-new search instead.
        if (includeSaved && feed.iconURL != null && feed.iconURL.length() > 0) {
            candidates.add(new FaviconResolver.Candidate(feed.iconURL, 0, false));
            seen.add(feed.iconURL);
        }

        List<String> pages = new ArrayList<String>(3);
        if (feed.siteURL != null && feed.siteURL.length() > 0) {
            pages.add(feed.siteURL);
        }
        // The feed's own directory often carries the site template (and its
        // <link rel="icon">) even when the site root does not; the root is
        // the classic location, so try it too. Both are cheap.
        String dir = directoryOf(feed.url);
        if (dir != null && !pages.contains(dir)) {
            pages.add(dir);
        }
        String origin = originOf(feed.url);
        if (origin != null && !pages.contains(origin)) {
            pages.add(origin);
        }
        for (String page : pages) {
            Http.Response resp = Http.getBounded(page, t, t + 6L);
            if (resp.error != null || resp.status < 200 || resp.status >= 400
                    || resp.body == null || resp.body.length == 0) {
                continue;
            }
            String html = FeedParser.decodeBytes(resp.body);
            if (html == null) continue;
            for (FaviconResolver.Candidate c : FaviconResolver.collectCandidates(html, page)) {
                if (seen.add(c.url)) candidates.add(c);
            }
        }

        // Step 2: the /favicon.ico guess.
        String guessOrigin = originOf(feed.siteURL != null && feed.siteURL.length() > 0
                ? feed.siteURL : feed.url);
        if (guessOrigin != null) {
            String guess = guessOrigin + "favicon.ico";
            if (seen.add(guess)) {
                candidates.add(new FaviconResolver.Candidate(guess, 0, false));
            }
        }

        // Step 3: favicon mirror services (independent of the site).
        String host = FaviconResolver.hostOf(
                feed.siteURL != null && feed.siteURL.length() > 0
                        ? feed.siteURL : feed.url);
        for (String service : FaviconResolver.serviceIconCandidates(host)) {
            if (seen.add(service)) {
                candidates.add(new FaviconResolver.Candidate(service, 0, true));
            }
        }

        // Step 4: download and measure; the largest real pixel size wins.
        String bestUrl = null;
        int bestScore = 0;
        for (FaviconResolver.Candidate c : candidates) {
            if (bestScore >= FaviconResolver.PERFECT_SIZE) break;
            // A candidate with a known declared size cannot win when
            // something bigger was already measured.
            if (c.declared > 0 && c.declared < bestScore) continue;
            // Mirrors max out around 64px: skip them once we have that much.
            if (c.mirror && bestScore >= 64) continue;
            Http.Response r = Http.getBounded(c.url, t, t + 6L);
            if (r.error != null || r.status != 200 || !FaviconResolver.looksLikeImageBytes(r.body)) {
                continue;
            }
            int score = FaviconResolver.imageScore(r.body);
            if (score > bestScore) {
                bestScore = score;
                bestUrl = c.url;
            }
        }

        if (bestUrl != null && !bestUrl.equals(feed.iconURL)) {
            feed.iconURL = bestUrl;
            save();
            notifyFeedUpdated(feed);
        }
        // Nothing better found: whatever is saved stays; when nothing is
        // saved the /favicon.ico guess keeps serving as before.
    }

    // ------------------------------------------- one-time icon quality pass

    /**
     * True until the first launch of a build with the quality resolver:
     * older builds saved the first working icon they found, which sometimes
     * was a 16px mirror thumbnail while the site had a proper 192px one.
     * The pass re-measures every feed's icon once, with the saved icon
     * participating, so icons can only improve.
     */
    public boolean needsIconQualityPass() {
        return !iconQualityPassDone;
    }

    public void markIconQualityPassDone() {
        iconQualityPassDone = true;
        saveSettings();
    }

    static String originOf(String url) {
        int schemeEnd = url == null ? -1 : url.indexOf("://");
        if (schemeEnd <= 0) return null;
        String rest = url.substring(schemeEnd + 3);
        int slash = rest.indexOf('/');
        return slash >= 0
                ? url.substring(0, schemeEnd + 3) + rest.substring(0, slash + 1)
                : url + "/";
    }

    /**
     * The directory part of a URL's path: ".../site1/feed.xml" (query
     * stripped) -> ".../site1/". Feeds often live in a subdirectory whose
     * page carries the site template and its icon declarations.
     */
    static String directoryOf(String url) {
        if (url == null) return null;
        int schemeEnd = url.indexOf("://");
        if (schemeEnd <= 0) return null;
        int query = url.indexOf('?');
        String base = query >= 0 ? url.substring(0, query) : url;
        int slash = base.lastIndexOf('/');
        // No path beyond the host: fall back to the root.
        if (slash <= schemeEnd + 2) return originOf(url);
        return base.substring(0, slash + 1);
    }

    /** Rough "is this a host" check for plain-text imports: needs a dot. */
    private static boolean looksLikeHost(String s) {
        if (s.startsWith("http://") || s.startsWith("https://")) {
            return s.indexOf('.', s.indexOf("://") + 3) >= 0;
        }
        return s.indexOf('.') >= 0;
    }

    // ------------------------------------------------------ export / import

    /**
     * All feeds as a shareable JSON document (url, title, category), ready
     * for the clipboard or a messenger message.
     */
    public String exportFeeds() {
        List<Feed> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<Feed>(feeds);
        }
        List<Object> arr = new ArrayList<Object>(snapshot.size());
        for (Feed f : snapshot) {
            Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("url", f.url);
            m.put("title", f.title);
            m.put("category", f.category == null ? "" : f.category);
            arr.add(m);
        }
        return MiniJson.write(arr);
    }

    /** Result of an import: how many feeds were added / already present. */
    public static final class ImportResult {
        public int added;
        public int skipped;
        public int invalid;
    }

    /**
     * Import feeds from clipboard text. Accepts the app's own JSON export
     * ({@code [{"url":..., "title":..., "category":...}]}) or a plain list
     * with one feed URL per line. Feeds whose URL already exists are
     * skipped; the rest are added immediately (their titles get filled in
     * by the next refresh).
     */
    public ImportResult importFeeds(String text) {
        ImportResult res = new ImportResult();
        if (text == null) return res;
        String trimmed = text.trim();
        if (trimmed.length() == 0) return res;

        List<Object> candidates = new ArrayList<Object>();
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            try {
                Object parsed = MiniJson.parse(trimmed);
                if (parsed instanceof List) {
                    candidates.addAll((List<?>) parsed);
                } else if (parsed instanceof Map) {
                    candidates.add(parsed);
                }
            } catch (Exception badJson) {
                candidates.clear();
            }
        }
        if (candidates.isEmpty()) {
            // Plain text: one URL per line. Lines with spaces or without a
            // dot are junk, not feeds - they count as invalid.
            for (String line : trimmed.split("\\r?\\n")) {
                String l = line.trim();
                if (l.length() == 0 || l.startsWith("#")) continue;
                if (l.contains(" ") || !looksLikeHost(l)) {
                    res.invalid++;
                    continue;
                }
                Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
                m.put("url", l);
                candidates.add(m);
            }
        }

        java.util.Set<String> existing = new java.util.HashSet<String>();
        synchronized (this) {
            for (Feed f : feeds) {
                if (f.url != null) existing.add(f.url.toLowerCase());
            }
        }

        List<Feed> toAdd = new ArrayList<Feed>();
        for (Object o : candidates) {
            if (!(o instanceof Map)) {
                res.invalid++;
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            String url = MiniJson.str(m, "url").trim();
            if (url.length() == 0) {
                res.invalid++;
                continue;
            }
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = "https://" + url;
            }
            if (existing.contains(url.toLowerCase())) {
                res.skipped++;
                continue;
            }
            String title = MiniJson.str(m, "title").trim();
            String category = MiniJson.str(m, "category").trim();
            Feed f = new Feed(url, title.length() > 0 ? title : url);
            f.category = category;
            toAdd.add(f);
            existing.add(url.toLowerCase());
        }

        if (!toAdd.isEmpty()) {
            synchronized (this) {
                feeds.addAll(toAdd);
            }
            save();
            notifyFeedsChanged();
        }
        res.added = toAdd.size();
        return res;
    }
}
