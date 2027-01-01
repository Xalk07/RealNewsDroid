package com.realnews.droid.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.ImageView;

import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.Http;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Image loader with a small LRU memory cache plus a disk cache, ported from
 * RNImageLoader. In e-ink mode every bitmap is converted to grayscale with a
 * ColorMatrixColorFilter so favicons, thumbnails and photos match the
 * monochrome screen.
 */
public class ImageLoader {

    public interface Listener {
        void onImageLoaded(String url);
    }

    private static final int MEM_CACHE_LIMIT = 40;
    private static final int MAX_DIMEN = 1024;

    private final Context context;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    /** URL -> listener list, for views waiting on a download. */
    private final Map<String, java.util.List<Listener>> waiting = new HashMap<String, java.util.List<Listener>>();

    private final LinkedHashMap<String, Bitmap> memCache =
            new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    return size() > MEM_CACHE_LIMIT;
                }
            };

    public ImageLoader(Context context) {
        this.context = context.getApplicationContext();
    }

    private File cacheFile(String url) {
        return new File(RealNewsApp.get(context).store().cacheDir(), md5(url));
    }

    /**
     * Show the image for the URL when it is available (memory, disk or after
     * download), otherwise clear the view. Always call from the main thread.
     */
    public void display(final ImageView view, String url, final int placeholderResId) {
        display(view, url, placeholderResId, false);
    }

    /**
     * Same as {@link #display(ImageView, String, int)} with the favicon
     * "gray icon background" option: when enabled, the loaded bitmap is
     * composited over a small rounded gray pad so white favicons stay
     * visible on light lists (the port of the original's
     * scaledIconImage:toSize:background:).
     */
    public void display(final ImageView view, String url, final int placeholderResId,
                        final boolean grayBackground) {
        display(view, url, placeholderResId, null, grayBackground);
    }

    /**
     * Show the image with a programmatic placeholder drawable. The
     * placeholder is what the view shows while loading AND after a failed
     * load - before this, an icon with no cached bitmap was set to null
     * (invisible), so feed placeholder icons flickered away and popped
     * back whenever rows were recycled.
     */
    public void display(final ImageView view, String url, int placeholderResId,
                        final Drawable placeholderDrawable, final boolean grayBackground) {
        if (url == null || url.length() == 0) {
            setPlaceholder(view, placeholderResId, placeholderDrawable);
            return;
        }
        view.setTag(url);
        final int targetPx = targetSizePx(view);
        Bitmap cached = fromMem(url);
        if (cached != null) {
            setImageBitmap(view, decorate(cached, grayBackground, targetPx));
            return;
        }
        setPlaceholder(view, placeholderResId, placeholderDrawable);
        request(url, new Listener() {
            @Override
            public void onImageLoaded(String u) {
                Bitmap b = fromMem(u);
                if (view.getTag() == null || !view.getTag().equals(u)) return;
                if (b != null) {
                    setImageBitmap(view, decorate(b, grayBackground, targetPx));
                } else {
                    // Download failed: keep the placeholder on screen.
                    setPlaceholder(view, 0, placeholderDrawable);
                }
            }
        });
    }

    /** The pixel size to render this view's image at (layout params or 32dp). */
    private static int targetSizePx(ImageView view) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp != null && lp.width > 0) return lp.width;
        return Math.max(32, view.getResources().getDisplayMetrics().widthPixels / 16);
    }

    /** Copy src onto a rounded gray pad (skipped when the option is off). */
    private static Bitmap decorate(Bitmap src, boolean grayBackground, int targetPx) {
        if (!grayBackground || src == null) return src;
        try {
            int size = Math.max(8, targetPx);
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                    size, size, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(out);
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
            // Gray pad (0.75 white, like the iOS original) with rounded corners.
            paint.setColor(0xFFBFBFBF);
            android.graphics.RectF pad = new android.graphics.RectF(0, 0, size, size);
            canvas.drawRoundRect(pad, size * 0.14f, size * 0.14f, paint);
            // Favicon scaled to fit inside with a small inset.
            float inset = size * 0.07f;
            float box = size - 2 * inset;
            float scale = Math.min(box / src.getWidth(), box / src.getHeight());
            float dw = src.getWidth() * scale;
            float dh = src.getHeight() * scale;
            android.graphics.RectF dst = new android.graphics.RectF(
                    (size - dw) / 2f, (size - dh) / 2f, (size + dw) / 2f, (size + dh) / 2f);
            canvas.drawBitmap(src, null, dst, paint);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    private void setImageBitmap(ImageView view, Bitmap bmp) {
        view.setImageBitmap(bmp);
        applyEinkFilter(view);
    }

    private void setPlaceholder(ImageView view, int resId, Drawable drawable) {
        if (resId != 0) {
            view.setImageResource(resId);
            applyEinkFilter(view);
        } else if (drawable != null) {
            view.setImageDrawable(drawable);
            applyEinkFilter(view);
        } else {
            view.setImageDrawable(null);
        }
    }

    /** Grayscale filter for the e-ink theme (images and emoji stay usable). */
    public static void applyEinkFilter(ImageView view) {
        if (ThemeManager.isEink()) {
            view.setColorFilter(GRAYSCALE);
        } else {
            view.setColorFilter(null);
        }
    }

    private static final ColorMatrixColorFilter GRAYSCALE = makeGrayscale();

    private static ColorMatrixColorFilter makeGrayscale() {
        return new ColorMatrixColorFilter(new android.graphics.ColorMatrix(new float[]{
                0.299f, 0.587f, 0.114f, 0, 0,
                0.299f, 0.587f, 0.114f, 0, 0,
                0.299f, 0.587f, 0.114f, 0, 0,
                0, 0, 0, 1, 0
        }));
    }

    private synchronized void putMem(String url, Bitmap bmp) {
        memCache.put(url, bmp);
    }

    private synchronized Bitmap fromMem(String url) {
        return memCache.get(url);
    }

    /** Public memory-cache lookup for consumers that just requested a URL. */
    public Bitmap cached(String url) {
        return fromMem(url);
    }

    /** Async load: memory -> disk -> network; notifies listeners on the main thread. */
    public void request(final String url, final Listener listener) {
        if (url == null || url.length() == 0) return;
        synchronized (waiting) {
            java.util.List<Listener> list = waiting.get(url);
            if (list != null) {
                // Already downloading: just subscribe.
                if (listener != null) list.add(listener);
                return;
            }
            list = new java.util.ArrayList<Listener>(1);
            if (listener != null) list.add(listener);
            waiting.put(url, list);
        }
        pool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                // disk
                File f = cacheFile(url);
                if (f.exists()) {
                    bmp = decode(f.getAbsolutePath(), MAX_DIMEN);
                    if (bmp == null) f.delete();
                }
                if (bmp == null) {
                    int timeout = RealNewsApp.get(context).store().getNetworkTimeout();
                    Http.Response resp = Http.getBounded(url, timeout, timeout * 2L + 10L);
                    if (resp.error == null && resp.status == 200 && resp.body != null && resp.body.length > 0) {
                        bmp = decodeBytes(resp.body, MAX_DIMEN);
                        if (bmp != null) {
                            try {
                                FileOutputStream out = new FileOutputStream(f);
                                bmp.compress(Bitmap.CompressFormat.PNG, 90, out);
                                out.close();
                            } catch (Exception ignore) {
                            }
                        }
                    }
                }
                if (bmp != null) {
                    putMem(url, bmp);
                } else {
                    // remember the failure so we do not loop on dead URLs
                    failureCache.put(url, System.currentTimeMillis());
                }
                final Bitmap result = bmp;
                java.util.List<Listener> toNotify;
                synchronized (waiting) {
                    toNotify = waiting.remove(url);
                }
                if (toNotify != null) {
                    final java.util.List<Listener> listeners = toNotify;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            for (Listener l : listeners) {
                                try {
                                    l.onImageLoaded(url);
                                } catch (Throwable ignore) {
                                }
                            }
                        }
                    });
                }
            }
        });
    }

    private final HashMap<String, Long> failureCache = new HashMap<String, Long>();
    private static final long FAILURE_TTL = 10 * 60 * 1000L;

    public boolean recentlyFailed(String url) {
        Long t = failureCache.get(url);
        if (t == null) return false;
        if (System.currentTimeMillis() - t > FAILURE_TTL) {
            failureCache.remove(url);
            return false;
        }
        return true;
    }

    private static Bitmap decode(String path, int maxDimen) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sampleSize(o.outWidth, o.outHeight, maxDimen);
            return BitmapFactory.decodeFile(path, o);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap decodeBytes(byte[] data, int maxDimen) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sampleSize(o.outWidth, o.outHeight, maxDimen);
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int sampleSize(int w, int h, int maxDimen) {
        int size = 1;
        while (w / size > maxDimen || h / size > maxDimen) size *= 2;
        return size;
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }

    public void clearCache() {
        synchronized (memCache) {
            memCache.clear();
        }
        synchronized (waiting) {
            waiting.clear();
        }
        RealNewsApp.get(context).store().clearImageCache();
    }

    public long diskCacheSize() {
        return RealNewsApp.get(context).store().cacheSizeBytes();
    }
}
