package com.realnews.droid.ui;

import android.app.Activity;
import android.os.Bundle;

import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.Feed;
import com.realnews.droid.core.FeedItem;
import com.realnews.droid.core.FeedStore;

/**
 * Common activity plumbing: applies the current theme, recreates open
 * activities when the theme changes in Settings, registers as a store
 * listener with main-thread marshaling and flushes pending saves on pause.
 */
public abstract class BaseActivity extends Activity implements FeedStore.Listener {

    private int themeGen;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        // In-app language override (Settings → Language).
        super.attachBaseContext(com.realnews.droid.app.AppLocale.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(RealNewsApp.get(this).prefs());
        setTheme(ThemeManager.themeResId());
        super.onCreate(savedInstanceState);
        themeGen = RealNewsApp.get(this).prefs().themeGeneration();
    }

    @Override
    protected void onResume() {
        super.onResume();
        int gen = RealNewsApp.get(this).prefs().themeGeneration();
        if (gen != themeGen) {
            themeGen = gen;
            recreate();
            return;
        }
        store().addListener(this);
        onStoreResumed();
    }

    @Override
    protected void onPause() {
        store().removeListener(this);
        store().flushPendingSaves();
        super.onPause();
    }

    protected FeedStore store() {
        return RealNewsApp.get(this).store();
    }

    protected void onStoreResumed() {
    }

    /** Store callbacks arrive on worker threads; marshal to main. */

    @Override
    public void onFeedsChanged() {
        RealNewsApp.onMain(new Runnable() {
            @Override
            public void run() {
                onFeedsChangedMain();
            }
        });
    }

    @Override
    public void onFeedUpdated(final Feed feed) {
        RealNewsApp.onMain(new Runnable() {
            @Override
            public void run() {
                onFeedUpdatedMain(feed);
            }
        });
    }

    @Override
    public void onItemChanged(final FeedItem item) {
        RealNewsApp.onMain(new Runnable() {
            @Override
            public void run() {
                onItemChangedMain(item);
            }
        });
    }

    protected void onFeedsChangedMain() {
    }

    protected void onFeedUpdatedMain(Feed feed) {
    }

    protected void onItemChangedMain(FeedItem item) {
    }
}
