package com.realnews.droid.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.Feed;
import com.realnews.droid.core.FeedDiscovery;
import com.realnews.droid.core.FeedStore;

import java.util.List;

/**
 * Add or edit a feed, ported from RNAddFeedViewController: URL + "Find"
 * autodiscovery, optional title/category, favicon background switch,
 * starter presets and the https -> http fallback for old servers.
 */
public class AddFeedActivity extends BaseActivity {

    private static final int MENU_SAVE = 1;

    private static final Object[][] PRESETS = {
            {"ČT24 - Hlavní zprávy", "https://ct24.ceskatelevize.cz/rss/hlavni-zpravy", "Zprávy"},
            {"iROZHLAS - Domov", "https://www.irozhlas.cz/rss/irozhlas/zpravy-domov", "Zprávy"},
            {"BBC Global News Podcast", "https://podcasts.files.bbci.co.uk/p02nq0gn.rss", "Podcasty"},
            {"BBC News - World", "https://feeds.bbci.co.uk/news/world/rss.xml", "News"},
            {"Hacker News", "https://news.ycombinator.com/rss", "Tech"},
            {"Ars Technica", "https://feeds.arstechnica.com/arstechnica/index", "Tech"},
            {"NASA News Releases", "https://www.nasa.gov/news-release/feed/", "Science"},
    };

    private Feed editFeed; // non-null when editing

    private EditText urlField;
    private EditText titleField;
    private EditText categoryField;
    private Switch iconBackgroundSwitch;
    private Button findButton;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String feedUrl = getIntent().getStringExtra("feedUrl");
        if (feedUrl != null) {
            for (Feed f : store().feeds()) {
                if (f.url != null && f.url.equals(feedUrl)) {
                    editFeed = f;
                    break;
                }
            }
        }

