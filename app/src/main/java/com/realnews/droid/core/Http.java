package com.realnews.droid.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Small HttpURLConnection wrapper used for feed, favicon, image and
 * full-text fetches. Ported from RNHTTPRequest (manual redirect chain,
 * gzip, overall timeout) but built on the platform's HTTP stack, with
 * TLS 1.2/1.3 enabled through TlsCompat for Android 4.4.
 */
public final class Http {

    public static final class Response {
        public int status;
        public byte[] body;
        public String error;       // null on success
        public String finalUrl;
        public Map<String, List<String>> headers;
    }

    /**
     * Some feed servers (e.g. cbr.ru) reject uncommon or mobile user agents
     * with 403, so send a mainstream desktop browser UA like every other
     * reader does.
     */
    public static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final int MAX_REDIRECTS = 10;
    private static final int MAX_BODY = 32 * 1024 * 1024; // 32 MB safety cap

    /**
     * Runs the blocking fetches away from the caller. DNS resolution and
     * some socket states ignore HttpURLConnection's timeouts on old
     * devices, which used to stall a whole feed refresh forever; the
     * bounded wrapper abandons such requests after a hard wall-clock cap.
     */
    private static final java.util.concurrent.ExecutorService BOUNDED_POOL =
            java.util.concurrent.Executors.newCachedThreadPool(new java.util.concurrent.ThreadFactory() {
                @Override
                public Thread newThread(final Runnable r) {
                    Thread t = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            r.run();
                        }
                    }, "rn-http-bounded");
                    t.setDaemon(true);
                    return t;
                }
            });

    private Http() {
    }

    public interface ProgressCancel {
        boolean isCancelled();
    }

    /** GET with manual redirect following (works for http<->https crossovers too). */
    public static Response get(String urlStr, int timeoutSeconds) {
        return get(urlStr, timeoutSeconds, null);
    }

    /**
     * GET with a hard wall-clock cap: returns a timeout error when the
     * underlying request is still stuck (DNS, half-open sockets) after
     * hardCapSeconds. The abandoned worker is cancelled and left to die on
     * its own; callers never block longer than the cap.
     */
    public static Response getBounded(final String urlStr, final int timeoutSeconds, long hardCapSeconds) {
        java.util.concurrent.Future<Response> future = BOUNDED_POOL.submit(
                new java.util.concurrent.Callable<Response>() {
                    @Override
                    public Response call() {
                        return get(urlStr, timeoutSeconds, null);
                    }
                });
        try {
            return future.get(hardCapSeconds, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Response r = new Response();
            r.error = "Request cancelled";
            return r;
        } catch (java.util.concurrent.TimeoutException e) {
            future.cancel(true);
            Response r = new Response();
            r.error = "Request timed out";
            return r;
        } catch (Throwable t) {
            Response r = new Response();
            r.error = "Request failed";
            return r;
        }
    }

    /** Bounded GET with the usual timeout+8s cap. */
    public static Response getBounded(String urlStr, int timeoutSeconds) {
        return getBounded(urlStr, timeoutSeconds, timeoutSeconds + 8L);
    }

    public static Response get(String urlStr, int timeoutSeconds, ProgressCancel cancel) {
        TlsCompat.install();
        Response r = new Response();
        String current = urlStr;
        int redirects = 0;
        int timeout = Math.max(3, timeoutSeconds) * 1000;

        while (true) {
            if (cancel != null && cancel.isCancelled()) {
                r.error = "Cancelled";
                return r;
            }
            URL url;
            try {
                url = new URL(current);
            } catch (IOException e) {
                r.error = "Invalid URL: " + current;
                return r;
            }
            String protocol = url.getProtocol();
            if (!protocol.equals("http") && !protocol.equals("https")) {
                r.error = "Unsupported protocol: " + protocol;
                return r;
            }

            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(timeout);
                conn.setReadTimeout(timeout);
                conn.setInstanceFollowRedirects(false); // we follow manually
                conn.setRequestProperty("User-Agent", USER_AGENT);
                conn.setRequestProperty("Accept",
                        "text/html,application/xhtml+xml,application/xml;q=0.9,"
                                + "application/rss+xml,application/atom+xml,*/*;q=0.8");
                conn.setRequestProperty("Accept-Encoding", "gzip");

                int status = conn.getResponseCode();
                r.status = status;
                r.headers = conn.getHeaderFields();

                if (status >= 300 && status < 400) {
                    String location = conn.getHeaderField("Location");
                    if (location != null && location.length() > 0 && redirects < MAX_REDIRECTS) {
                        redirects++;
                        current = resolveUrl(current, location);
                        continue;
                    }
                    r.error = "Too many HTTP redirects";
                    return r;
                }

                if (status >= 400) {
                    // Some CDNs (e.g. ddos-guard on cbr.ru) block requests by
                    // TLS/client fingerprint only on the bare domain while the
                    // www host serves the same content: retry once with www.
                    if (status == 403 && canTryWww(current)) {
                        String wwwUrl = toWww(current);
                        if (!wwwUrl.equals(current) && redirects < MAX_REDIRECTS) {
                            redirects++;
                            current = wwwUrl;
                            continue;
                        }
                    }
                    r.error = "HTTP status " + status;
                    return r;
                }

                InputStream in = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
                String enc = conn.getContentEncoding();
                boolean gzip = enc != null && enc.toLowerCase().contains("gzip");
                if (gzip) {
                    in = new GZIPInputStream(in);
                }
                r.body = readAll(in, cancel);
                r.finalUrl = current;
                if (r.body == null) {
                    r.error = "Cancelled";
                    return r;
                }
                return r;
            } catch (java.net.SocketTimeoutException e) {
                r.error = "Request timed out";
                return r;
            } catch (IOException e) {
                r.error = trimMessage(e);
                return r;
            } catch (Throwable t) {
                r.error = trimMessage(t);
                return r;
            } finally {
                if (conn != null) try {
                    conn.disconnect();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private static String trimMessage(Throwable t) {
        String m = t.getMessage();
        if (m == null || m.length() == 0) m = t.getClass().getSimpleName();
        if (m.length() > 200) m = m.substring(0, 200);
        return m;
    }

    private static byte[] readAll(InputStream in, ProgressCancel cancel) throws IOException {
        if (in == null) return new byte[0];
        ByteArrayOutputStream buf = new ByteArrayOutputStream(16 * 1024);
        byte[] chunk = new byte[8192];
        try {
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > MAX_BODY) {
                    throw new IOException("Response too large");
                }
                if (cancel != null && cancel.isCancelled()) {
                    return null;
                }
            }
        } finally {
            try {
                in.close();
            } catch (IOException ignore) {
            }
        }
        return buf.toByteArray();
    }

    static String resolveUrl(String base, String maybeRelative) {
        try {
            URL b = new URL(base);
            return new URL(b, maybeRelative).toString();
        } catch (IOException e) {
            return maybeRelative;
        }
    }

    /** True when the URL's host does not start with "www." yet and is a name (not an IP). */
    static boolean canTryWww(String url) {
        int schemeEnd = url.indexOf("://");
        if (schemeEnd <= 0) return false;
        String rest = url.substring(schemeEnd + 3);
        String host = rest.split("/")[0].toLowerCase();
        if (host.startsWith("www.")) return false;
        // "www.127.0.0.1" is nonsense: only retry real domain names.
        boolean hasLetter = false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if ((c >= 'a' && c <= 'z')) {
                hasLetter = true;
                break;
            }
        }
        return hasLetter;
    }

    /** https://cbr.ru/x -> https://www.cbr.ru/x */
    static String toWww(String url) {
        int schemeEnd = url.indexOf("://");
        if (schemeEnd <= 0) return url;
        return url.substring(0, schemeEnd + 3) + "www." + url.substring(schemeEnd + 3);
    }
}
