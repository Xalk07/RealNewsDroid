package com.realnews.droid.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.Feed;
import com.realnews.droid.core.FeedItem;
import com.realnews.droid.core.FeedStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Article list for one feed, or the All Unread / Starred smart views.
 * Ported from RNItemListViewController: live search, error banner with the
 * retry/edit/copy-error popup, mark-all-read and pull-to-refresh.
 */
public class ItemListActivity extends BaseActivity {

    private static final int MENU_MARK_READ = 1;
    private static final int MENU_REFRESH = 2;

    private String mode = "feed";
    private Feed feed;           // null for smart views
    private PullToRefreshListView list;
    private LinearLayout headerBox;
    private EditText searchField;
    private TextView errorBanner;
    private ItemAdapter adapter;
    private EinkScrollOverlay einkOverlay;

    private String searchText = "";
    private List<FeedItem> allItems = new ArrayList<FeedItem>();
    private List<FeedItem> shownItems = new ArrayList<FeedItem>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mode = getIntent().getStringExtra("mode");
        if (mode == null) mode = "feed";
        String feedUrl = getIntent().getStringExtra("feedUrl");
        if (feedUrl != null) {
            for (Feed f : store().feeds()) {
                if (f.url != null && f.url.equals(feedUrl)) {
                    feed = f;
                    break;
                }
            }
        }
        if (!mode.equals("feed") && !mode.equals("unread") && !mode.equals("starred")) {
            mode = "feed";
        }

        list = new PullToRefreshListView(this);
        list.setLabels(getString(R.string.ptr_pulling), getString(R.string.ptr_release),
                getString(R.string.ptr_refreshing));

