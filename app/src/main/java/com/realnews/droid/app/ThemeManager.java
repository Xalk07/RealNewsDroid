package com.realnews.droid.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.View;

import com.realnews.droid.R;

/**
 * Central palette for the three app themes: light (classic RealNews look),
 * black (OLED-friendly dark) and e-ink (adapted for electronic paper in the
 * spirit of the ink-display project: pure black on white, no gradients or
 * shadows, inverted press states, black underlined links, grayscale media).
 */
public final class ThemeManager {

    public static final String LIGHT = "light";
    public static final String BLACK = "black";
    public static final String EINK = "eink";

    private static String current;

    private ThemeManager() {
    }

    public static String theme() {
        return current == null ? LIGHT : current;
    }

    public static boolean isEink() {
        return EINK.equals(theme());
    }

    public static boolean isBlack() {
        return BLACK.equals(theme());
    }

    /** Must be called before any activity content view is created. */
    public static void apply(Prefs prefs) {
        current = prefs.appTheme();
    }

    public static int themeResId() {
        if (BLACK.equals(theme())) return R.style.AppTheme_Black;
        if (EINK.equals(theme())) return R.style.AppTheme_Eink;
        return R.style.AppTheme_Light;
    }

    public static int fullscreenThemeResId() {
        if (BLACK.equals(theme())) return R.style.AppTheme_Fullscreen_Black;
        if (EINK.equals(theme())) return R.style.AppTheme_Fullscreen_Eink;
        return R.style.AppTheme_Fullscreen_Light;
    }

    // ------------------------------------------------------------ palette

    public static int windowBackground() {
        if (isBlack()) return 0xFF101012;
        if (isEink()) return Color.WHITE;
        return 0xFFF2F2F4;
    }

    public static int listBackground() {
        if (isBlack()) return 0xFF000000;
        if (isEink()) return Color.WHITE;
        return Color.WHITE;
    }

    public static int groupedBackground() {
        if (isBlack()) return 0xFF101012;
        if (isEink()) return Color.WHITE;
        return 0xFFF2F2F4;
    }

    public static int textPrimary() {
        if (isBlack()) return 0xFFE8E8EA;
        if (isEink()) return Color.BLACK;
        return 0xFF1E1E1E;
    }

    public static int textSecondary() {
        if (isBlack()) return 0xFF8E8E93;
        if (isEink()) return Color.BLACK;
        return 0xFF787880;
    }

    public static int separator() {
        if (isBlack()) return 0xFF2A2A2E;
        if (isEink()) return Color.BLACK;
        return 0xFFDBDBE0;
    }

    public static int accent() {
        if (isEink()) return Color.BLACK;
        return 0xFFEE7817; // RealNews orange
    }

    public static int accentDark() {
        if (isEink()) return Color.BLACK;
        return 0xFFC4550A;
    }

    public static int badgeBackground() {
        if (isBlack()) return 0xFF5EA3FF;
        if (isEink()) return Color.BLACK;
        return 0xFF267AE2;
    }

    public static int badgeText() {
        return isEink() ? Color.WHITE : Color.WHITE;
    }

    public static int errorText() {
        if (isBlack()) return 0xFFFF6961;
        if (isEink()) return Color.BLACK;
        return 0xFFCC3333;
    }

    public static int linkText() {
        if (isBlack()) return 0xFF5EA3FF;
        if (isEink()) return Color.BLACK;
        return 0xFF0066CC;
    }

    public static int errorBannerBackground() {
        if (isBlack()) return 0xFF3A1518;
        if (isEink()) return Color.WHITE;
        return 0xFFD94848;
    }

    public static int errorBannerText() {
        if (isBlack()) return 0xFFFFB4AE;
        if (isEink()) return Color.BLACK;
        return Color.WHITE;
    }

    // --------------------------------------------------------- drawables

    /** Action bar background: brand gradient (light/black), plain paper (eink). */
    public static Drawable actionBarBackground(Context ctx) {
        if (isEink()) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.WHITE);
            // 2px black rule under the bar, like ink-display's bar top border.
            bg.setStroke(Math.round(2 * ctx.getResources().getDisplayMetrics().density), Color.BLACK);
            return bg;
        }
        int top = isBlack() ? 0xFF33333A : 0xFFF2821E;
        int bottom = isBlack() ? 0xFF101014 : 0xFFB94B05;
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        return g;
    }

    /** List row selector: ink inverts (black with white text), others tint. */
    public static StateListDrawable rowSelector() {
        StateListDrawable s = new StateListDrawable();
        if (isEink()) {
            s.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(Color.BLACK));
        } else if (isBlack()) {
            s.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xFF242429));
            s.addState(new int[]{android.R.attr.state_activated}, new ColorDrawable(0xFF242429));
        } else {
            s.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xFFD9E7F9));
        }
        s.addState(new int[0], new ColorDrawable(android.R.color.transparent));
        return s;
    }

    /** Text color state list that inverts on press in e-ink mode. */
    public static ColorStateList rowTextColors(final int normal) {
        if (isEink()) {
            return new ColorStateList(new int[][]{
                    new int[]{android.R.attr.state_pressed},
                    new int[]{}
            }, new int[]{Color.WHITE, normal});
        }
        return new ColorStateList(new int[][]{new int[]{}}, new int[]{normal});
    }

    /** Rounded badge drawable for unread counts. */
    public static GradientDrawable badgeBackgroundDrawable() {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        if (isEink()) {
            g.setColor(Color.BLACK);
        } else if (isBlack()) {
            g.setColor(0xFF5EA3FF);
        } else {
            g.setColor(0xFF267AE2);
        }
        g.setCornerRadius(28);
        return g;
    }

    /** E-ink adaptation for any view: disable overscroll glow. */
    public static void adaptListView(android.widget.AbsListView list) {
        if (isEink()) {
            list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        }
    }

    // ------------------------------------------------------------- action bar

    /**
     * Style an action bar for the current theme.
     *
     * The main screen hides the app logo in EVERY theme - the logo's slot is
     * what pushed the menu buttons into the overflow on roomy phones.
     * Screens with up-navigation keep the logo as the back affordance,
     * picked by Android version: a crisp vector on 8+ (orange for
     * light/black, framed monochrome for e-ink), the rounded PNG
     * (orange or grayscale) on older devices.
     */
    public static void styleActionBar(Context ctx, android.app.ActionBar ab, boolean upNavigation) {
        if (ab == null) return;
        ab.setBackgroundDrawable(actionBarBackground(ctx));
        if (upNavigation) {
            ab.setDisplayHomeAsUpEnabled(true);
            Drawable logo = barLogo(ctx);
            if (logo != null) {
                try {
                    ab.setIcon(logo.mutate());
                } catch (Throwable ignore) {
                }
            }
        } else {
            ab.setDisplayShowHomeEnabled(false);
        }
    }

    /** The action bar logo for the current theme and Android version. */
    @SuppressWarnings("deprecation")
    private static Drawable barLogo(Context ctx) {
        try {
            if (isEink()) {
                if (Build.VERSION.SDK_INT >= 26) {
                    return ctx.getResources().getDrawable(R.drawable.ic_logo_bar_eink);
                }
                return ctx.getResources().getDrawable(R.drawable.ic_launcher_bw);
            }
            if (Build.VERSION.SDK_INT >= 26) {
                return ctx.getResources().getDrawable(R.drawable.ic_logo_bar);
            }
            return ctx.getResources().getDrawable(R.mipmap.ic_launcher);
        } catch (Throwable t) {
            return null;
        }
    }
}
