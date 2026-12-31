package com.realnews.droid.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/**
 * The ink-display page bar for Android lists: a fixed strip at the bottom of
 * the screen with an up chevron, the "page / pages" counter and a down
 * chevron. A tap turns one page keeping a two-row overlap; holding the
 * button as long as Android's long-press jumps to that end. The button at
 * either end hides once that end is reached, and a pressed button inverts
 * (black square, white arrow).
 *
 * Only installed while the e-ink theme is active.
 */
public final class EinkScrollOverlay {

    private static final int BAR_HEIGHT_DP = 56;
    private static final int RULE_PX = 2;

    private final PullToRefreshListView list;
    private final LinearLayout bar;
    private final ChevronButton up;
    private final ChevronButton down;
    private final TextView counter;

    private final Runnable updateRunnable = new Runnable() {
        @Override
        public void run() {
            update();
        }
    };

    private EinkScrollOverlay(PullToRefreshListView list, int barHeightPx) {
        this.list = list;
        Context ctx = list.getContext();

        bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(Color.WHITE);

        up = new ChevronButton(ctx, true);
        down = new ChevronButton(ctx, false);

        counter = new TextView(ctx);
        counter.setGravity(Gravity.CENTER);
        counter.setTextColor(Color.BLACK);
        counter.setTextSize(15);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        counter.setLayoutParams(clp);

        bar.addView(up);
        bar.addView(counter);
        bar.addView(down);

        up.setTapListener(new ChevronButton.TapListener() {
            @Override
            public void onTap() {
                turn(-1);
            }

            @Override
            public void onHold() {
                list.setSelection(0);
                scheduleUpdate();
            }
        });
        down.setTapListener(new ChevronButton.TapListener() {
            @Override
            public void onTap() {
                turn(1);
            }

            @Override
            public void onHold() {
                list.setSelection(list.getCount() - 1);
                scheduleUpdate();
            }
        });

        // Bottom spacer footer so the last rows clear the bar.
        View spacer = new View(ctx);
        spacer.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barHeightPx + Ui.dp(ctx, 8)));
        list.addFooterView(spacer, null, false);

        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem,
                                 int visibleItemCount, int totalItemCount) {
                update();
            }
        });
    }

    private void scheduleUpdate() {
        list.postDelayed(updateRunnable, 260);
    }

    /** One page turn: keep a two-row overlap like ink-display. */
    private void turn(int sign) {
        int extent = Math.max(list.scrollExtent(), 1);
        int overlap = 2 * averageRowHeight();
        int d = Math.max(extent - overlap, extent / 2);
        int offset = list.scrollOffset();
        int target = offset + sign * d;
        if (target < 0) target = 0;
        int room = Math.max(list.scrollRange() - extent, 0);
        if (target > room) target = room;
        int delta = target - offset;
        if (delta != 0) list.smoothScrollBy(delta, 280);
        scheduleUpdate();
    }

    private int averageRowHeight() {
        View v = list.getChildAt(Math.min(1, list.getChildCount() - 1));
        if (v == null || v.getHeight() <= 0) return 64;
        return v.getHeight();
    }

    /** ink-display page math: pages are counted in turns from the top. */
    void update() {
        int extent = Math.max(list.scrollExtent(), 1);
        int range = Math.max(list.scrollRange(), extent);
        int offset = list.scrollOffset();
        int room = Math.max(range - extent, 0);

        int overlap = 2 * averageRowHeight();
        int d = Math.max(extent - overlap, extent / 2);

        boolean atStart = offset < 1;
        boolean atEnd = offset >= room - 1;
        int pages = room < 1 ? 1 : (int) Math.ceil((room - 1) / (double) d) + 1;
        int page = atEnd ? pages
                : (int) Math.min(Math.round(offset / (double) d) + 1, Math.max(pages - 1, 1));

        up.setVisibility(atStart ? View.INVISIBLE : View.VISIBLE);
        down.setVisibility(atEnd ? View.INVISIBLE : View.VISIBLE);
        counter.setText(page + " / " + pages);
    }

    /**
     * Install the bar at the bottom of the activity's content frame.
     * Does nothing outside the e-ink theme.
     */
    public static EinkScrollOverlay install(Activity activity, PullToRefreshListView list) {
        if (!com.realnews.droid.app.ThemeManager.isEink()) return null;

        ViewGroup root = (ViewGroup) activity.findViewById(android.R.id.content);
        int barHeight = Ui.dp(activity, BAR_HEIGHT_DP) + RULE_PX;

        EinkScrollOverlay overlay = new EinkScrollOverlay(list, barHeight);

        FrameLayout barWithRule = new FrameLayout(activity);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barHeight, Gravity.BOTTOM);
        barWithRule.setLayoutParams(lp);

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barHeight);
        overlay.bar.setLayoutParams(barLp);
        barWithRule.addView(overlay.bar);

        View rule = new View(activity);
        rule.setBackgroundColor(Color.BLACK);
        FrameLayout.LayoutParams ruleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, RULE_PX, Gravity.TOP);
        rule.setLayoutParams(ruleLp);
        barWithRule.addView(rule);

        root.addView(barWithRule);
        list.postDelayed(overlay.updateRunnable, 300);
        return overlay;
    }

    /** 56dp square button with a chevron; pressed state inverts to black. */
    static final class ChevronButton extends View {

        interface TapListener {
            void onTap();

            void onHold();
        }

        private static final long LONG_PRESS_MS = 500;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path chevron = new Path();
        private final boolean pointsUp;
        private TapListener listener;
        private long downAt;
        private boolean held;

        ChevronButton(Context context, boolean pointsUp) {
            super(context);
            this.pointsUp = pointsUp;
            setClickable(true);
            setLongClickable(true);
            setBackgroundDrawable(null);
            int size = Ui.dp(context, BAR_HEIGHT_DP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            setLayoutParams(lp);
        }

        void setTapListener(TapListener l) {
            listener = l;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            chevron.reset();
            float iw = Math.min(w, h);
            float cx = w / 2f, cy = h / 2f;
            // Material chevron scaled to 60% of the button.
            float s = iw * 0.6f;
            chevron.moveTo(cx - 0.25f * s, cy + 0.06f * s);
            chevron.lineTo(cx, cy - 0.19f * s);
            chevron.lineTo(cx + 0.25f * s, cy + 0.06f * s);
            chevron.lineTo(cx + 0.31f * s, cy);
            chevron.lineTo(cx, cy - 0.34f * s);
            chevron.lineTo(cx - 0.31f * s, cy);
            chevron.close();
            if (!pointsUp) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.postRotate(180, cx, cy);
                chevron.transform(m);
            }
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downAt = System.currentTimeMillis();
                    held = false;
                    setPressed(true);
                    postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (isPressed() && !held) {
                                held = true;
                                setPressed(false);
                                if (listener != null) listener.onHold();
                            }
                        }
                    }, LONG_PRESS_MS);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean cancelled = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                    boolean wasPressed = isPressed();
                    setPressed(false);
                    if (!cancelled && wasPressed && !held) {
                        performClick();
                        if (listener != null) listener.onTap();
                    }
                    held = false;
                    return true;
                }
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            boolean pressed = isPressed();
            canvas.drawColor(pressed ? Color.BLACK : Color.WHITE);
            paint.setColor(pressed ? Color.WHITE : Color.BLACK);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(chevron, paint);
        }
    }
}
