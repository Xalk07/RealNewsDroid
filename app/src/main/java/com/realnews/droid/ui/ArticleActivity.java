package com.realnews.droid.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.realnews.droid.R;
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.Feed;
import com.realnews.droid.core.FeedItem;
import com.realnews.droid.core.HtmlUtil;
import com.realnews.droid.core.Readability;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Article reader, ported from RNArticleViewController: the HTML reader with
 * day/sepia/night/e-ink themes, full-text extraction, podcast playback,
 * image viewer, metadata inspector, and prev/next navigation. The e-ink
 * theme adds the ink-display page bar with up/down arrows and a page
 * counter at the bottom of the article.
 */
public class ArticleActivity extends Activity {

    public static final String IMG_SCHEME = "realnews-img://";
    /** The template's JS tap interceptor routes every link click through this. */
    public static final String OPEN_SCHEME = "realnews-open://";

    private static final int MENU_OPEN = 1;
    private static final int MENU_COPY = 2;
    private static final int MENU_FIELDS = 3;
    private static final int MENU_FULLTEXT = 4;

    private List<FeedItem> items = new ArrayList<FeedItem>();
    private int index = -1;
    private FeedItem item;

    private WebView webView;
    private int themeGen;
    private int bottomBarHeightPx;
    private LinearLayout audioBanner;
    private ImageView playPauseButton;
    private SeekBar seekBar;
    private TextView audioTitle;
    private MediaPlayer player;
    private boolean playerPrepared;
    private final Handler handler = new Handler();
    private final Runnable seekUpdater = new Runnable() {
        @Override
        public void run() {
            updateSeekBar();
            if (player != null && player.isPlaying()) {
                handler.postDelayed(this, 500);
            }
        }
    };

    private View bottomBar;
    private ImageView prevButton;
    private ImageView nextButton;
    private ImageView starButton;
    private boolean isFullTextMode;

    private String template;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.realnews.droid.app.AppLocale.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeManager.apply(RealNewsApp.get(this).prefs());
        setTheme(ThemeManager.themeResId());

        ArrayList<String> ids = getIntent().getStringArrayListExtra("items");
        index = getIntent().getIntExtra("index", 0);
        resolveItems(ids);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(ThemeManager.windowBackground());

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        root.addView(main, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        webView = buildWebView();
        // No flash of the wrong color before the HTML paints.
        webView.setBackgroundColor(ThemeManager.isBlack() ? 0xFF101012 : Color.WHITE);
        main.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        audioBanner = buildAudioBanner();
        audioBanner.setVisibility(View.GONE);
        main.addView(audioBanner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        bottomBar = buildBottomBar();
        // EXACT height: a fixed toolbar can never stretch over the article
        // (the light/black fullscreen bug) and can never collapse away
        // (the missing e-ink toolbar).
        main.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bottomBarHeightPx));

        setContentView(root);
        applyActionBar();
        themeGen = RealNewsApp.get(this).prefs().themeGeneration();