        setTitle(editFeed != null ? R.string.edit_feed : R.string.add_feed);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ThemeManager.groupedBackground());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // --- URL row (with the Find button) -------------------------------
        box.addView(sectionHeader(getString(R.string.feed_details)));
        LinearLayout urlRow = formRow();
        urlField = new EditText(this);
        urlField.setHint(R.string.feed_url_placeholder);
        urlField.setSingleLine();
        urlField.setTextSize(15);
        if (editFeed != null) urlField.setText(editFeed.url);
        urlRow.addView(urlField, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        findButton = new Button(this, null, android.R.attr.buttonBarButtonStyle);
        findButton.setText(R.string.find_feed);
        findButton.setTextSize(13);
        findButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                discover();
            }
        });
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbp.leftMargin = Ui.dp(this, 6);
        urlRow.addView(findButton, fbp);
        box.addView(urlRow);

        // --- Title / category / switch -------------------------------------
        LinearLayout titleRow = formRow();
        titleField = new EditText(this);
        titleField.setHint(R.string.feed_title_optional);
        titleField.setSingleLine();
        titleField.setTextSize(15);
        if (editFeed != null) titleField.setText(editFeed.title);
        titleRow.addView(titleField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(titleRow);

        LinearLayout catRow = formRow();
        categoryField = new EditText(this);
        categoryField.setHint(R.string.category_optional);
        categoryField.setSingleLine();
        categoryField.setTextSize(15);
        if (editFeed != null) categoryField.setText(editFeed.category);
        catRow.addView(categoryField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(catRow);

        LinearLayout switchRow = formRow();
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        iconBackgroundSwitch = new Switch(this);
        iconBackgroundSwitch.setText(R.string.favicon_background);
        iconBackgroundSwitch.setTextSize(14);
        iconBackgroundSwitch.setTextColor(ThemeManager.textPrimary());
        iconBackgroundSwitch.setChecked(editFeed == null || editFeed.iconBackgroundEnabled);
        // Editing an existing feed: the toggle applies immediately, so the
        // change survives leaving the screen without pressing Save.
        // (Registered after setChecked, so the initial state does not fire.)
        if (editFeed != null) {
            final Feed feedBeingEdited = editFeed;
            iconBackgroundSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    feedBeingEdited.iconBackgroundEnabled = isChecked;
                    store().save();
                }
            });
        }
        switchRow.addView(iconBackgroundSwitch, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(switchRow);

        // --- Presets ---------------------------------------------------------
        box.addView(sectionHeader(getString(R.string.popular_feeds)));
        for (final Object[] p : PRESETS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            int pad = Ui.dp(this, 12);
            row.setPadding(pad, Ui.dp(this, 8), pad, Ui.dp(this, 8));
            row.setBackgroundDrawable(ThemeManager.rowSelector());
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    urlField.setText((String) p[1]);
                    if (titleField.getText().length() == 0) titleField.setText((String) p[0]);
                    categoryField.setText((String) p[2]);
                }
            });

            TextView t = new EinkTextView(this);
            t.setText((String) p[0]);
            t.setTextSize(15);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            t.setTextColor(ThemeManager.textPrimary());
            row.addView(t);

            TextView u = new EinkTextView(this);
            u.setText((String) p[1]);
            u.setTextSize(12);
            u.setTextColor(ThemeManager.textSecondary());
            row.addView(u);
            box.addView(row);
        }

        setContentView(scroll);

        ThemeManager.styleActionBar(this, getActionBar(), true);
    }

    private TextView sectionHeader(String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextSize(12);
        h.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        h.setTextColor(ThemeManager.textSecondary());
        int pad = Ui.dp(this, 12);
        h.setPadding(pad, pad, pad, Ui.dp(this, 4));
        return h;
    }

    private LinearLayout formRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(ThemeManager.listBackground());
        int pad = Ui.dp(this, 12);
        row.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 4));
        return row;
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    // -------------------------------------------------------------- discovery

    private void discover() {
        final String input = urlField.getText().toString().trim();
        if (input.length() == 0) return;
        String url = input;
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
            urlField.setText(url);
        }
        setBusy(true);
        final String finalUrl = url;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<FeedDiscovery.Discovered> found =
                        FeedDiscovery.discoverSync(finalUrl, store().getNetworkTimeout());
                RealNewsApp.onMain(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false);
                        if (found.size() == 1) {
                            FeedDiscovery.Discovered f = found.get(0);
                            urlField.setText(f.url);
                            if (titleField.getText().length() == 0
                                    && f.title != null && f.title.length() > 0) {
                                titleField.setText(f.title);
                            }
                            Ui.toast(AddFeedActivity.this,
                                    getString(R.string.feed_found) + "\n" + f.url);
                        } else if (found.size() > 1) {
                            chooseDiscovered(found);
                        } else {
                            new AlertDialog.Builder(AddFeedActivity.this)
                                    .setTitle(R.string.no_feed_found)
                                    .setMessage(R.string.no_feed_found_message)
                                    .setPositiveButton(R.string.ok, null)
                                    .show();
                        }
                    }
                });
            }
        }).start();
    }

    private void chooseDiscovered(final List<FeedDiscovery.Discovered> found) {
        CharSequence[] titles = new CharSequence[found.size()];
        for (int i = 0; i < found.size(); i++) {
            FeedDiscovery.Discovered f = found.get(i);
            titles[i] = f.title != null && f.title.length() > 0 ? f.title : f.url;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.choose_feed)
                .setItems(titles, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        FeedDiscovery.Discovered f = found.get(which);
                        urlField.setText(f.url);
                        if (titleField.getText().length() == 0
                                && f.title != null && f.title.length() > 0) {
                            titleField.setText(f.title);
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        if (findButton != null) findButton.setEnabled(!busy);
        invalidateOptionsMenu();
    }

    // -------------------------------------------------------------------- save

    private void save() {
        if (busy) return;
        String url = urlField.getText().toString().trim();
        String title = titleField.getText().toString().trim();
        String cat = categoryField.getText().toString().trim();

        if (url.length() == 0) {
            Ui.toast(this, R.string.enter_feed_url);
            return;
        }
        final boolean inferredScheme = !url.startsWith("http://") && !url.startsWith("https://");
        if (inferredScheme) url = "https://" + url;

        if (editFeed != null) {
            editFeed.url = url;
            editFeed.title = title.length() > 0 ? title : url;
            editFeed.category = cat;
            editFeed.iconBackgroundEnabled = iconBackgroundSwitch != null
                    ? iconBackgroundSwitch.isChecked() : editFeed.iconBackgroundEnabled;
            store().save();
            store().refreshFeed(editFeed, true, null);
            finish();
            return;
        }

        setBusy(true);
        final String finalUrl = url;
        final String finalTitle = title;
        final String finalCat = cat;

        store().addFeed(finalUrl, finalTitle, finalCat, new FeedStore.Callback<FeedStore.AddResult>() {
            @Override
            public void onResult(final FeedStore.AddResult result) {
                RealNewsApp.onMain(new Runnable() {
                    @Override
                    public void run() {
                        if (result.feed != null) {
                            applySwitch(result.feed);
                            store().save();
                            finish();
                            return;
                        }
                        // https failed and the user typed no scheme: retry http.
                        if (inferredScheme && finalUrl.startsWith("https://")) {
                            final String httpUrl = "http://" + finalUrl.substring(8);
                            store().addFeed(httpUrl, finalTitle, finalCat,
                                    new FeedStore.Callback<FeedStore.AddResult>() {
                                        @Override
                                        public void onResult(final FeedStore.AddResult r2) {
                                            RealNewsApp.onMain(new Runnable() {
                                                @Override
                                                public void run() {
                                                    if (r2.feed != null) {
                                                        applySwitch(r2.feed);
                                                        store().save();
                                                        finish();
                                                    } else {
                                                        failAdd(r2.error != null ? r2.error : result.error);
                                                    }
                                                }
                                            });
                                        }
                                    });
                            return;
                        }
                        failAdd(result.error);
                    }
                });
            }
        });
    }

    private void applySwitch(Feed feed) {
        if (iconBackgroundSwitch != null) {
            feed.iconBackgroundEnabled = iconBackgroundSwitch.isChecked();
        }
    }

    private void failAdd(String error) {
        setBusy(false);
        new AlertDialog.Builder(this)
                .setTitle(R.string.feed_error)
                .setMessage(error)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    // -------------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, MENU_SAVE, 0, R.string.save)
                .setIcon(IconPainter.plus(Ui.dp(this, 24),
                        ThemeManager.isEink() ? android.graphics.Color.BLACK : android.graphics.Color.WHITE))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_SAVE) {
            save();
            return true;
        } else if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
