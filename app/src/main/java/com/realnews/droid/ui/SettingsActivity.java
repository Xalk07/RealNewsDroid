package com.realnews.droid.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.Prefs;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.FeedStore;
import com.realnews.droid.core.HtmlUtil;

/**
 * Settings, ported from RNSettingsViewController with the new theme picker:
 * Light / Black / E-ink (requirement: e-ink is a real adaptation, not just
 * a white skin), article retention, per-feed item caps, network timeout and
 * the image cache.
 */
public class SettingsActivity extends BaseActivity {

    private static final int ROW_THEME = 0;
    private static final int ROW_LANGUAGE = 1;
    private static final int ROW_RETENTION = 2;
    private static final int ROW_MAX_ITEMS = 3;
    private static final int ROW_TIMEOUT = 4;
    private static final int ROW_CACHE_SIZE = 5;
    private static final int ROW_CLEAR_CACHE = 6;
    private static final int ROW_EXPORT = 7;
    private static final int ROW_IMPORT = 8;
    private static final int ROW_ABOUT = 9;
    private static final int ROW_VERSION = 10;
    private static final int ROW_COUNT = 11;

    /** Selectable languages: tag + native name. */
    private static final String[] LANG_TAGS = {"system", "en", "cs", "ru"};

    private ListView list;
    private SettingsAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setTitle(R.string.settings);

