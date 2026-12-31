package com.realnews.droid.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Small SharedPreferences wrapper: app theme, reader appearance.
 */
public final class Prefs {

    private static final String FILE = "realnews";
    private static final String KEY_APP_THEME = "app_theme";       // light|black|eink
    private static final String KEY_APP_LANGUAGE = AppLocale.KEY;  // system|en|cs|ru
    private static final String KEY_READER_THEME = "reader_theme"; // auto|day|sepia|night|eink
    private static final String KEY_READER_FONT = "reader_font";   // css font-family string
    private static final String KEY_READER_FONT_SIZE = "reader_font_size";
    private static final String KEY_THEME_GEN = "theme_generation";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // App theme -----------------------------------------------------------

    public String appTheme() {
        String t = sp.getString(KEY_APP_THEME, "light");
        if (!t.equals("light") && !t.equals("black") && !t.equals("eink")) t = "light";
        return t;
    }

    public void setAppTheme(String theme) {
        sp.edit().putString(KEY_APP_THEME, theme)
                .putInt(KEY_THEME_GEN, sp.getInt(KEY_THEME_GEN, 0) + 1)
                .apply();
    }

    /** Bumped every time the theme changes so open activities can recreate. */
    public int themeGeneration() {
        return sp.getInt(KEY_THEME_GEN, 0);
    }

    // App language -----------------------------------------------------------

    public String appLanguage() {
        String t = sp.getString(KEY_APP_LANGUAGE, "system");
        return AppLocale.isValidTag(t) ? t : "system";
    }

    /**
     * Set the app language and bump the generation counter so open
     * activities recreate themselves with the new locale.
     */
    public void setAppLanguage(String tag) {
        if (!AppLocale.isValidTag(tag)) return;
        sp.edit().putString(KEY_APP_LANGUAGE, tag)
                .putInt(KEY_THEME_GEN, sp.getInt(KEY_THEME_GEN, 0) + 1)
                .apply();
    }

    // Reader theme ----------------------------------------------------------

    public String readerTheme() {
        String t = sp.getString(KEY_READER_THEME, "auto");
        if (!t.equals("auto") && !t.equals("day") && !t.equals("sepia")
                && !t.equals("night") && !t.equals("eink")) t = "auto";
        return t;
    }

    public void setReaderTheme(String theme) {
        sp.edit().putString(KEY_READER_THEME, theme).apply();
    }

    /** Resolve "auto" against the current app theme. */
    public String effectiveReaderTheme() {
        String t = readerTheme();
        if (!t.equals("auto")) return t;
        String app = appTheme();
        if (app.equals("black")) return "night";
        if (app.equals("eink")) return "eink";
        return "day";
    }

    // Reader typography ------------------------------------------------------

    public String readerFont() {
        return sp.getString(KEY_READER_FONT, "Georgia, 'Noto Serif', serif");
    }

    public void setReaderFont(String font) {
        sp.edit().putString(KEY_READER_FONT, font).apply();
    }

    public int readerFontSize() {
        int s = sp.getInt(KEY_READER_FONT_SIZE, 16);
        if (s < 12) s = 12;
        if (s > 28) s = 28;
        return s;
    }

    public void setReaderFontSize(int size) {
        if (size < 12) size = 12;
        if (size > 28) size = 28;
        sp.edit().putInt(KEY_READER_FONT_SIZE, size).apply();
    }
}
