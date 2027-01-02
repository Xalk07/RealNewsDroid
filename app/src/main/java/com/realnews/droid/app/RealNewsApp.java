package com.realnews.droid.app;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.realnews.droid.core.FeedStore;
import com.realnews.droid.core.TlsCompat;
import com.realnews.droid.ui.ImageLoader;

/**
 * Application entry point: owns the FeedStore singleton, the image loader,
 * the main-thread handler and theme state.
 */
public class RealNewsApp extends Application {

    private static RealNewsApp instance;

    private FeedStore store;
    private ImageLoader imageLoader;
    private Prefs prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void attachBaseContext(Context base) {
        // Remember the device's real locale before any override touches it,
        // so "System" in Settings → Language always returns to it.
        AppLocale.captureDeviceLocale();
        // Apply the in-app language override before any resources are used.
        super.attachBaseContext(AppLocale.wrap(base));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new Prefs(this);
        ThemeManager.apply(prefs);
        TlsCompat.install();
        store = new FeedStore(getFilesDir());
        imageLoader = new ImageLoader(this);
    }

    public static RealNewsApp get() {
        return instance;
    }

    public static RealNewsApp get(Context context) {
        return instance != null ? instance : (RealNewsApp) context.getApplicationContext();
    }

    public FeedStore store() {
        return store;
    }

    public ImageLoader images() {
        return imageLoader;
    }

    public Prefs prefs() {
        return prefs;
    }

    public Handler mainHandler() {
        return mainHandler;
    }

    /** Marshal a store callback onto the main thread. */
    public static void onMain(Runnable r) {
        instance.mainHandler.post(r);
    }
}
