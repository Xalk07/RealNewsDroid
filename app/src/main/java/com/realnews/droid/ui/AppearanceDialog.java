package com.realnews.droid.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.Prefs;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;

/**
 * Reader appearance sheet (the original's "aA" popover): reader theme,
 * font family and font size. Changes apply immediately.
 */
public class AppearanceDialog {

    public interface OnChange {
        void onAppearanceChanged();
    }

    private final Context context;
    private final Prefs prefs;
    private final OnChange onChange;

    public AppearanceDialog(Context context, OnChange onChange) {
        this.context = context;
        this.prefs = RealNewsApp.get(context).prefs();
        this.onChange = onChange;
    }

    public void show() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(context, 16);
        box.setPadding(pad, pad, pad, pad);

        box.addView(sectionLabel(R.string.reader_theme));
        box.addView(themeRow());

        box.addView(sectionLabel(R.string.font_family));
        box.addView(fontRow());

        box.addView(sectionLabel(R.string.font_size));
        box.addView(sizeRow());

        AlertDialog.Builder b = new AlertDialog.Builder(context);
        b.setTitle(R.string.appearance);
        b.setView(box);
        b.setNegativeButton(R.string.close, null);
        b.show();
    }

    private TextView sectionLabel(int resId) {
        TextView t = new TextView(context);
        t.setText(resId);
        t.setTextSize(12);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(ThemeManager.textSecondary());
        t.setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 4));
        return t;
    }

    private View themeRow() {
        String[] keys = {"auto", "day", "sepia", "night", "eink"};
        int[] labels = {R.string.theme_auto, R.string.theme_day, R.string.theme_sepia,
                R.string.theme_night, R.string.theme_eink};
        String current = prefs.readerTheme();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            Button btn = new Button(context, null, android.R.attr.buttonBarButtonStyle);
            btn.setText(labels[i]);
            btn.setTextSize(12);
            btn.setSingleLine(true);
            btn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            btn.setLayoutParams(lp);
            highlight(btn, key.equals(current));
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setReaderTheme(key);
                    changed();
                }
            });
            row.addView(btn);
        }
        return row;
    }

    private View fontRow() {
        final String[] fonts = {
                "Georgia, 'Noto Serif', serif",
                "'Helvetica Neue', Helvetica, Roboto, Arial, sans-serif",
                "'Courier New', monospace",
                "system-ui, sans-serif"
        };
        int[] labels = {R.string.font_serif, R.string.font_sans, R.string.font_mono, R.string.font_system};
        String current = prefs.readerFont();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < fonts.length; i++) {
            final String font = fonts[i];
            Button btn = new Button(context, null, android.R.attr.buttonBarButtonStyle);
            btn.setText(labels[i]);
            btn.setTextSize(12);
            btn.setSingleLine(true);
            btn.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            btn.setLayoutParams(lp);
            highlight(btn, font.equals(current));
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setReaderFont(font);
                    changed();
                }
            });
            row.addView(btn);
        }
        return row;
    }

    private View sizeRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        Button minus = new Button(context, null, android.R.attr.buttonBarButtonStyle);
        minus.setText("A−");
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setReaderFontSize(prefs.readerFontSize() - 2);
                changed();
            }
        });
        row.addView(minus, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView label = new TextView(context);
        label.setGravity(android.view.Gravity.CENTER);
        label.setTextSize(15);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setText(prefs.readerFontSize() + " pt");
        label.setTextColor(ThemeManager.textPrimary());
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button plus = new Button(context, null, android.R.attr.buttonBarButtonStyle);
        plus.setText("A+");
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setReaderFontSize(prefs.readerFontSize() + 2);
                changed();
            }
        });
        row.addView(plus, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setTag(label);
        return row;
    }

    private void highlight(Button btn, boolean on) {
        if (on) {
            btn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            btn.setTextColor(ThemeManager.accent());
        } else {
            btn.setTypeface(android.graphics.Typeface.DEFAULT);
            btn.setTextColor(ThemeManager.textPrimary());
        }
    }

    private void changed() {
        if (onChange != null) onChange.onAppearanceChanged();
    }
}
