package com.realnews.droid.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.Feed;
import com.realnews.droid.core.FeedItem;
import com.realnews.droid.core.FeedStore;

import java.util.List;

/**
 * Main screen: All Unread / Starred smart rows and the subscribed feeds with
 * favicons, unread badges and sync errors. Ported from RNFeedListViewController.
 */
public class FeedListActivity extends BaseActivity {

    private static final int MENU_ADD = 1;
    private static final int MENU_REFRESH = 2;
    private static final int MENU_SETTINGS = 3;
    private static final int MENU_REORDER = 4;

    private PullToRefreshListView list;
    private FeedAdapter adapter;
    private EinkScrollOverlay einkOverlay;
    private boolean editingFeeds;

    /** Re-renders rows every 30s so "Updated N min ago" stays live. */
    private final Runnable timeTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            adapter.notifyDataSetChanged();
            RealNewsApp.get(FeedListActivity.this).mainHandler().postDelayed(this, 30000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        list = new PullToRefreshListView(this);
        list.setLabels(getString(R.string.ptr_pulling), getString(R.string.ptr_release),
                getString(R.string.ptr_refreshing));
        adapter = new FeedAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view,
                                    int position, long id) {
                if (editingFeeds) return; // only the arrows act in edit mode
                // position 0 is the pull header
                int row = position - 1;
                if (row == 0) {
                    openItems("unread", null);
                } else if (row == 1) {
                    openItems("starred", null);
                } else {
                    openFeed(row - 2);
                }
            }
        });
        list.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view,
                                           int position, long id) {
                // A pull-to-refresh drag that lingers is NOT a long press:
                // the finger moved down to refresh, so no context menu.
                if (list.isPullGestureActive()) return false;
                int row = position - 1;
                if (row >= 2) {
                    showFeedMenu(row - 2);
                    return true;
                }
                return false;
            }
        });
        list.setOnRefreshListener(new PullToRefreshListView.OnRefreshListener() {
            @Override
            public void onRefresh() {
                startGlobalRefresh();
            }
        });

        setContentView(list);
        list.setDivider(new android.graphics.drawable.ColorDrawable(ThemeManager.separator()));
        list.setDividerHeight(1);
        applyActionBar();
        einkOverlay = EinkScrollOverlay.install(this, list);

        // Refresh everything on first launch when the starter feeds are empty.
        List<Feed> feeds = store().feeds();
        if (!feeds.isEmpty() && feeds.get(0).items.isEmpty()) {
            store().refreshAll(null);
        }

        // One-time icon quality pass: builds before the quality resolver
        // saved the first working icon (sometimes a 16px mirror thumbnail).
        // Every feed icon is re-measured once, with the saved icon competing,
        // so icons can only improve. The flag is persisted, so this runs a
        // single time per install.
        if (store().needsIconQualityPass()) {
            store().markIconQualityPassDone();
            for (Feed f : feeds) {
                store().maybeResolveFeedIcon(f, true);
            }
        }
    }

    private void applyActionBar() {
        android.app.ActionBar ab = getActionBar();
        if (ab != null) {
            ThemeManager.styleActionBar(this, ab, false);
            // A custom compact title: the stock title container keeps a
            // wide reserved gap where the home icon used to live. With the
            // custom view the title occupies only its text width, and the
            // menu buttons (forced to always show, see below) pack right
            // after it.
            ab.setDisplayShowTitleEnabled(false);
            TextView title = new TextView(this);
            title.setText(R.string.app_name);
            title.setTextSize(19);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setTextColor(ThemeManager.isEink() ? Color.BLACK : Color.WHITE);
            int pad = Ui.dp(this, 6);
            title.setPadding(pad, 0, pad, 0);
            android.app.ActionBar.LayoutParams lp = new android.app.ActionBar.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.LEFT | Gravity.CENTER_VERTICAL);
            ab.setDisplayShowCustomEnabled(true);
            ab.setCustomView(title, lp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        RealNewsApp.get(this).mainHandler().postDelayed(timeTick, 15000);
    }

    @Override
    protected void onPause() {
        RealNewsApp.get(this).mainHandler().removeCallbacks(timeTick);
        super.onPause();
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
    protected void onFeedUpdatedMain(Feed feed) {
        reload();
    }

    @Override
    protected void onItemChangedMain(FeedItem item) {
        reload();
    }

    private void reload() {
        adapter.reload();
        if (einkOverlay != null) {
            list.post(new Runnable() {
                @Override
                public void run() {
                    einkOverlay.update();
                }
            });
        }
    }

    // ---------------------------------------------------------------- navigation

    /**
     * Start a refresh when none is running. The store tells us whether it
     * actually started, so the header spinner only appears when a refresh
     * is truly in progress and is guaranteed to finish.
     */
    private void startGlobalRefresh() {
        if (list.isRefreshing()) return;
        if (store().refreshAll(new FeedStore.Callback<Boolean>() {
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

    private void openItems(String mode, Feed feed) {
        Intent i = new Intent(this, ItemListActivity.class);
        i.putExtra("mode", mode);
        if (feed != null) i.putExtra("feedUrl", feed.url);
        startActivity(i);
    }

    private void openFeed(int index) {
        List<Feed> feeds = store().feeds();
        if (index < 0 || index >= feeds.size()) return;
        Feed feed = feeds.get(index);
        if (feed.lastError != null && feed.lastError.length() > 0) {
            showErrorDialog(feed);
            return;
        }
        openItems("feed", feed);
    }

    // ------------------------------------------------------------------ dialogs

    /**
     * The original app showed [Open Articles]/Edit/Retry. The Android port
     * also offers "Copy error", which puts the full diagnostic on the
     * clipboard so failures can be shared.
     */
    private void showErrorDialog(final Feed feed) {
        final boolean hasItems = !feed.items.isEmpty();
        java.util.ArrayList<String> items = new java.util.ArrayList<String>();
        if (hasItems) items.add(getString(R.string.open_articles));
        items.add(getString(R.string.edit_feed));
        items.add(getString(R.string.retry));
        items.add(getString(R.string.copy_error));

        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(feed.title != null && feed.title.length() > 0
                ? feed.title : getString(R.string.feed_sync_error));
        b.setMessage(feed.url + "\n\n" + feed.lastError);
        final int openOffset = hasItems ? 0 : -1;
        final int editIndex = hasItems ? 1 : 0;
        final int retryIndex = editIndex + 1;
        final int copyIndex = retryIndex + 1;
        b.setItems(items.toArray(new CharSequence[items.size()]), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == openOffset) {
                    openItems("feed", feed);
                } else if (which == editIndex) {
                    Intent i = new Intent(FeedListActivity.this, AddFeedActivity.class);
                    i.putExtra("feedUrl", feed.url);
                    startActivity(i);
                } else if (which == retryIndex) {
                    feed.lastError = null;
                    reload();
                    store().refreshFeed(feed, true, null);
                } else if (which == copyIndex) {
                    Ui.copyToClipboard(FeedListActivity.this,
                            "Feed: " + (feed.title == null ? "" : feed.title)
                                    + "\nURL: " + feed.url
                                    + "\nError: " + feed.lastError);
                    Ui.toast(FeedListActivity.this, R.string.copied_to_clipboard);
                }
            }
        });
        b.setNegativeButton(R.string.close, null);
        b.show();
    }

    private void showFeedMenu(final int index) {
        final List<Feed> feeds = store().feeds();
        if (index < 0 || index >= feeds.size()) return;
        final Feed feed = feeds.get(index);
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(feed.title);

        // 0 open, 1 edit, 2 copy link, 3 refresh favicon; "Delete" comes
        // last and never for the pinned release-notes feed.
        java.util.ArrayList<String> labels = new java.util.ArrayList<String>();
        final int ACT_OPEN = 0, ACT_EDIT = 1, ACT_COPY = 2, ACT_FAVICON = 3;
        int deleteAt = -1;
        labels.add(getString(R.string.open_articles));
        labels.add(getString(R.string.edit_feed));
        labels.add(getString(R.string.copy_link));
        labels.add(getString(R.string.refresh_favicon));
        if (!feed.pinned) {
            deleteAt = labels.size();
            labels.add(getString(R.string.delete));
        }
        final int deleteIndex = deleteAt;

        b.setItems(labels.toArray(new CharSequence[labels.size()]), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (which == ACT_OPEN) {
                    openItems("feed", feed);
                } else if (which == ACT_EDIT) {
                    Intent i = new Intent(FeedListActivity.this, AddFeedActivity.class);
                    i.putExtra("feedUrl", feed.url);
                    startActivity(i);
                } else if (which == ACT_COPY) {
                    Ui.copyToClipboard(FeedListActivity.this, feed.url);
                    Ui.toast(FeedListActivity.this, R.string.copied_to_clipboard);
                } else if (which == ACT_FAVICON) {
                    Ui.toast(FeedListActivity.this, R.string.favicon_refreshing);
                    store().refreshFeedIcon(feed);
                } else if (which == deleteIndex && deleteIndex >= 0) {
                    confirmDelete(feed);
                }
            }
        });
        b.setNegativeButton(R.string.cancel, null);
        b.show();
    }

    private void confirmDelete(final Feed feed) {
        if (feed.pinned) return; // the release-notes feed is permanent
        new AlertDialog.Builder(this)
                .setTitle(feed.title)
                .setMessage(getString(R.string.delete) + " “"
                        + (feed.title == null ? "" : feed.title) + "”?")
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        store().removeFeed(feed);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // --------------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        int iconColor = ThemeManager.isEink() ? Color.BLACK : Color.WHITE;
        int is = Ui.dp(this, 24);
        // ALWAYS (not IF_ROOM): with the compact custom title there is room
        // for all four on any phone, so nothing hides behind the overflow.
        menu.add(0, MENU_ADD, 0, R.string.add_feed)
                .setIcon(IconPainter.plus(is, iconColor))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, MENU_REORDER, 0,
                editingFeeds ? R.string.done : R.string.reorder_feeds)
                .setIcon(IconPainter.chevronUp(is, iconColor))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, MENU_REFRESH, 0, R.string.refresh)
                .setIcon(IconPainter.refresh(is, iconColor))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, MENU_SETTINGS, 0, R.string.settings)
                .setIcon(IconPainter.gear(is, iconColor))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case MENU_ADD:
                startActivity(new Intent(this, AddFeedActivity.class));
                return true;
            case MENU_REORDER:
                setEditingFeeds(!editingFeeds);
                return true;
            case MENU_REFRESH:
                startGlobalRefresh();
                return true;
            case MENU_SETTINGS:
                startActivity(new Intent(this, SettingsActivity.class));
                return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * Reorder mode, the Android analogue of the original app's Edit button:
     * every feed row grows up/down arrows; a tap moves the feed one slot
     * (persisted immediately), and "Done" leaves the mode.
     */
    private void setEditingFeeds(boolean editing) {
        if (editingFeeds == editing) return;
        editingFeeds = editing;
        // Pull-to-refresh and row opening stay out of the way while moving.
        list.setPullEnabled(!editing);
        list.finishRefresh();
        invalidateOptionsMenu();
        reload();
    }

    /** Move a feed one slot up (delta -1) or down (+1); clamps at the ends. */
    private void moveFeedBy(int feedIndex, int delta) {
        List<Feed> feeds = store().feeds();
        int target = feedIndex + delta;
        if (feedIndex < 0 || feedIndex >= feeds.size()) return;
        if (target < 0 || target >= feeds.size()) return;
        store().moveFeed(feedIndex, target);
    }

    // -------------------------------------------------------------------- rows

    private class FeedAdapter extends BaseAdapter {

        private static final int TYPE_QUICK = 0;
        private static final int TYPE_FEED = 1;

        private List<Feed> feeds = java.util.Collections.emptyList();

        void reload() {
            feeds = store().feeds();
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return 2 + feeds.size();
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return position < 2 ? TYPE_QUICK : TYPE_FEED;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (getItemViewType(position) == TYPE_QUICK) {
                return quickRow(convertView, position);
            }
            return feedRow(convertView, position - 2);
        }

        private View quickRow(View convertView, int position) {
            LinearLayout row;
            TextView title;
            TextView badge;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                title = (TextView) row.getTag(com.realnews.droid.R.id.row_title);
                badge = (TextView) row.getTag(com.realnews.droid.R.id.row_badge);
            } else {
                row = new LinearLayout(FeedListActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int pad = Ui.dp(FeedListActivity.this, 12);
                row.setPadding(pad, pad / 2, pad, pad / 2);
                row.setBackgroundDrawable(ThemeManager.rowSelector());

                title = new EinkTextView(FeedListActivity.this);
                title.setTextSize(16);
                title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                title.setLayoutParams(tlp);
                row.addView(title);

                badge = new TextView(FeedListActivity.this);
                badge.setGravity(Gravity.CENTER);
                badge.setTextColor(ThemeManager.badgeText());
                badge.setTextSize(13);
                badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(FeedListActivity.this, 22));
                blp.leftMargin = Ui.dp(FeedListActivity.this, 8);
                badge.setMinWidth(Ui.dp(FeedListActivity.this, 22));
                badge.setBackgroundDrawable(ThemeManager.badgeBackgroundDrawable());
                badge.setPadding(Ui.dp(FeedListActivity.this, 8), 0, Ui.dp(FeedListActivity.this, 8), 0);
                badge.setLayoutParams(blp);
                row.addView(badge);

                row.setTag(R.id.row_title, title);
                row.setTag(R.id.row_badge, badge);
            }

            int count = position == 0 ? store().totalUnreadCount()
                    : (int) countStarred();
            if (position == 0) {
                title.setText(R.string.all_unread);
                badge.setText(count > 999 ? "999+" : String.valueOf(count));
                badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
            } else {
                title.setText(R.string.starred);
                badge.setText(count > 999 ? "999+" : String.valueOf(count));
                badge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
            }
            title.setTextColor(ThemeManager.rowTextColors(ThemeManager.textPrimary()));
            return row;
        }

        private long countStarred() {
            return store().starredItems().size();
        }

        private View feedRow(View convertView, int index) {
            final Feed feed = feeds.get(index);
            LinearLayout row;
            ImageView icon;
            TextView title;
            TextView detail;
            TextView badge;
            LinearLayout moveBox;
            ImageView moveUp;
            ImageView moveDown;
            if (convertView instanceof LinearLayout && convertView.getTag(R.id.row_badge) != null) {
                row = (LinearLayout) convertView;
                icon = (ImageView) row.getTag(R.id.row_icon);
                title = (TextView) row.getTag(R.id.row_title);
                detail = (TextView) row.getTag(R.id.row_detail);
                badge = (TextView) row.getTag(R.id.row_badge);
                moveBox = (LinearLayout) row.getTag(R.id.row_move);
                moveUp = (ImageView) row.getTag(R.id.row_move_up);
                moveDown = (ImageView) row.getTag(R.id.row_move_down);
            } else {
                Context ctx = FeedListActivity.this;
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int pad = Ui.dp(ctx, 12);
                row.setPadding(pad, pad / 2, pad, pad / 2);
                row.setBackgroundDrawable(ThemeManager.rowSelector());

                icon = new ImageView(ctx);
                int iconSize = Ui.dp(ctx, 32);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);
                ilp.rightMargin = Ui.dp(ctx, 12);
                icon.setLayoutParams(ilp);
                row.addView(icon);

                LinearLayout textBox = new LinearLayout(ctx);
                textBox.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                textBox.setLayoutParams(tlp);

                title = new EinkTextView(ctx);
                title.setTextSize(15);
                title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                title.setMaxLines(2);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                textBox.addView(title);

                detail = new EinkTextView(ctx);
                detail.setTextSize(12);
                detail.setMaxLines(2);
                detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
                textBox.addView(detail);
                row.addView(textBox);

                badge = new TextView(ctx);
                badge.setGravity(Gravity.CENTER);
                badge.setTextColor(ThemeManager.badgeText());
                badge.setTextSize(13);
                badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 22));
                blp.leftMargin = Ui.dp(ctx, 8);
                badge.setMinWidth(Ui.dp(ctx, 22));
                badge.setBackgroundDrawable(ThemeManager.badgeBackgroundDrawable());
                badge.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8), 0);
                badge.setLayoutParams(blp);
                row.addView(badge);

                // Reorder arrows (visible only in the reorder mode).
                moveBox = new LinearLayout(ctx);
                moveBox.setOrientation(LinearLayout.HORIZONTAL);
                moveBox.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp.leftMargin = Ui.dp(ctx, 4);
                moveBox.setLayoutParams(mlp);

                moveUp = new ImageView(ctx);
                moveDown = new ImageView(ctx);
                LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                        Ui.dp(ctx, 40), Ui.dp(ctx, 40));
                moveUp.setLayoutParams(ulp);
                moveUp.setBackgroundDrawable(ThemeManager.rowSelector());
                moveUp.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Integer idx = (Integer) ((View) v.getParent().getParent()).getTag(R.id.row_index);
                        if (idx != null) moveFeedBy(idx, -1);
                    }
                });
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        Ui.dp(ctx, 40), Ui.dp(ctx, 40));
                moveDown.setLayoutParams(dlp);
                moveDown.setBackgroundDrawable(ThemeManager.rowSelector());
                moveDown.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Integer idx = (Integer) ((View) v.getParent().getParent()).getTag(R.id.row_index);
                        if (idx != null) moveFeedBy(idx, 1);
                    }
                });
                moveBox.addView(moveUp);
                moveBox.addView(moveDown);
                row.addView(moveBox);

                row.setTag(R.id.row_icon, icon);
                row.setTag(R.id.row_title, title);
                row.setTag(R.id.row_detail, detail);
                row.setTag(R.id.row_badge, badge);
                row.setTag(R.id.row_move, moveBox);
                row.setTag(R.id.row_move_up, moveUp);
                row.setTag(R.id.row_move_down, moveDown);
            }

            // The current feed index travels with the row so the recycled
            // move buttons always act on the right feed.
            row.setTag(R.id.row_index, Integer.valueOf(index));

            title.setText(feed.title != null && feed.title.length() > 0 ? feed.title : feed.url);
            if (feed.lastError != null && feed.lastError.length() > 0) {
                // Red is invisible on a monochrome panel: underline in e-ink.
                Ui.setErrorText(detail, getString(R.string.error) + ": " + feed.lastError);
                detail.setTextColor(ThemeManager.rowTextColors(ThemeManager.errorText()));
            } else if (feed.lastUpdated > 0) {
                String rel = Ui.relativeDate(FeedListActivity.this, feed.lastUpdated);
                if (feed.newCount > 0) {
                    detail.setText(getString(R.string.updated_new, rel, feed.newCount));
                } else {
                    detail.setText(getString(R.string.updated, rel));
                }
                detail.setTextColor(ThemeManager.rowTextColors(ThemeManager.textSecondary()));
            } else {
                detail.setText(feed.url);
                detail.setTextColor(ThemeManager.rowTextColors(ThemeManager.textSecondary()));
            }
            title.setTextColor(ThemeManager.rowTextColors(ThemeManager.textPrimary()));

            int unread = feed.unreadCount();
            if (unread > 0) {
                badge.setVisibility(View.VISIBLE);
                badge.setText(unread > 999 ? "999+" : String.valueOf(unread));
            } else {
                badge.setVisibility(View.GONE);
            }

            // Reorder arrows: only in the reorder mode, disabled at the ends.
            if (editingFeeds) {
                moveBox.setVisibility(View.VISIBLE);
                int arrowColor = ThemeManager.isEink() ? Color.BLACK : ThemeManager.textPrimary();
                int arrowSize = Ui.dp(FeedListActivity.this, 20);
                moveUp.setImageDrawable(IconPainter.chevronUp(arrowSize, arrowColor));
                moveDown.setImageDrawable(IconPainter.chevronDown(arrowSize, arrowColor));
                boolean canUp = index > 0;
                boolean canDown = index < feeds.size() - 1;
                moveUp.setVisibility(canUp ? View.VISIBLE : View.INVISIBLE);
                moveDown.setVisibility(canDown ? View.VISIBLE : View.INVISIBLE);
                moveUp.setEnabled(canUp);
                moveDown.setEnabled(canDown);
            } else {
                moveBox.setVisibility(View.GONE);
            }

            String iconUrl = feed.effectiveIconURL();
            if (iconUrl != null && iconUrl.length() > 0) {
                // The placeholder drawable stays on screen while loading and
                // after failures, so rows never show an empty gap.
                RealNewsApp.get(FeedListActivity.this).images()
                        .display(icon, iconUrl, 0, placeholderFeedIcon(), feed.iconBackgroundEnabled);
                // The feed declared no icon of its own: the URL above is the
                // /favicon.ico guess. Ask the store for a real icon right
                // away: the site's pages first (<link rel="icon"> or any
                // favicon-like URL in the code), then the Yandex/Google
                // favicon mirrors - which know icons for sites like klgd.ru
                // that hide theirs from non-browser clients.
                // Cheap: at most once per feed per app run.
                if (feed.iconURL == null || feed.iconURL.length() == 0) {
                    store().maybeResolveFeedIcon(feed);
                }
            } else {
                icon.setImageDrawable(placeholderFeedIcon());
            }
            return row;
        }
    }

    private android.graphics.drawable.Drawable placeholderFeedIcon() {
        int bg = ThemeManager.isEink() ? Color.WHITE : 0xFFEE7817;
        int fg = ThemeManager.isEink() ? Color.BLACK : Color.WHITE;
        return IconPainter.feedIconPlaceholder(Ui.dp(this, 32), bg, fg);
    }
}
