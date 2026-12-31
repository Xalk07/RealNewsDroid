package com.realnews.droid.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Feed autodiscovery, ported from RNFeedDiscovery:
 *   1. the URL itself may be a feed,
 *   2. otherwise parse <link rel="alternate" type="application/rss+xml">,
 *   3. otherwise probe /feed, /rss, /atom.xml, /rss.xml on the same origin.
 */
public final class FeedDiscovery {

    public static final class Discovered {
        public String url;
        public String title;
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4, new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "rn-discover");
            t.setDaemon(true);
            return t;
        }
    });

    private FeedDiscovery() {
    }

    public interface Callback {
        void onDiscovered(List<Discovered> feeds);
    }

    public static void discover(final String inputUrl, final int timeoutSeconds, final Callback callback) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                callback.onDiscovered(discoverSync(inputUrl, timeoutSeconds));
            }
        });
    }

    public static List<Discovered> discoverSync(String inputUrl, int timeoutSeconds) {
        List<Discovered> out = new ArrayList<Discovered>();
        String trimmed = inputUrl == null ? "" : inputUrl.trim();
        if (trimmed.length() == 0) return out;
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            trimmed = "https://" + trimmed;
        }

        // Step 1: is the URL a feed itself?
        Http.Response resp = Http.getBounded(trimmed, timeoutSeconds, timeoutSeconds + 8L);
        if (resp.error == null && resp.status >= 200 && resp.status < 400 && resp.body != null && resp.body.length > 0) {
            if (FeedParser.looksLikeFeed(resp.body, trimmed)) {
                FeedParser.Result r = FeedParser.parse(resp.body, trimmed);
                Discovered d = new Discovered();
                d.url = trimmed;
                d.title = r.feed != null && r.feed.title != null && r.feed.title.length() > 0
                        ? r.feed.title : trimmed;
                out.add(d);
                return out;
            }

            // Step 2: HTML page with <link rel="alternate"> tags
            String html = FeedParser.decodeBytes(resp.body);
            if (html != null && html.length() > 0) {
                List<Discovered> links = parseAlternateLinks(html, trimmed);
                if (!links.isEmpty()) return links;
            }
        }

        // Step 3: probe common endpoints
        return probeEndpoints(trimmed, timeoutSeconds);
    }

    private static final Pattern LINK_TAG = Pattern.compile("<link[^>]+>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF_ATTR = Pattern.compile("href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE_ATTR = Pattern.compile("title=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    static List<Discovered> parseAlternateLinks(String html, String baseUrl) {
        List<Discovered> results = new ArrayList<Discovered>();
        Set<String> seen = new HashSet<String>();
        Matcher m = LINK_TAG.matcher(html);
        while (m.find()) {
            String tag = m.group();
            boolean feedType = contains(tag, "application/rss+xml")
                    || contains(tag, "application/atom+xml")
                    || contains(tag, "text/xml");
            boolean alternate = contains(tag, "alternate");
            if (feedType || (alternate && contains(tag, "xml"))) {
                Matcher href = HREF_ATTR.matcher(tag);
                if (href.find()) {
                    String finalUrl = Http.resolveUrl(baseUrl, href.group(1));
                    if (!seen.contains(finalUrl)) {
                        seen.add(finalUrl);
                        Discovered d = new Discovered();
                        d.url = finalUrl;
                        Matcher title = TITLE_ATTR.matcher(tag);
                        if (title.find()) {
                            d.title = HtmlUtil.unescapeHtml(title.group(1));
                        }
                        if (d.title == null || d.title.length() == 0) {
                            int slash = finalUrl.lastIndexOf('/');
                            d.title = slash >= 0 && slash < finalUrl.length() - 1
                                    ? finalUrl.substring(slash + 1) : finalUrl;
                        }
                        results.add(d);
                    }
                }
            }
        }
        return results;
    }

    private static boolean contains(String s, String needle) {
        return s.toLowerCase().contains(needle);
    }

    static List<Discovered> probeEndpoints(String baseUrl, int timeoutSeconds) {
        int schemeEnd = baseUrl.indexOf("://");
        if (schemeEnd <= 0) return new ArrayList<Discovered>();
        String rest = baseUrl.substring(schemeEnd + 3);
        int slash = rest.indexOf('/');
        String origin = slash >= 0
                ? baseUrl.substring(0, schemeEnd + 3) + rest.substring(0, slash)
                : baseUrl;

        String[] candidates = {origin + "/feed", origin + "/rss", origin + "/atom.xml", origin + "/rss.xml"};
        final AtomicInteger remaining = new AtomicInteger(candidates.length);
        final List<Discovered> found = new ArrayList<Discovered>();

        for (final String cand : candidates) {
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    Http.Response r = Http.get(cand, timeoutSeconds);
                    synchronized (found) {
                        if (r.error == null && r.status >= 200 && r.status < 400
                                && r.body != null && r.body.length > 0
                                && FeedParser.looksLikeFeed(r.body, cand)) {
                            FeedParser.Result pr = FeedParser.parse(r.body, cand);
                            Discovered d = new Discovered();
                            d.url = cand;
                            d.title = pr.feed != null && pr.feed.title != null && pr.feed.title.length() > 0
                                    ? pr.feed.title : cand;
                            found.add(d);
                        }
                        remaining.decrementAndGet();
                        found.notifyAll();
                    }
                }
            });
        }

        synchronized (found) {
            long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L + 2000;
            while (remaining.get() > 0 && System.currentTimeMillis() < deadline) {
                try {
                    found.wait(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        synchronized (found) {
            return new ArrayList<Discovered>(found);
        }
    }
}