        list = new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(ThemeManager.separator()));
        list.setDividerHeight(1);
        list.setBackgroundColor(ThemeManager.groupedBackground());
        list.setSelector(ThemeManager.rowSelector());
        adapter = new SettingsAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                handleTap(position);
            }
        });
        setContentView(list);

        ThemeManager.styleActionBar(this, getActionBar(), true);
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    @Override
    protected void onStoreResumed() {
        adapter.notifyDataSetChanged();
    }

    private void handleTap(int row) {
        final FeedStore store = store();
        switch (row) {
            case ROW_THEME:
                pickTheme();
                break;
            case ROW_LANGUAGE:
                pickLanguage();
                break;
            case ROW_RETENTION: {
                final int[] days = {7, 14, 30, 0};
                CharSequence[] labels = {
                        getString(R.string.days7), getString(R.string.days14),
                        getString(R.string.days30), getString(R.string.days_forever)};
                showChoice(R.string.keep_articles, labels, new ChoiceCallback() {
                    @Override
                    public void onChoice(int which) {
                        store.setRetentionDays(days[which]);
                        store.save();
                        adapter.notifyDataSetChanged();
                    }
                });
                break;
            }
            case ROW_MAX_ITEMS: {
                final int[] items = {25, 50, 100, 0};
                CharSequence[] labels = {
                        getString(R.string.items_fmt, 25), getString(R.string.items_fmt, 50),
                        getString(R.string.items_fmt, 100), getString(R.string.unlimited)};
                showChoice(R.string.max_items_per_feed, labels, new ChoiceCallback() {
                    @Override
                    public void onChoice(int which) {
                        store.setMaxItemsPerFeed(items[which]);
                        store.save();
                        adapter.notifyDataSetChanged();
                    }
                });
                break;
            }
            case ROW_TIMEOUT: {
                final int[] secs = {1, 2, 3, 5, 10, 15, 30};
                CharSequence[] labels = new CharSequence[secs.length];
                for (int i = 0; i < secs.length; i++) {
                    labels[i] = getString(R.string.seconds_fmt, secs[i]);
                }
                showChoice(R.string.network_timeout, labels, new ChoiceCallback() {
                    @Override
                    public void onChoice(int which) {
                        store.setNetworkTimeout(secs[which]);
                        store.save();
                        adapter.notifyDataSetChanged();
                    }
                });
                break;
            }
            case ROW_CLEAR_CACHE:
                RealNewsApp.get(this).images().clearCache();
                Ui.toast(this, R.string.cache_cleared);
                adapter.notifyDataSetChanged();
                break;
            case ROW_EXPORT:
                exportFeeds();
                break;
            case ROW_IMPORT:
                importFeeds();
                break;
        }
    }

    private interface ChoiceCallback {
        void onChoice(int which);
    }

    private void showChoice(int titleRes, CharSequence[] labels, final ChoiceCallback cb) {
        new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        cb.onChoice(which);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * The language picker: system or a forced app language. Every open
     * activity recreates itself (they watch the same generation counter as
     * the theme picker).
     */
    private void pickLanguage() {
        final Prefs prefs = RealNewsApp.get(this).prefs();
        CharSequence[] labels = new CharSequence[LANG_TAGS.length];
        int current = 0;
        for (int i = 0; i < LANG_TAGS.length; i++) {
            if (LANG_TAGS[i].equals("system")) labels[i] = getString(R.string.lang_system);
            else if (LANG_TAGS[i].equals("en")) labels[i] = "English";
            else if (LANG_TAGS[i].equals("cs")) labels[i] = "Čeština";
            else labels[i] = "Русский";
            if (LANG_TAGS[i].equals(prefs.appLanguage())) current = i;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(R.string.language);
        b.setSingleChoiceItems(labels, current, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                prefs.setAppLanguage(LANG_TAGS[which]);
                dialog.dismiss();
                recreate();
            }
        });
        b.setNegativeButton(R.string.cancel, null);
        b.show();
    }

    /**
     * The theme picker: light, black, e-ink. Changing it recreates every
     * open screen (BaseActivity watches the theme generation counter).
     */
    private void pickTheme() {
        final Prefs prefs = RealNewsApp.get(this).prefs();
        final String[] keys = {ThemeManager.LIGHT, ThemeManager.BLACK, ThemeManager.EINK};
        CharSequence[] labels = {getString(R.string.theme_light), getString(R.string.theme_black),
                getString(R.string.theme_eink)};
        int current = 0;
        String cur = prefs.appTheme();
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(cur)) {
                current = i;
                break;
            }
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(R.string.theme);
        b.setSingleChoiceItems(labels, current, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                prefs.setAppTheme(keys[which]);
                ThemeManager.apply(prefs);
                dialog.dismiss();
                // Recreate this screen now; the others follow on resume.
                recreate();
            }
        });
        b.setNegativeButton(R.string.cancel, null);
        b.show();
    }

    // ------------------------------------------------------------ export/import

    /**
     * Copy every feed (URL, title, category) as JSON to the clipboard and
     * report the count in a popup - the "move my feeds to another device or
     * send them to someone" path.
     */
    private void exportFeeds() {
        int count = store().feedCount();
        if (count == 0) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.export_feeds)
                    .setMessage(R.string.no_feeds)
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }
        String json = store().exportFeeds();
        Ui.copyToClipboard(this, json);
        new AlertDialog.Builder(this)
                .setTitle(R.string.export_feeds)
                .setMessage(getString(R.string.export_result, count))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    /** Read feeds from the clipboard (the app's JSON export or one URL per line). */
    private void importFeeds() {
        String text = readClipboard();
        if (text == null || text.trim().length() == 0) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.import_feeds)
                    .setMessage(R.string.import_empty)
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }
        final FeedStore.ImportResult res = store().importFeeds(text);
        String message;
        if (res.added == 0 && res.skipped == 0) {
            message = getString(R.string.import_empty);
        } else {
            message = getString(R.string.import_result, res.added, res.skipped);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.import_feeds)
                .setMessage(message)
                .setPositiveButton(R.string.ok, null)
                .show();
        if (res.added > 0) {
            // Fill in the titles of the new feeds right away.
            store().refreshAll(null);
        }
    }

    @SuppressWarnings("deprecation")
    private String readClipboard() {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                return t == null ? null : t.toString();
            }
        } catch (Throwable ignore) {
        }
        try {
            android.text.ClipboardManager legacy =
                    (android.text.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (legacy != null && legacy.hasText()) return legacy.getText().toString();
        } catch (Throwable ignore) {
        }
        return null;
    }

    /** Version from the package manager - always matches build.gradle. */
    private String appVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    // -------------------------------------------------------------------- rows

    private class SettingsAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return ROW_COUNT;
        }

        @Override
        public Object getItem(int position) {
            return position;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView title;
            TextView detail;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                title = (TextView) row.getTag(R.id.row_title);
                detail = (TextView) row.getTag(R.id.row_detail);
            } else {
                row = new LinearLayout(SettingsActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(Ui.dp(SettingsActivity.this, 52));
                int pad = Ui.dp(SettingsActivity.this, 14);
                row.setPadding(pad, pad / 2, pad, pad / 2);

                title = new EinkTextView(SettingsActivity.this);
                title.setTextSize(15);
                row.addView(title, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                detail = new EinkTextView(SettingsActivity.this);
                detail.setTextSize(13);
                row.addView(detail, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                row.setTag(R.id.row_title, title);
                row.setTag(R.id.row_detail, detail);
            }

            FeedStore store = store();
            Prefs prefs = RealNewsApp.get(SettingsActivity.this).prefs();
            String themeLabel;
            if (ThemeManager.isEink()) themeLabel = getString(R.string.theme_eink);
            else if (ThemeManager.isBlack()) themeLabel = getString(R.string.theme_black);
            else themeLabel = getString(R.string.theme_light);

            switch (position) {
                case ROW_THEME:
                    title.setText(R.string.theme);
                    detail.setText(themeLabel);
                    break;
                case ROW_LANGUAGE: {
                    title.setText(R.string.language);
                    String tag = prefs.appLanguage();
                    String label;
                    if (tag.equals("en")) label = "English";
                    else if (tag.equals("cs")) label = "Čeština";
                    else if (tag.equals("ru")) label = "Русский";
                    else label = getString(R.string.lang_system);
                    detail.setText(label);
                    break;
                }
                case ROW_RETENTION:
                    title.setText(R.string.keep_articles);
                    detail.setText(store.getRetentionDays() == 0
                            ? getString(R.string.days_forever)
                            : getString(R.string.days_fmt, store.getRetentionDays()));
                    break;
                case ROW_MAX_ITEMS:
                    title.setText(R.string.max_items_per_feed);
                    detail.setText(store.getMaxItemsPerFeed() == 0
                            ? getString(R.string.unlimited)
                            : getString(R.string.items_fmt, store.getMaxItemsPerFeed()));
                    break;
                case ROW_TIMEOUT:
                    title.setText(R.string.network_timeout);
                    detail.setText(getString(R.string.seconds_fmt, store.getNetworkTimeout()));
                    break;
                case ROW_CACHE_SIZE:
                    title.setText(R.string.image_cache_size);
                    detail.setText(HtmlUtil.formatBytes(
                            RealNewsApp.get(SettingsActivity.this).images().diskCacheSize()));
                    break;
                case ROW_CLEAR_CACHE:
                    // Red is lost on e-ink; underline marks it as the
                    // destructive action there.
                    Ui.setErrorText(title, getString(R.string.clear_cache));
                    title.setTextColor(ThemeManager.rowTextColors(ThemeManager.errorText()));
                    detail.setText("");
                    break;
                case ROW_EXPORT:
                    title.setText(R.string.export_feeds);
                    detail.setText("");
                    break;
                case ROW_IMPORT:
                    title.setText(R.string.import_feeds);
                    detail.setText("");
                    break;
                case ROW_ABOUT:
                    title.setText(R.string.about);
                    detail.setText(getString(R.string.app_about) + "\n" + getString(R.string.language_note));
                    break;
                case ROW_VERSION:
                    title.setText(R.string.version);
                    // From the package manager, so it can never drift from
                    // the manifest again.
                    detail.setText(appVersion() + " (Android 4.4+)");
                    break;
            }

            if (position != ROW_CLEAR_CACHE) {
                title.setTextColor(ThemeManager.rowTextColors(ThemeManager.textPrimary()));
            }
            detail.setTextColor(ThemeManager.rowTextColors(ThemeManager.textSecondary()));
            return row;
        }
    }
}