        template = readAsset("reader_template.html");
        if (index >= 0 && index < items.size()) {
            item = items.get(index);
            if (item != null && !item.isRead) {
                RealNewsApp.get(this).store().markItemRead(item, true);
            }
        }
        loadArticle();
        updateAudioBanner();
        updateBarButtons();
    }

    private void applyActionBar() {
        ThemeManager.styleActionBar(this, getActionBar(), true);
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    // ------------------------------------------------------------- item lookup

    private void resolveItems(ArrayList<String> ids) {
        items.clear();
        if (ids == null) return;
        List<Feed> feeds = RealNewsApp.get(this).store().feeds();
        String wantedId = (index >= 0 && index < ids.size()) ? ids.get(index) : null;
        for (String id : ids) {
            FeedItem found = null;
            for (Feed f : feeds) {
                for (FeedItem it : f.items) {
                    if (it.identifier != null && it.identifier.equals(id)) {
                        found = it;
                        break;
                    }
                }
                if (found != null) break;
            }
            if (found != null) items.add(found); // purged items are skipped
        }
        // Keep the requested article selected even after others were purged.
        if (wantedId != null) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).identifier != null && items.get(i).identifier.equals(wantedId)) {
                    index = i;
                    return;
                }
            }
        }
        if (index >= items.size()) index = Math.max(0, items.size() - 1);
    }

    // ------------------------------------------------------------------- webview

    @SuppressLint("SetJavaScriptEnabled")
    private WebView buildWebView() {
        WebView wv = new WebView(this);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setDefaultTextEncodingName("utf-8");
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            } catch (Throwable ignore) {
            }
        }
        wv.setWebViewClient(new WebViewClient() {
            // Modern WebViews call the WebResourceRequest variant and only
            // fall back to the String one when the new method is absent -
            // overriding BOTH is the only reliable combination.
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(view, url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                try {
                    return handleUrl(view, request.getUrl().toString());
                } catch (Throwable t) {
                    return true;
                }
            }
        });
        return wv;
    }

    /** Central navigation handler for the article WebView. */
    private boolean handleUrl(WebView view, String url) {
        if (url == null) return true;

        if (url.startsWith(IMG_SCHEME)) {
            openImageViewer(decode(url.substring(IMG_SCHEME.length())));
            return true;
        }
        if (url.startsWith(OPEN_SCHEME)) {
            openExternally(view, decode(url.substring(OPEN_SCHEME.length())));
            return true;
        }
        if (url.startsWith("http://") || url.startsWith("https://")) {
            openExternally(view, url);
            return true;
        }
        return true; // anything else goes nowhere
    }

    private String decode(String raw) {
        try {
            return java.net.URLDecoder.decode(raw, "utf-8");
        } catch (Exception e) {
            return raw;
        }
    }

    /**
     * Open a link outside the app; every failure path still does something
     * visible, so a tap can never be a complete no-op.
     */
    private void openExternally(final WebView view, final String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            return;
        } catch (Exception noDefaultHandler) {
        }
        try {
            startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_VIEW, Uri.parse(url)), null));
            return;
        } catch (Exception noChooser) {
        }
        // No browser at all: show the page in place.
        try {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    view.loadUrl(url);
                }
            });
        } catch (Throwable ignore) {
        }
    }

    private String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            ByteArrayOutputStream buf = new ByteArrayOutputStream(8192);
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            in.close();
            return buf.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    // -------------------------------------------------------------- rendering

    /**
     * Build the article page from the reader template. Plain-text articles
     * (no HTML markup, e.g. the CBR currency feed) keep their line breaks
     * via the .plain wrapper - the fix for the "everything on one line" bug.
     */
    private void loadArticle() {
        if (item == null) {
            webView.loadUrl("about:blank");
            setTitle(R.string.articles);
            return;
        }
        if (template == null || template.length() == 0) {
            template = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width'>"
                    + "</head><body class='__THEME_CLASS__'><h1>__TITLE__</h1>__BADGE__"
                    + "<div class='article-content'>__CONTENT__</div>__EXTRADATA__</body></html>";
        }

        String readerTheme = RealNewsApp.get(this).prefs().effectiveReaderTheme();
        String themeClass = "theme-" + readerTheme;
        if (readerTheme.equals("eink")) themeClass += " has-pager";

        String font = RealNewsApp.get(this).prefs().readerFont();
        String fontSize = String.valueOf(RealNewsApp.get(this).prefs().readerFontSize());

        String title = HtmlUtil.escapeHtml(
                item.title != null && item.title.length() > 0 ? item.title : "(No Title)");

        String badge = isFullTextMode
                ? "<div class='fulltext-badge'>" + HtmlUtil.escapeHtml(getString(R.string.fulltext)) + "</div>"
                : "";

        StringBuilder meta = new StringBuilder();
        if (item.author != null && item.author.length() > 0) {
            meta.append("<span class='author'>").append(HtmlUtil.escapeHtml(item.author)).append("</span>");
        }
        // "1 день назад (31 декабря 2026 г., 02:00)" - relative first, then
        // the exact publication moment in the device's timezone and locale.
        String date;
        if (item.publishDate > 0) {
            date = Ui.relativeDate(this, item.publishDate)
                    + " (" + Ui.exactDateTime(this, item.publishDate) + ")";
        } else {
            date = item.publishDateString != null ? item.publishDateString : "";
        }
        if (date.length() > 0) {
            if (meta.length() > 0) meta.append(" &bull; ");
            meta.append(HtmlUtil.escapeHtml(date));
        }
        if (item.link != null && item.link.length() > 0) {
            if (meta.length() > 0) meta.append(" &bull; ");
            meta.append("<a href='").append(HtmlUtil.escapeHtml(item.link)).append("'>")
                    .append(HtmlUtil.escapeHtml(getString(R.string.source))).append("</a>");
        }

        String content;
        if (isFullTextMode && item.fullTextContent != null && item.fullTextContent.length() > 0) {
            content = HtmlUtil.reescapeAmps(item.fullTextContent);
        } else if (item.content != null && item.content.length() > 0) {
            content = renderContent(item.content);
        } else if (item.summary != null && item.summary.length() > 0) {
            content = renderContent(item.summary);
        } else {
            content = "";
        }

        // The feed's preview picture: shown ONLY when the article itself
        // carries no image, so articles with their own pictures never get
        // a duplicate on top.
        boolean contentHasImg = content != null
                && content.toLowerCase(java.util.Locale.US).contains("<img");
        String previewUrl = null;
        if (!contentHasImg) {
            previewUrl = item.leadImageURL != null && item.leadImageURL.length() > 0
                    ? item.leadImageURL : item.thumbnailURL;
        }
        String preview = "";
        if (previewUrl != null && previewUrl.length() > 0) {
            preview = "<div class='article-content'><img src='" + HtmlUtil.escapeHtml(previewUrl)
                    + "' alt='' onerror=\"this.style.display='none'\"/></div>";
            content = preview + content;
        }

        String enclosure = "";
        if (item.enclosureURL != null && item.enclosureURL.length() > 0) {
            String type = item.enclosureType == null ? "" : item.enclosureType.toLowerCase();
            if (type.startsWith("image/")) {
                // Skip the enclosure image when the article (or the preview
                // we just added) already shows the very same picture.
                boolean duplicate = contentHasImg
                        || (previewUrl != null && item.enclosureURL.equals(previewUrl));
                if (!duplicate) {
                    enclosure = "<div class='article-content'><img src='" + HtmlUtil.escapeHtml(item.enclosureURL)
                            + "' alt='' onerror=\"this.style.display='none'\"/></div>";
                }
            } else if (!item.hasAudioEnclosure()) {
                enclosure = "<div class='enclosure-box'>"
                        + "<a href='" + HtmlUtil.escapeHtml(item.enclosureURL) + "'>"
                        + HtmlUtil.escapeHtml(getString(R.string.download_attachment)) + "</a>"
                        + " <small>(" + HtmlUtil.escapeHtml(item.enclosureType == null ? "file" : item.enclosureType)
                        + ", " + HtmlUtil.formatBytes(item.enclosureLength) + ")</small></div>";
            }
        }

        // Habr-style feeds end with "Читать далее" links carrying
        // target="_blank", which old WebViews swallow silently.
        content = HtmlUtil.stripTargetBlank(content);

        String extra = renderExtraData();

        String html = template
                .replace("__THEME_CLASS__", themeClass)
                .replace("__FONT_FAMILY__", font)
                .replace("__FONT_SIZE__", fontSize)
                .replace("__TITLE__", title)
                .replace("__BADGE__", badge)
                .replace("__METABAR__", meta.toString())
                .replace("__AUDIO_PLAYER__", "")
                .replace("__ENCLOSURE__", enclosure)
                .replace("__CONTENT__", content)
                .replace("__EXTRADATA__", extra);

        String base = item.link != null && item.link.length() > 0 ? item.link : null;
        webView.loadDataWithBaseURL(base, html, "text/html", "utf-8", null);
        setTitle(item.title != null && item.title.length() > 0 ? item.title : getString(R.string.articles));
    }

    /**
     * Feed text arrives entity-decoded from the parser. HTML markup must be
     * preserved, bare ampersands re-escaped. Plain text (no tags) is escaped
     * fully and wrapped so line breaks show - each currency on its own line.
     */
    private String renderContent(String raw) {
        String text = raw.trim();
        if (HtmlUtil.isPlainTextContent(text)) {
            return "<div class='plain'>" + HtmlUtil.escapeHtml(text) + "</div>";
        }
        return HtmlUtil.reescapeAmps(text);
    }

    private String renderExtraData() {
        if (item.extraData == null || item.extraData.isEmpty()) return "";
        TreeMap<String, Object> sorted = new TreeMap<String, Object>();
        sorted.putAll(item.extraData);

        StringBuilder sb = new StringBuilder();
        sb.append("<div class='extradata-section'>")
                .append("<div class='extradata-title'>")
                .append(HtmlUtil.escapeHtml(getString(R.string.all_fields)))
                .append("</div><table class='extradata'>");

        for (Map.Entry<String, Object> e : sorted.entrySet()) {
            String key = e.getKey().toLowerCase();
            if (key.equals("title") || key.equals("link")) continue;
            Object value = e.getValue();
            String valStr = displayValue(value);
            if (valStr.length() == 0) continue;
            sb.append("<tr><td class='key'>").append(HtmlUtil.escapeHtml(e.getKey())).append("</td>");
            if (valStr.startsWith("http://") || valStr.startsWith("https://") || valStr.startsWith("magnet:")) {
                sb.append("<td class='val'><a href='").append(HtmlUtil.escapeHtml(valStr)).append("'>")
                        .append(HtmlUtil.escapeHtml(valStr)).append("</a></td></tr>");
            } else {
                sb.append("<td class='val'>").append(HtmlUtil.escapeHtml(valStr)).append("</td></tr>");
            }
        }
        sb.append("</table></div>");
        return sb.toString();
    }

    private String displayValue(Object value) {
        if (value instanceof List) {
            List<?> list = (List<?>) value;
            StringBuilder sb = new StringBuilder();
            for (Object o : list) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(displayValue(o));
            }
            return sb.toString();
        }
        String text = value == null ? "" : String.valueOf(value);
        if (text.startsWith("http") || text.startsWith("magnet:")) return text;
        return HtmlUtil.cleanString(text);
    }

    // -------------------------------------------------------------- full text

    private void toggleFullText() {
        if (item == null) return;
        if (isFullTextMode) {
            isFullTextMode = false;
            updateBarButtons();
            loadArticle();
            return;
        }
        if (item.fullTextContent != null && item.fullTextContent.length() > 0) {
            isFullTextMode = true;
            updateBarButtons();
            loadArticle();
            return;
        }
        if (item.link == null || item.link.length() == 0) {
            Ui.toast(this, R.string.no_link_in_article);
            return;
        }
        invalidateOptionsMenu(); // show "loading"
        final String link = item.link;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int timeout = RealNewsApp.get(ArticleActivity.this).store().getNetworkTimeout();
                com.realnews.droid.core.Http.Response resp =
                        com.realnews.droid.core.Http.getBounded(link, timeout, timeout + 8L);
                final Readability.Article article;
                if (resp.error == null && resp.status >= 200 && resp.status < 400
                        && resp.body != null && resp.body.length > 0) {
                    String html = com.realnews.droid.core.FeedParser.decodeBytes(resp.body);
                    article = html != null ? Readability.extract(html, link) : null;
                } else {
                    article = null;
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (article != null && article.contentHTML != null
                                && article.contentHTML.length() > 0) {
                            item.fullTextContent = article.contentHTML;
                            if (item.leadImageURL == null || item.leadImageURL.length() == 0) {
                                item.leadImageURL = article.leadImageURL;
                            }
                            isFullTextMode = true;
                            RealNewsApp.get(ArticleActivity.this).store().save();
                            updateBarButtons();
                            loadArticle();
                        } else {
                            Ui.toast(ArticleActivity.this, R.string.extraction_failed);
                        }
                        invalidateOptionsMenu();
                    }
                });
            }
        }).start();
    }

    // ----------------------------------------------------------- bottom toolbar

    /**
     * Bottom toolbar: [back] [spacer] [prev] [next] [spacer] [aA] [spacer] [star].
     *
     * Every level has an EXACT pixel height - the container added to the
     * activity, the row, the buttons and the spacers. WRAP_CONTENT is not
     * used anywhere in this chain: it stretched the orange gradient over
     * the whole article screen on some devices in the light/black themes,
     * and collapsed the toolbar entirely in the e-ink theme.
     */
    private View buildBottomBar() {
        final boolean eink = ThemeManager.isEink();
        int barH = Ui.dp(this, 54);
        int ruleH = eink ? Math.max(2, Ui.dp(this, 1)) : 0;
        bottomBarHeightPx = barH + ruleH;

        FrameLayout wrapper = new FrameLayout(this);
        if (eink) {
            wrapper.setBackgroundColor(Color.WHITE);
        } else {
            wrapper.setBackgroundDrawable(ThemeManager.actionBarBackground(this));
        }

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barH));

        int iconColor = eink ? Color.BLACK : Color.WHITE;
        int is = Ui.dp(this, 24);

        ImageView back = toolbarButton(IconPainter.chevronLeft(is, iconColor));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        prevButton = toolbarButton(IconPainter.chevronUp(is, iconColor));
        prevButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goRelative(-1);
            }
        });
        nextButton = toolbarButton(IconPainter.chevronDown(is, iconColor));
        nextButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goRelative(1);
            }
        });

        TextView appearance = textButton("aA", iconColor);
        appearance.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AppearanceDialog(ArticleActivity.this, new AppearanceDialog.OnChange() {
                    @Override
                    public void onAppearanceChanged() {
                        loadArticle();
                    }
                }).show();
            }
        });

        starButton = toolbarButton(IconPainter.star(is, iconColor, false));
        starButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (item == null) return;
                RealNewsApp.get(ArticleActivity.this).store().toggleFavorite(item);
                updateBarButtons();
            }
        });

        View[] widgets = {back, prevButton, nextButton, appearance, starButton};
        for (int i = 0; i < widgets.length; i++) {
            bar.addView(widgets[i]);
            if (i < widgets.length - 1) {
                View spacer = new View(this);
                // Height 0: the spacer can never influence the row height.
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
                bar.addView(spacer);
            }
        }

        wrapper.addView(bar);
        if (eink) {
            View rule = new View(this);
            rule.setBackgroundColor(Color.BLACK);
            rule.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ruleH, Gravity.TOP));
            wrapper.addView(rule);
        }
        return wrapper;
    }

    private ImageView toolbarButton(android.graphics.drawable.Drawable icon) {
        ImageView b = new ImageView(this);
        b.setImageDrawable(icon);
        int pad = Ui.dp(this, 13);
        b.setPadding(pad, pad, pad, pad);
        b.setBackgroundDrawable(ThemeManager.rowSelector());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                bottomBarButtonPx(), bottomBarButtonPx());
        b.setLayoutParams(lp);
        return b;
    }

    private TextView textButton(String label, int color) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(color);
        b.setTextSize(18);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundDrawable(ThemeManager.rowSelector());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                bottomBarButtonPx(), bottomBarButtonPx());
        b.setLayoutParams(lp);
        return b;
    }

    private int bottomBarButtonPx() {
        return Ui.dp(this, 54);
    }

    private void goRelative(int delta) {
        int next = index + delta;
        if (next < 0 || next >= items.size()) return;
        index = next;
        item = items.get(index);
        isFullTextMode = false;
        if (!item.isRead) {
            RealNewsApp.get(this).store().markItemRead(item, true);
        }
        updateBarButtons();
        loadArticle();
        updateAudioBanner();
    }

    private void updateBarButtons() {
        prevButton.setAlpha(index > 0 ? 1f : 0.35f);
        nextButton.setAlpha(index < items.size() - 1 ? 1f : 0.35f);
        prevButton.setEnabled(index > 0);
        nextButton.setEnabled(index < items.size() - 1);
        boolean fav = item != null && item.isFavorite;
        boolean eink = ThemeManager.isEink();
        int color = eink ? Color.BLACK : Color.WHITE;
        int is = Ui.dp(this, 24);
        starButton.setImageDrawable(IconPainter.star(is, color, fav));
    }

    // ------------------------------------------------------------- audio player

    private LinearLayout buildAudioBanner() {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 8);
        banner.setPadding(pad, pad, pad, pad);
        banner.setBackgroundColor(ThemeManager.groupedBackground());

        playPauseButton = new ImageView(this);
        int is = Ui.dp(this, 26);
        int iconColor = ThemeManager.isEink() ? Color.BLACK : 0xFF1E1E1E;
        playPauseButton.setImageDrawable(IconPainter.play(is, iconColor));
        playPauseButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlayback();
            }
        });
        banner.addView(playPauseButton, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(this, 8);
        textBox.setLayoutParams(tlp);

        audioTitle = new TextView(this);
        audioTitle.setTextSize(13);
        audioTitle.setMaxLines(1);
        audioTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        audioTitle.setTextColor(ThemeManager.textPrimary());
        textBox.addView(audioTitle);

        seekBar = new SeekBar(this);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && playerPrepared && player != null) {
                    try {
                        player.seekTo(progress);
                    } catch (Throwable ignore) {
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        textBox.addView(seekBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        banner.addView(textBox);
        return banner;
    }

    private void updateAudioBanner() {
        if (item != null && item.hasAudioEnclosure()) {
            audioBanner.setVisibility(View.VISIBLE);
            audioTitle.setText(item.title);
            releasePlayer();
            playerPrepared = false;
            playPauseButton.setImageDrawable(IconPainter.play(Ui.dp(this, 26),
                    ThemeManager.isEink() ? Color.BLACK : 0xFF1E1E1E));
            try {
                player = new MediaPlayer();
                player.setAudioStreamType(AudioManager.STREAM_MUSIC);
                player.setDataSource(item.enclosureURL);
                player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                    @Override
                    public void onPrepared(MediaPlayer mp) {
                        playerPrepared = true;
                        seekBar.setMax(mp.getDuration());
                    }
                });
                player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override
                    public void onCompletion(MediaPlayer mp) {
                        playPauseButton.setImageDrawable(IconPainter.play(Ui.dp(ArticleActivity.this, 26),
                                ThemeManager.isEink() ? Color.BLACK : 0xFF1E1E1E));
                    }
                });
                player.prepareAsync();
            } catch (Exception e) {
                audioBanner.setVisibility(View.GONE);
                releasePlayer();
            }
        } else {
            audioBanner.setVisibility(View.GONE);
            releasePlayer();
        }
    }

    private void togglePlayback() {
        if (player == null) return;
        try {
            if (player.isPlaying()) {
                player.pause();
                playPauseButton.setImageDrawable(IconPainter.play(Ui.dp(this, 26),
                        ThemeManager.isEink() ? Color.BLACK : 0xFF1E1E1E));
                handler.removeCallbacks(seekUpdater);
            } else {
                player.start();
                playPauseButton.setImageDrawable(IconPainter.pause(Ui.dp(this, 26),
                        ThemeManager.isEink() ? Color.BLACK : 0xFF1E1E1E));
                handler.removeCallbacks(seekUpdater);
                handler.postDelayed(seekUpdater, 500);
            }
        } catch (Throwable ignore) {
        }
    }

    private void updateSeekBar() {
        if (player != null && playerPrepared) {
            try {
                seekBar.setMax(player.getDuration());
                seekBar.setProgress(player.getCurrentPosition());
            } catch (Throwable ignore) {
            }
        }
    }

    private void releasePlayer() {
        handler.removeCallbacks(seekUpdater);
        if (player != null) {
            try {
                player.stop();
            } catch (Throwable ignore) {
            }
            try {
                player.release();
            } catch (Throwable ignore) {
            }
            player = null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Theme changed in Settings while this screen was open: rebuild.
        int gen = RealNewsApp.get(this).prefs().themeGeneration();
        if (gen != themeGen) {
            themeGen = gen;
            recreate();
        }
    }

    @Override
    protected void onPause() {
        // Flush queued read/starred/full-text saves before the process can die.
        RealNewsApp.get(this).store().flushPendingSaves();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        releasePlayer();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        int iconColor = ThemeManager.isEink() ? Color.BLACK : Color.WHITE;
        int is = Ui.dp(this, 24);
        menu.add(0, MENU_FULLTEXT, 0, isFullTextMode ? R.string.original : R.string.fulltext)
                .setIcon(IconPainter.refresh(is, iconColor));
        menu.add(0, MENU_OPEN, 0, R.string.open_in_browser);
        menu.add(0, MENU_COPY, 0, R.string.copy_link);
        menu.add(0, MENU_FIELDS, 0, R.string.all_fields);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        switch (menuItem.getItemId()) {
            case MENU_OPEN:
                if (item != null && item.link != null) Ui.openUrl(this, item.link);
                return true;
            case MENU_COPY:
                if (item != null && item.link != null && item.link.length() > 0) {
                    Ui.copyToClipboard(this, item.link);
                    Ui.toast(this, R.string.copied_to_clipboard);
                }
                return true;
            case MENU_FIELDS:
                if (item != null) {
                    Intent i = new Intent(this, MetadataActivity.class);
                    i.putStringArrayListExtra("items", getIntent().getStringArrayListExtra("items"));
                    i.putExtra("index", index);
                    startActivity(i);
                }
                return true;
            case MENU_FULLTEXT:
                toggleFullText();
                return true;
            case android.R.id.home:
                finish();
                return true;
        }
        return super.onOptionsItemSelected(menuItem);
    }

    private void openImageViewer(String url) {
        if (url == null || url.length() == 0) return;
        Intent i = new Intent(this, ImageViewerActivity.class);
        i.putExtra("url", url);
        startActivity(i);
    }
}
