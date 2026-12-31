package com.realnews.droid.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/**
 * Tiny vector icon painter (RNTheme's canvas-drawn arrows, ported) so the
 * app needs no raster assets: menu icons, toolbar arrows and stars are
 * drawn on the fly and tinted per theme. This also keeps e-ink crisp,
 * where every icon should be pure black or white.
 */
public final class IconPainter {

    private IconPainter() {
    }

    private static abstract class Base extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int sizePx;

        Base(int sizePx, int color) {
            this.sizePx = sizePx;
            paint.setColor(color);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            paint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return sizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return sizePx;
        }
    }

    public static Drawable chevronUp(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                Path p = new Path();
                float s = sizePx;
                p.moveTo(s * 0.22f, s * 0.58f);
                p.lineTo(s * 0.50f, s * 0.30f);
                p.lineTo(s * 0.78f, s * 0.58f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.11f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                canvas.drawPath(p, paint);
            }
        };
    }

    public static Drawable chevronDown(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                Path p = new Path();
                float s = sizePx;
                p.moveTo(s * 0.22f, s * 0.42f);
                p.lineTo(s * 0.50f, s * 0.70f);
                p.lineTo(s * 0.78f, s * 0.42f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.11f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                canvas.drawPath(p, paint);
            }
        };
    }

    public static Drawable chevronLeft(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                Path p = new Path();
                float s = sizePx;
                p.moveTo(s * 0.60f, s * 0.22f);
                p.lineTo(s * 0.32f, s * 0.50f);
                p.lineTo(s * 0.60f, s * 0.78f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.11f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                canvas.drawPath(p, paint);
            }
        };
    }

    public static Drawable star(int sizePx, int color, final boolean filled) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                Path p = new Path();
                float cx = s / 2f, cy = s / 2f;
                float rOut = s * 0.42f, rIn = s * 0.18f;
                for (int i = 0; i < 5; i++) {
                    double aOut = -Math.PI / 2 + i * (2 * Math.PI / 5);
                    double aIn = aOut + Math.PI / 5;
                    float xo = (float) (cx + rOut * Math.cos(aOut));
                    float yo = (float) (cy + rOut * Math.sin(aOut));
                    float xi = (float) (cx + rIn * Math.cos(aIn));
                    float yi = (float) (cy + rIn * Math.sin(aIn));
                    if (i == 0) p.moveTo(xo, yo);
                    else p.lineTo(xo, yo);
                    p.lineTo(xi, yi);
                }
                p.close();
                if (filled) {
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawPath(p, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(s * 0.09f);
                    paint.setStrokeJoin(Paint.Join.ROUND);
                    canvas.drawPath(p, paint);
                }
            }
        };
    }

    public static Drawable plus(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.11f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(s * 0.22f, s * 0.5f, s * 0.78f, s * 0.5f, paint);
                canvas.drawLine(s * 0.5f, s * 0.22f, s * 0.5f, s * 0.78f, paint);
            }
        };
    }

    public static Drawable refresh(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.10f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                android.graphics.RectF oval =
                        new android.graphics.RectF(s * 0.24f, s * 0.24f, s * 0.76f, s * 0.76f);
                canvas.drawArc(oval, -30, 250, false, paint);
                // arrowhead
                Path a = new Path();
                a.moveTo(s * 0.86f, s * 0.20f);
                a.lineTo(s * 0.88f, s * 0.44f);
                a.lineTo(s * 0.64f, s * 0.38f);
                a.close();
                paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(a, paint);
            }
        };
    }

    public static Drawable gear(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                paint.setStyle(Paint.Style.FILL);
                float cx = s / 2f, cy = s / 2f;
                float rOuter = s * 0.42f, rInner = s * 0.30f;
                Path p = new Path();
                int teeth = 8;
                for (int i = 0; i < teeth; i++) {
                    double a0 = i * (2 * Math.PI / teeth);
                    double a1 = a0 + Math.PI / teeth * 0.45;
                    double a2 = a0 + Math.PI / teeth;
                    float x0 = (float) (cx + rOuter * Math.cos(a0));
                    float y0 = (float) (cy + rOuter * Math.sin(a0));
                    float x1 = (float) (cx + rInner * Math.cos(a1));
                    float y1 = (float) (cy + rInner * Math.sin(a1));
                    float x2 = (float) (cx + rInner * Math.cos(a2));
                    float y2 = (float) (cy + rInner * Math.sin(a2));
                    if (i == 0) p.moveTo(x0, y0);
                    else p.lineTo(x0, y0);
                    p.lineTo(x1, y1);
                    p.lineTo(x2, y2);
                }
                p.close();
                canvas.drawPath(p, paint);
                canvas.drawCircle(cx, cy, s * 0.16f, paint);
                // hole
                paint.setXfermode(new android.graphics.PorterDuffXfermode(
                        android.graphics.PorterDuff.Mode.CLEAR));
                canvas.drawCircle(cx, cy, s * 0.09f, paint);
                paint.setXfermode(null);
            }
        };
    }

    public static Drawable play(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                Path p = new Path();
                p.moveTo(s * 0.30f, s * 0.20f);
                p.lineTo(s * 0.78f, s * 0.5f);
                p.lineTo(s * 0.30f, s * 0.80f);
                p.close();
                paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(p, paint);
            }
        };
    }

    public static Drawable pause(int sizePx, int color) {
        return new Base(sizePx, color) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(s * 0.28f, s * 0.22f, s * 0.44f, s * 0.78f, paint);
                canvas.drawRect(s * 0.56f, s * 0.22f, s * 0.72f, s * 0.78f, paint);
            }
        };
    }

    /** Default feed icon: the little classic RSS glyph on a rounded square. */
    public static Drawable feedIconPlaceholder(int sizePx, int bg, int fg) {
        return new Base(sizePx, 0) {
            @Override
            public void draw(Canvas canvas) {
                float s = sizePx;
                android.graphics.RectF r = new android.graphics.RectF(0, 0, s, s);
                paint.setColor(bg);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(r, s * 0.2f, s * 0.2f, paint);
                paint.setColor(fg);
                canvas.drawCircle(s * 0.26f, s * 0.74f, s * 0.07f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(s * 0.075f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                android.graphics.RectF arc1 =
                        new android.graphics.RectF(s * 0.09f, s * 0.57f, s * 0.43f, s * 0.91f);
                canvas.drawArc(arc1, 180, -90, false, paint);
                android.graphics.RectF arc2 =
                        new android.graphics.RectF(-s * 0.02f, s * 0.44f, s * 0.56f, s * 1.02f);
                canvas.drawArc(arc2, 180, -90, false, paint);
            }
        };
    }
}