        // Header: search field + (when the feed has an error) a tappable banner
        headerBox = new LinearLayout(this);
        headerBox.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 8);
        headerBox.setPadding(pad, pad, pad, 0);

        searchField = new EditText(this);
        searchField.setSingleLine();
        searchField.setHint(R.string.search_articles);
        searchField.setTextSize(15);
        searchField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                searchText = s.toString().trim().toLowerCase(Locale.getDefault());
                applyFilter();
            }
        });
        headerBox.addView(searchField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        errorBanner = new TextView(this);
        errorBanner.setTextSize(13);
        errorBanner.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        errorBanner.setPadding(pad, pad, pad, pad);
        errorBanner.setVisibility(View.GONE);
        errorBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showErrorDetails();
            }
        });
        headerBox.addView(errorBanner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        list.addHeaderView(headerBox, null, false);

        adapter = new ItemAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view,
                                    int position, long id) {
                int row = position - list.getHeaderViewsCount();
                openArticle(row);
            }
        });
        list.setOnRefreshListener(new PullToRefreshListView.OnRefreshListener() {
            @Override
            public void onRefresh() {
                startRefresh();
            }
        });
        list.setDivider(new android.graphics.drawable.ColorDrawable(ThemeManager.separator()));
        list.setDividerHeight(1);

        setContentView(list);
        applyActionBar();
        einkOverlay = EinkScrollOverlay.install(this, list);
        updateTitle();
        reload();
    }

    private void doRefresh() {
        FeedStore.Callback<Boolean> done = new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean result) {
                RealNewsApp.onMain(new Runnable() {
                    @Override
                    public void run() {
                        list.finishRefresh();
                        reload();
                    }
                });
            }
        };
        if (mode.equals("feed") && feed != null) {
            store().refreshFeed(feed, true, done);
        } else {
            store().refreshAll(done);
        }
    }

    /** Pull-to-refresh entry: expand the header only when a refresh starts. */
    private void startRefresh() {
        if (list.isRefreshing()) return;
        if (mode.equals("feed") && feed != null) {
            list.startRefreshUI();
            doRefresh();
        } else if (store().refreshAll(new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean result) {
                RealNewsApp.onMain(new Runnable() {
                    @Override
                    public void run() {
                        list.finishRefresh();
                        reload();
                    }
                });
            }
        })) {
            list.startRefreshUI();
        } else {
            Ui.toast(this, R.string.already_refreshing);
        }
    }

    private void applyActionBar() {
        ThemeManager.styleActionBar(this, getActionBar(), true);
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    private void updateTitle() {
        if (mode.equals("unread")) {
            setTitle(R.string.all_unread);
        } else if (mode.equals("starred")) {
            setTitle(R.string.starred);
        } else {
            setTitle(feed != null && feed.title != null && feed.title.length() > 0
                    ? feed.title : getString(R.string.articles));
        }
    }

    @Override
    protected void onStoreResumed() {
        reload();
    }

    @Override
    protected void onFeedsChangedMain() {
        reload();
    }

    @Override
    protected void onFeedUpdatedMain(Feed f) {
        if (feed != null && f == feed) reload();
        else if (!mode.equals("feed")) reload();
    }

    @Override
    protected void onItemChangedMain(FeedItem item) {
        reload();
    }

    private void reload() {
        allItems = store().itemsForMode(mode, feed);
        applyFilter();
        updateBanner();
        updateTitle();
    }

    private void applyFilter() {
        shownItems = new ArrayList<FeedItem>(allItems.size());
        if (searchText.length() == 0) {
            shownItems.addAll(allItems);
        } else {
            for (FeedItem it : allItems) {
                String t = it.title == null ? "" : it.title.toLowerCase(Locale.getDefault());
                String a = it.author == null ? "" : it.author.toLowerCase(Locale.getDefault());
                String s = it.snippetText().toLowerCase(Locale.getDefault());
                if (t.contains(searchText) || a.contains(searchText) || s.contains(searchText)) {
                    shownItems.add(it);
                }
            }
        }
        adapter.notifyDataSetChanged();
        if (einkOverlay != null) {
            list.post(new Runnable() {
                @Override
                public void run() {
                    einkOverlay.update();
                }
            });
        }
    }

    private void updateBanner() {
        if (mode.equals("feed") && feed != null && feed.lastError != null && feed.lastError.length() > 0) {
            errorBanner.setVisibility(View.VISIBLE);
            if (ThemeManager.isEink()) {
                // White on white is invisible on the monochrome panel: give
                // the banner an ink-style frame and underline the text.
                android.graphics.drawable.GradientDrawable frame =
                        new android.graphics.drawable.GradientDrawable();
                frame.setColor(Color.WHITE);
                int rule = Math.max(2, Ui.dp(this, 1));
                frame.setStroke(rule, Color.BLACK);
                errorBanner.setBackgroundDrawable(frame);
                errorBanner.setTextColor(Color.BLACK);
                Ui.setErrorText(errorBanner, "⚠ " + getString(R.string.feed_error) + ": "
                        + feed.lastError + " — " + getString(R.string.retry) + "?");
            } else {
                errorBanner.setBackgroundColor(ThemeManager.errorBannerBackground());
                errorBanner.setTextColor(ThemeManager.errorBannerText());
                errorBanner.setText("⚠ " + getString(R.string.feed_error) + ": "
                        + feed.lastError + " — " + getString(R.string.retry) + "?");
            }
        } else {
            errorBanner.setVisibility(View.GONE);
        }
    }

    /**
     * Error popup from the banner: Retry / Edit / Copy error, plus Open
     * articles when some articles are still cached.
     */
    private void showErrorDetails() {
        if (feed == null || feed.lastError == null || feed.lastError.length() == 0) return;
        final boolean hasItems = !feed.items.isEmpty();
        java.util.ArrayList<String> items = new java.util.ArrayList<String>();
        if (hasItems) items.add(getString(R.string.open_articles));
        items.add(getString(R.string.edit_feed));
        items.add(getString(R.string.retry));
        items.add(getString(R.string.copy_error));

        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(R.string.feed_sync_error);
        b.setMessage("URL:\n" + feed.url + "\n\n" + getString(R.string.error) + ":\n" + feed.lastError);
        final int openOffset = hasItems ? 0 : -1;
        final int editIndex = hasItems ? 1 : 0;
        final int retryIndex = editIndex + 1;
        final int copyIndex = retryIndex + 1;
        b.setItems(items.toArray(new CharSequence[items.size()]), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == openOffset) {
                    // stays in the list, just closes the dialog
                } else if (which == editIndex) {
                    Intent i = new Intent(ItemListActivity.this, AddFeedActivity.class);
                    i.putExtra("feedUrl", feed.url);
                    startActivity(i);
                } else if (which == retryIndex) {
                    feed.lastError = null;
                    updateBanner();
                    store().refreshFeed(feed, true, new FeedStore.Callback<Boolean>() {
                        @Override
                        public void onResult(Boolean result) {
                            RealNewsApp.onMain(new Runnable() {
                                @Override
                                public void run() {
                                    reload();
                                }
                            });
                        }
                    });
                } else if (which == copyIndex) {
                    Ui.copyToClipboard(ItemListActivity.this,
                            "Feed: " + (feed.title == null ? "" : feed.title)
                                    + "\nURL: " + feed.url
                                    + "\nError: " + feed.lastError);
                    Ui.toast(ItemListActivity.this, R.string.copied_to_clipboard);
                }
            }
        });
        b.setNegativeButton(R.string.close, null);
        b.show();
    }

    private void openArticle(int index) {
        if (index < 0 || index >= shownItems.size()) return;
        ArrayList<String> ids = new ArrayList<String>(shownItems.size());
        for (FeedItem it : shownItems) ids.add(it.identifier);
        Intent i = new Intent(this, ArticleActivity.class);
        i.putStringArrayListExtra("items", ids);
        i.putExtra("index", index);
        store().markItemRead(shownItems.get(index), true);
        startActivity(i);
    }

    // --------------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        int iconColor = ThemeManager.isEink() ? Color.BLACK : Color.WHITE;
        int is = Ui.dp(this, 24);
        menu.add(0, MENU_MARK_READ, 0, R.string.mark_all_as_read).setIcon(
                IconPainter.star(is, iconColor, false));
        menu.add(0, MENU_REFRESH, 0, R.string.refresh)
                .setIcon(IconPainter.refresh(is, iconColor))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_MARK_READ) {
            if (feed != null) {
                store().markAllReadInFeed(feed);
            } else {
                for (FeedItem it : new ArrayList<FeedItem>(allItems)) {
                    store().markItemRead(it, true);
                }
            }
            reload();
            return true;
        } else if (item.getItemId() == MENU_REFRESH) {
            startRefresh();
            return true;
        } else if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // --------------------------------------------------------------------- rows

    /**
     * Size the row's preview by the bitmap's own aspect ratio: fixed height,
     * width = height * aspect, clamped so extreme shapes stay reasonable.
     * Called only once the bitmap exists - until then the view stays GONE
     * and the text flows from the left edge.
     */
    private void applyThumb(ImageView view, Bitmap bmp) {
        if (view == null || bmp == null) return;
        float aspect = bmp.getHeight() == 0 ? 1f : bmp.getWidth() / (float) bmp.getHeight();
        int h = Ui.dp(this, 64);
        int w = Math.round(h * aspect);
        int minW = Ui.dp(this, 40);
        int maxW = Ui.dp(this, 112);
        if (w < minW) w = minW;
        if (w > maxW) w = maxW;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) view.getLayoutParams();
        if (lp == null) {
            lp = new LinearLayout.LayoutParams(w, h);
        } else {
            lp.width = w;
            lp.height = h;
        }
        view.setLayoutParams(lp);
        view.setImageBitmap(bmp);
        ImageLoader.applyEinkFilter(view);
        view.setVisibility(View.VISIBLE);
    }

    private class ItemAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return shownItems.size();
        }

        @Override
        public Object getItem(int position) {
            return shownItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            final FeedItem item = shownItems.get(position);
            LinearLayout row;
            ImageView image;
            TextView title;
            TextView detail;
            if (convertView instanceof LinearLayout && convertView.getTag(R.id.row_detail) != null) {
                row = (LinearLayout) convertView;
                image = (ImageView) row.getTag(R.id.row_image);
                title = (TextView) row.getTag(R.id.row_title);
                detail = (TextView) row.getTag(R.id.row_detail);
            } else {
                Context ctx = ItemListActivity.this;
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int pad = Ui.dp(ctx, 10);
                row.setPadding(pad, pad / 2, pad, pad / 2);
                row.setBackgroundDrawable(ThemeManager.rowSelector());

                image = new ImageView(ctx);
                int imageSize = Ui.dp(ctx, 48);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(imageSize, imageSize);
                ilp.rightMargin = Ui.dp(ctx, 10);
                image.setLayoutParams(ilp);
                image.setVisibility(View.GONE);
                row.addView(image);

                LinearLayout textBox = new LinearLayout(ctx);
                textBox.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                textBox.setLayoutParams(tlp);

                title = new EinkTextView(ctx);
                title.setTextSize(15);
                title.setMaxLines(2);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                title.setLineSpacing(Ui.dp(ctx, 2), 1f);
                textBox.addView(title);

                detail = new EinkTextView(ctx);
                detail.setTextSize(12);
                detail.setMaxLines(2);
                detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
                textBox.addView(detail);
                row.addView(textBox);

                row.setTag(R.id.row_image, image);
                row.setTag(R.id.row_title, title);
                row.setTag(R.id.row_detail, detail);
            }

            if (item.title != null && item.title.length() > 0) {
                title.setText(item.title);
            } else {
                title.setText(R.string.untitled);
            }
            title.setTypeface(item.isRead ? android.graphics.Typeface.DEFAULT
                    : android.graphics.Typeface.DEFAULT_BOLD);
            title.setTextColor(ThemeManager.rowTextColors(item.isRead
                    ? ThemeManager.textSecondary() : ThemeManager.textPrimary()));

            StringBuilder det = new StringBuilder();
            if (item.isFavorite) det.append("★ ");
            String date = item.publishDate > 0
                    ? Ui.relativeDate(ItemListActivity.this, item.publishDate)
                    : (item.publishDateString != null ? item.publishDateString : "");
            if (date.length() > 0) det.append(date).append("  ");
            if (item.author != null && item.author.length() > 0) {
                det.append(getString(R.string.by_author, item.author));
            }
            if (det.length() == 0) {
                String sn = item.snippetText();
                if (sn.length() > 120) sn = sn.substring(0, 120) + "…";
                det.append(sn);
            }
            detail.setText(det);
            detail.setTextColor(ThemeManager.rowTextColors(ThemeManager.textSecondary()));

            // Preview image, iOS-style reflow: no space is reserved until
            // the bitmap is actually there (the text starts at the left
            // edge meanwhile), and once loaded the view is sized by the
            // image's own aspect ratio - wide pictures take more room,
            // narrow ones less, proportions always preserved.
            final String thumb = item.thumbnailURL;
            final ImageView thumbView = image;
            if (thumb != null && thumb.length() > 0) {
                thumbView.setTag(thumb);
                android.graphics.Bitmap cached =
                        RealNewsApp.get(ItemListActivity.this).images().cached(thumb);
                if (cached != null) {
                    applyThumb(thumbView, cached);
                } else {
                    thumbView.setVisibility(View.GONE);
                    RealNewsApp.get(ItemListActivity.this).images().request(thumb, new ImageLoader.Listener() {
                        @Override
                        public void onImageLoaded(String u) {
                            // The row may have been recycled for another item.
                            if (!thumb.equals(thumbView.getTag())) return;
                            android.graphics.Bitmap b =
                                    RealNewsApp.get(ItemListActivity.this).images().cached(u);
                            applyThumb(thumbView, b); // stays hidden when null
                        }
                    });
                }
            } else {
                thumbView.setTag(null);
                thumbView.setVisibility(View.GONE);
                thumbView.setImageDrawable(null);
            }
            return row;
        }
    }
}
