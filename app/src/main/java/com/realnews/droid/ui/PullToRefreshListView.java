package com.realnews.droid.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.realnews.droid.app.ThemeManager;

/**
 * Classic pull-to-refresh for ListView, self-contained (no support library)
 * so it works from Android 4.4.
 *
 * The header row's HEIGHT is driven explicitly (0 px at rest), and both the
 * spinner and the label are GONE unless a refresh actually runs. The first
 * release kept a fixed 56dp header with negative padding and a default
 * visible ProgressBar, which showed a permanently spinning circle at the
 * top of every list and left an empty strip after refreshing - both are
 * gone now.
 *
 * In e-ink mode the animated spinner is replaced by plain text, which
 * redraws cleanly on electronic paper.
 */
public class PullToRefreshListView extends ListView {

    public interface OnRefreshListener {
        void onRefresh();
    }

    private static final int CLOSE_TIME_MS = 180;

    private final LinearLayout header;
    private final TextView headerText;
    private final ProgressBar spinner;
    private final int headerHeight;

    private float startY = -1;
    private float pullDistance = 0;
    private boolean pulling = false;
    private boolean refreshing = false;
    private boolean enabled = true;

    private OnRefreshListener refreshListener;
    private CharSequence pullLabel = "Pull to refresh…";
    private CharSequence releaseLabel = "Release to refresh";
    private CharSequence refreshingLabel = "Refreshing…";

    public PullToRefreshListView(Context context) {
        super(context);
        setDivider(null);
        headerHeight = Ui.dp(context, 56);

        header = new LinearLayout(getContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER);
        // Height 0 at rest: the header takes no space until it is pulled.
        header.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, 0));

        spinner = new ProgressBar(getContext());
        spinner.setIndeterminate(true);
        spinner.setVisibility(GONE);
        header.addView(spinner, new LinearLayout.LayoutParams(
                Ui.dp(context, 30), Ui.dp(context, 30)));

        headerText = new TextView(getContext());
        headerText.setTextSize(14);
        headerText.setVisibility(GONE);
        header.addView(headerText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addHeaderView(header, null, false);

        setSelector(ThemeManager.rowSelector());
        ThemeManager.adaptListView(this);
    }

    private void setHeaderHeight(int px) {
        if (px < 0) px = 0;
        if (px > headerHeight * 2) px = headerHeight * 2;
        LayoutParams lp = (LayoutParams) header.getLayoutParams();
        if (lp.height != px) {
            lp.height = px;
            header.setLayoutParams(lp);
        }
    }

    private int headerHeightNow() {
        return ((LayoutParams) header.getLayoutParams()).height;
    }

    public void setLabels(CharSequence pull, CharSequence release, CharSequence refreshing) {
        pullLabel = pull;
        releaseLabel = release;
        refreshingLabel = refreshing;
    }

    public void setOnRefreshListener(OnRefreshListener l) {
        refreshListener = l;
    }

    public void setPullEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    // Expose ListView scroll metrics for the e-ink page bar.
    public int scrollOffset() {
        return computeVerticalScrollOffset();
    }

    public int scrollExtent() {
        return computeVerticalScrollExtent();
    }

    public int scrollRange() {
        return computeVerticalScrollRange();
    }

    public boolean isRefreshing() {
        return refreshing;
    }

    /**
     * True while the user is pulling (or a refresh is running): a finger
     * that lingers on the way down is a pull gesture, not a long press, so
     * the feed context menu must not pop up for it.
     */
    public boolean isPullGestureActive() {
        return pulling || refreshing || pullDistance > 8f;
    }

    /** Expand the header and show the spinner (or the label on e-ink). */
    public void startRefreshUI() {
        refreshing = true;
        pulling = false;
        startY = -1;
        setHeaderHeight(headerHeight);
        if (ThemeManager.isEink()) {
            spinner.setVisibility(GONE);
            headerText.setVisibility(VISIBLE);
            headerText.setText(refreshingLabel);
        } else {
            spinner.setVisibility(VISIBLE);
        }
    }

    /** Collapse the header and hide every indicator; safe to call twice. */
    public void finishRefresh() {
        refreshing = false;
        spinner.setVisibility(GONE);
        headerText.setVisibility(GONE);
        animateClosed();
    }

    private void showPullHint(float distance) {
        if (ThemeManager.isEink()) {
            spinner.setVisibility(GONE);
            headerText.setVisibility(VISIBLE);
            headerText.setText(distance >= headerHeight ? releaseLabel : pullLabel);
        }
    }

    private void animateClosed() {
        final int from = headerHeightNow();
        if (from <= 0) {
            setHeaderHeight(0);
            return;
        }
        try {
            ValueAnimator a = ValueAnimator.ofInt(from, 0);
            a.setDuration(CLOSE_TIME_MS);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    setHeaderHeight((Integer) animation.getAnimatedValue());
                }
            });
            a.start();
        } catch (Throwable oldDevice) {
            setHeaderHeight(0);
        }
    }

    private boolean atTop() {
        if (getFirstVisiblePosition() != 0) return false;
        View first = getChildAt(0);
        return first == null || first.getTop() >= 0;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!enabled) return super.onTouchEvent(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startY = ev.getY();
                pulling = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (refreshing) break;
                if (startY >= 0) {
                    float d = ev.getY() - startY;
                    if (d > 0 && atTop()) {
                        pullDistance = d * 0.55f;
                        if (pullDistance > headerHeight * 2) pullDistance = headerHeight * 2;
                        setHeaderHeight((int) pullDistance);
                        showPullHint(pullDistance);
                        pulling = true;
                        return true;
                    } else if (d < 0 && pulling) {
                        // user pushed back up
                        startY = ev.getY();
                        pullDistance = Math.max(0, pullDistance + d * 0.55f);
                        setHeaderHeight((int) pullDistance);
                        if (pullDistance <= 0) pulling = false;
                        return true;
                    } else if (!pulling) {
                        startY = -1;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (pulling) {
                    pulling = false;
                    startY = -1;
                    boolean trigger = pullDistance >= headerHeight * 0.85f;
                    pullDistance = 0;
                    if (trigger && refreshListener != null) {
                        // Let the listener start the refresh: IT calls
                        // startRefreshUI() when one actually begins, so the
                        // spinner can never spin with nothing behind it.
                        // (startRefreshUI() used to run first here, the
                        // activity's "already refreshing" guard then saw the
                        // flag and bailed out - the circle spun forever
                        // without refreshing anything.)
                        refreshListener.onRefresh();
                    }
                    if (!refreshing) {
                        // No refresh started (declined, or below the
                        // threshold): close the header again.
                        headerText.setVisibility(GONE);
                        animateClosed();
                    }
                    return true;
                }
                startY = -1;
                break;
            }
        }
        return super.onTouchEvent(ev);
    }
}
