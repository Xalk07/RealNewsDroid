package com.realnews.droid.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.style.UnderlineSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.realnews.droid.R;
import com.realnews.droid.app.ThemeManager;

/**
 * Small shared UI helpers: themed toasts (no system icon, pure black and
 * white in e-ink), localized relative dates, underlined text for errors on
 * e-ink screens and misc utilities.
 */
public final class Ui {

    private Ui() {
    }

    public static int dp(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------------ toast

    /**
     * Toast with our own view. System toasts can carry the app icon on some
     * ROMs/devices, which stayed orange in the e-ink theme; a custom view
     * guarantees no icon and theme-correct colors.
     */
    public static void toast(Context c, CharSequence text) {
        Toast t = new Toast(c);
        TextView tv = new TextView(c);
        int padH = dp(c, 16);
        int padV = dp(c, 10);
        tv.setPadding(padH, padV, padH, padV);
        tv.setTextSize(15);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 8));
        if (ThemeManager.isEink()) {
            // Paper card with a black hairline, like ink-display popups.
            bg.setColor(Color.WHITE);
            bg.setStroke(Math.max(2, dp(c, 1)), Color.BLACK);
            tv.setTextColor(Color.BLACK);
        } else if (ThemeManager.isBlack()) {
            bg.setColor(0xFFE8E8EA);
            tv.setTextColor(0xFF101012);
        } else {
            bg.setColor(0xE61E1E22);
            tv.setTextColor(Color.WHITE);
        }
        tv.setBackgroundDrawable(bg);
        tv.setText(text);
        t.setView(tv);
        t.setDuration(Toast.LENGTH_SHORT);
        t.show();
    }

    public static void toast(Context c, int resId) {
        toast(c, c.getString(resId));
    }

    // --------------------------------------------------------- relative dates

    /** Localized "just now / N min ago / N h ago / N d ago / date". */
    public static String relativeDate(Context c, long epochMillis) {
        if (epochMillis <= 0) return "";
        long delta = (System.currentTimeMillis() - epochMillis) / 1000;
        if (delta < 0) delta = 0;
        if (delta < 60) return c.getString(R.string.rel_just_now);
        if (delta < 3600) return c.getString(R.string.rel_min_ago, delta / 60);
        if (delta < 86400) return c.getString(R.string.rel_hour_ago, delta / 3600);
        if (delta < 7 * 86400) return c.getString(R.string.rel_day_ago, delta / 86400);
        return java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT)
                .format(new java.util.Date(epochMillis));
    }

    /**
     * The exact publication moment in the device's own timezone and locale,
     * e.g. "31 декабря 2026 г., 02:00" (LONG date + SHORT time).
     */
    public static String exactDateTime(Context c, long epochMillis) {
        java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.LONG, java.text.DateFormat.SHORT);
        return df.format(new java.util.Date(epochMillis));
    }

    // -------------------------------------------------------------- underline

    /** Spannable with an underline across the whole text (e-ink errors). */
    public static CharSequence underlined(CharSequence s) {
        if (s == null) return "";
        SpannableString ss = new SpannableString(s);
        ss.setSpan(new UnderlineSpan(), 0, s.length(), 0);
        return ss;
    }

    /**
     * Set the text, underlined when the e-ink theme is active. Colored text
     * is invisible as an error state on a monochrome screen, so errors are
     * underlined there instead.
     */
    public static void setErrorText(TextView view, CharSequence text) {
        if (ThemeManager.isEink()) {
            view.setText(underlined(text));
        } else {
            view.setText(text);
        }
    }

    // ------------------------------------------------------------------- misc

    @SuppressWarnings("deprecation")
    public static void copyToClipboard(Context c, String text) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("RealNews", text));
                return;
            }
        } catch (Throwable ignore) {
        }
        try {
            android.text.ClipboardManager legacy =
                    (android.text.ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            legacy.setText(text);
        } catch (Throwable ignore) {
        }
    }

    public static void openUrl(Context c, String url) {
        if (url == null || url.length() == 0) return;
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url));
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            toast(c, url);
        }
    }

    public static void setSize(View v, int w, int h) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp == null) {
            lp = new ViewGroup.LayoutParams(w, h);
        } else {
            lp.width = w;
            lp.height = h;
        }
        v.setLayoutParams(lp);
    }

    public static boolean isEmpty(String s) {
        return s == null || s.trim().length() == 0;
    }
}
