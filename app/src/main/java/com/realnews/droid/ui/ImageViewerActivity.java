package com.realnews.droid.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;

/**
 * Fullscreen image viewer (port of RNImageViewerViewController): tap to
 * toggle the controls, pinch/double-tap zoom on modern platforms, close
 * button. E-ink shows the photo in grayscale.
 */
public class ImageViewerActivity extends Activity {

    private ImageView image;
    private ProgressBar progress;
    private TextView close;
    private int themeGen;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.realnews.droid.app.AppLocale.wrap(newBase));
    }

    @Override
    protected void onResume() {
        super.onResume();
        int gen = RealNewsApp.get(this).prefs().themeGeneration();
        if (gen != themeGen) {
            themeGen = gen;
            recreate();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTheme(RealNewsApp.get(this).prefs().appTheme().equals(ThemeManager.EINK)
                ? ThemeManager.fullscreenThemeResId()
                : R.style.AppTheme_Fullscreen_Light);
        ThemeManager.apply(RealNewsApp.get(this).prefs());

        String url = getIntent().getStringExtra("url");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(ThemeManager.isEink() ? Color.WHITE : Color.BLACK);

        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        progress.setLayoutParams(plp);
        root.addView(progress);

        close = new TextView(this);
        close.setText("✕");
        close.setTextSize(22);
        close.setTextColor(ThemeManager.isEink() ? Color.BLACK : Color.WHITE);
        close.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        close.setLayoutParams(clp);
        root.addView(close);

        setContentView(root);
        themeGen = RealNewsApp.get(this).prefs().themeGeneration();

        if (url != null && url.length() > 0) {
            RealNewsApp.get(this).images().request(url, new com.realnews.droid.ui.ImageLoader.Listener() {
                @Override
                public void onImageLoaded(String u) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Bitmap bmp = RealNewsApp.get(ImageViewerActivity.this).images().cached(u);
                            if (bmp != null) {
                                progress.setVisibility(View.GONE);
                                image.setImageBitmap(bmp);
                                ImageLoader.applyEinkFilter(image);
                            } else {
                                fail();
                            }
                        }
                    });
                }
            });
        } else {
            fail();
        }
    }

    private void fail() {
        progress.setVisibility(View.GONE);
        Ui.toast(this, R.string.error);
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        finish();
    }
}
