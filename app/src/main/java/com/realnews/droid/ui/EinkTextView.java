package com.realnews.droid.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.widget.TextView;

import com.realnews.droid.app.ThemeManager;

/**
 * TextView that renders through a grayscale layer in the e-ink theme, so
 * colored glyphs (emoji, colored symbol fonts) come out black-and-white like
 * the rest of the screen, the same way ink-display's grayscale(1) filter
 * treats emoji in web pages. Outside e-ink it is a plain TextView.
 */
public class EinkTextView extends TextView {

    private static final ColorMatrixColorFilter GRAYSCALE = new ColorMatrixColorFilter(new float[]{
            0.299f, 0.587f, 0.114f, 0, 0,
            0.299f, 0.587f, 0.114f, 0, 0,
            0.299f, 0.587f, 0.114f, 0, 0,
            0, 0, 0, 1, 0
    });

    private static final Paint FILTER_PAINT = makeFilterPaint();

    private static Paint makeFilterPaint() {
        Paint p = new Paint();
        p.setColorFilter(GRAYSCALE);
        return p;
    }

    public EinkTextView(Context context) {
        super(context);
    }

    public EinkTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (ThemeManager.isEink()) {
            int sc = canvas.saveLayer(0, 0, getWidth(), getHeight(),
                    FILTER_PAINT, Canvas.ALL_SAVE_FLAG);
            super.onDraw(canvas);
            canvas.restoreToCount(sc);
        } else {
            super.onDraw(canvas);
        }
    }
}
