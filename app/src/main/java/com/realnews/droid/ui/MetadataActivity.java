package com.realnews.droid.ui;

import android.app.Activity;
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
import com.realnews.droid.app.RealNewsApp;
import com.realnews.droid.app.ThemeManager;
import com.realnews.droid.core.DateParser;
import com.realnews.droid.core.Feed;
import com.realnews.droid.core.FeedItem;
import com.realnews.droid.core.HtmlUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * All-fields inspector, ported from RNMetadataViewController: every standard
 * and custom XML field of the article. Links open the browser; other values
 * are copied to the clipboard on tap.
 */
public class MetadataActivity extends Activity {

    private int themeGen;
    private List<String> keys = new ArrayList<String>();
    private List<String> values = new ArrayList<String>();

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        super.attachBaseContext(com.realnews.droid.app.AppLocale.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeManager.apply(RealNewsApp.get(this).prefs());
        setTheme(ThemeManager.themeResId());

        setTitle(R.string.all_fields);

        ArrayList<String> ids = getIntent().getStringArrayListExtra("items");
        int index = getIntent().getIntExtra("index", 0);
        FeedItem item = resolve(ids, index);

        if (item != null) {
            collect(item);
        }

        ListView list = new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(ThemeManager.separator()));
        list.setDividerHeight(1);
        list.setBackgroundColor(ThemeManager.groupedBackground());
        list.setAdapter(new MetaAdapter());
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                String value = values.get(position);
                if (value.startsWith("http://") || value.startsWith("https://")
                        || value.startsWith("magnet:")) {
                    Ui.openUrl(MetadataActivity.this, value);
                } else {
                    Ui.copyToClipboard(MetadataActivity.this, value);
                    Ui.toast(MetadataActivity.this, R.string.copied_to_clipboard);
                }
            }
        });
        setContentView(list);
        themeGen = RealNewsApp.get(this).prefs().themeGeneration();

        ThemeManager.styleActionBar(this, getActionBar(), true);
    }

    private FeedItem resolve(ArrayList<String> ids, int index) {
        if (ids == null || index < 0 || index >= ids.size()) return null;
        String id = ids.get(index);
        for (Feed f : RealNewsApp.get(this).store().feeds()) {
            for (FeedItem it : f.items) {
                if (it.identifier != null && it.identifier.equals(id)) return it;
            }
        }
        return null;
    }

    private void collect(FeedItem item) {
        add("title", item.title);
        add("link", item.link);
        add("author", item.author);
        if (item.publishDateString != null && item.publishDateString.length() > 0) {
            long parsed = DateParser.parse(item.publishDateString);
            add("pubDate", parsed > 0
                    ? DateParser.formatDateTime(parsed) + "  (" + item.publishDateString + ")"
                    : item.publishDateString);
        }
        add("guid / id", item.identifier);
        if (item.enclosureURL != null && item.enclosureURL.length() > 0) {
            add("enclosure", item.enclosureURL + " (" + (item.enclosureType == null ? "file" : item.enclosureType)
                    + ", " + HtmlUtil.formatBytes(item.enclosureLength) + ")");
        }

        if (item.extraData != null && !item.extraData.isEmpty()) {
            TreeMap<String, Object> sorted = new TreeMap<String, Object>();
            sorted.putAll(item.extraData);
            for (Map.Entry<String, Object> e : sorted.entrySet()) {
                String key = e.getKey().toLowerCase();
                if (key.equals("title") || key.equals("link")) continue;
                add(e.getKey(), displayValue(e.getValue()));
            }
        }
    }

    private String displayValue(Object value) {
        if (value instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object o : (List<?>) value) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(displayValue(o));
            }
            return sb.toString();
        }
        String text = value == null ? "" : String.valueOf(value);
        String lower = text.toLowerCase();
        if (lower.equals("pubdate") || lower.equals("published") || lower.equals("updated")
                || lower.equals("dc:date") || lower.equals("date")) {
            long parsed = DateParser.parse(text);
            if (parsed > 0) return DateParser.formatDateTime(parsed) + "  (" + text + ")";
        }
        return text;
    }

    private void add(String key, String value) {
        if (key == null || value == null || value.length() == 0) return;
        keys.add(key);
        values.add(value);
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
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    private class MetaAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return keys.size();
        }

        @Override
        public Object getItem(int position) {
            return values.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView key;
            TextView value;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                key = (TextView) row.getTag(R.id.row_title);
                value = (TextView) row.getTag(R.id.row_detail);
            } else {
                row = new LinearLayout(MetadataActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                int pad = Ui.dp(MetadataActivity.this, 12);
                row.setPadding(pad, pad, pad, pad);
                row.setBackgroundDrawable(ThemeManager.rowSelector());

                key = new EinkTextView(MetadataActivity.this);
                key.setTextSize(12);
                key.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                key.setTextColor(ThemeManager.textSecondary());
                row.addView(key, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                value = new EinkTextView(MetadataActivity.this);
                value.setTextSize(14);
                value.setLineSpacing(Ui.dp(MetadataActivity.this, 2), 1f);
                row.addView(value, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                row.setTag(R.id.row_title, key);
                row.setTag(R.id.row_detail, value);
            }

            key.setText(keys.get(position));
            String v = values.get(position);
            value.setText(v);
            if (v.startsWith("http://") || v.startsWith("https://") || v.startsWith("magnet:")) {
                value.setTextColor(ThemeManager.rowTextColors(ThemeManager.linkText()));
            } else {
                value.setTextColor(ThemeManager.rowTextColors(ThemeManager.textPrimary()));
            }
            return row;
        }
    }
}
