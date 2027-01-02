package com.realnews.droid.app;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;

import java.util.Locale;

/**
 * In-app language override (System / English / Čeština / Русский) without
 * any support library: every activity and the application attach a context
 * configured with the chosen locale.
 *
 * The preference key must stay in sync with Prefs.KEY_APP_LANGUAGE.
 */
public final class AppLocale {

    public static final String PREF_FILE = "realnews";
    public static final String KEY = "app_language";

    private AppLocale() {
    }

    /**
     * The device's own locale, captured once at process start BEFORE any
     * override is applied. It has to be cached: after Locale.setDefault()
     * (or the pre-N in-place resources update) the "system" locale is no
     * longer observable - LocaleList.getDefault() puts the default first -
     * which used to make System → Русский → System stick on Russian.
     */
    private static volatile Locale deviceLocale;

    /** Call from Application.attachBaseContext before any wrap(). */
    public static void captureDeviceLocale() {
        if (deviceLocale != null) return;
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                deviceLocale = android.os.LocaleList.getDefault().get(0);
            }
        } catch (Throwable ignore) {
        }
        if (deviceLocale == null) {
            try {
                deviceLocale = Resources.getSystem().getConfiguration().locale;
            } catch (Throwable ignore) {
            }
        }
    }

    /** Read the saved language tag with the raw base context. */
    public static String savedTag(Context base) {
        try {
            return base.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
                    .getString(KEY, "system");
        } catch (Throwable t) {
            return "system";
        }
    }

    public static Context wrap(Context base) {
        return wrapTo(base, savedTag(base));
    }

    public static Context wrapTo(Context base, String tag) {
        Locale locale = localeFor(tag);
        Locale.setDefault(locale);
        if (Build.VERSION.SDK_INT >= 24) {
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.setLocale(locale);
            // Keep the layout direction consistent with the locale.
            return base.createConfigurationContext(cfg);
        }
        // Pre-N: update this process's resources in place.
        Resources res = base.getResources();
        Configuration cfg = new Configuration(res.getConfiguration());
        cfg.locale = locale;
        res.updateConfiguration(cfg, res.getDisplayMetrics());
        return base;
    }

    /** The locale for a tag; "system" resolves to the captured device locale. */
    public static Locale localeFor(String tag) {
        if (tag == null || tag.equals("system")) {
            Locale captured = deviceLocale;
            if (captured != null) return captured;
            if (Build.VERSION.SDK_INT >= 24) {
                try {
                    return android.os.LocaleList.getDefault().get(0);
                } catch (Throwable ignore) {
                }
            }
            return Resources.getSystem().getConfiguration().locale;
        }
        if (tag.equals("cs")) return new Locale("cs");
        if (tag.equals("ru")) return new Locale("ru");
        return new Locale("en");
    }

    /** True when the tag is one this app can select. */
    public static boolean isValidTag(String tag) {
        return tag != null && (tag.equals("system") || tag.equals("en")
                || tag.equals("cs") || tag.equals("ru"));
    }
}
