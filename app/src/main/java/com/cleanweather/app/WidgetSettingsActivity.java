package com.cleanweather.app;

import com.cleanweather.app.data.City;
import com.cleanweather.app.data.CityStore;
import com.cleanweather.app.util.SystemBar;
import com.cleanweather.app.widget.HourlyWidgetProvider;
import com.cleanweather.app.widget.RainWidgetProvider;
import com.cleanweather.app.widget.SmallWidgetProvider;
import com.cleanweather.app.widget.TrendWidgetProvider;
import com.cleanweather.app.widget.WidgetPrefs;
import com.cleanweather.app.widget.WidgetSync;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 组件管理页：列出桌面上所有本应用小组件实例，
 * 每行可切换"点击进入应用"开关、选择该实例的数据来源城市。
 */
public class WidgetSettingsActivity extends Activity {

    private static final int COLOR_TITLE = 0xFF222222;
    private static final int COLOR_SUB = 0xFF9AA4B2;
    private static final int COLOR_ICON = 0xFF5B6B7C;
    private static final int HEADER_COLOR = 0xFF1B2A4A;

    /** 4 款组件的类型标签 / 图标（与 Provider 一一对应） */
    private static final Class<?>[] PROVIDERS = {
            SmallWidgetProvider.class, HourlyWidgetProvider.class,
            RainWidgetProvider.class, TrendWidgetProvider.class};
    private static final int[] TYPE_LABELS = {
            R.string.widget_small_label, R.string.widget_hourly_label,
            R.string.widget_rain_label, R.string.widget_trend_label};
    private static final int[] TYPE_ICONS = {
            R.drawable.ic_partly_sunny, R.drawable.ic_sunny,
            R.drawable.ic_rain, R.drawable.ic_mostly_cloudy};

    private CityStore store;
    private LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_widget_settings);

        store = new CityStore(this);
        container = findViewById(R.id.widgetContainer);

        SystemBar.applyHeader(this, HEADER_COLOR, 0xFFF5F6F8);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 每次进入/回到本页都重建列表，保持与桌面实际组件一致
        renderRows();
    }

    // ================= 列表构建 =================

    private void renderRows() {
        container.removeAllViews();

        // 收集桌面上全部本应用组件实例：[appWidgetId, 类型下标]
        AppWidgetManager am = AppWidgetManager.getInstance(this);
        List<int[]> entries = new ArrayList<>();
        for (int t = 0; t < PROVIDERS.length; t++) {
            for (int id : am.getAppWidgetIds(new ComponentName(this, PROVIDERS[t]))) {
                entries.add(new int[]{id, t});
            }
        }

        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(getString(R.string.widget_empty_hint));
            empty.setTextColor(COLOR_SUB);
            empty.setTextSize(13);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(56), 0, 0);
            container.addView(empty);
            return;
        }

        addSectionLabel(getString(R.string.settings_widget));
        LinearLayout section = addSection();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) addDivider(section);
            int widgetId = entries.get(i)[0];
            int type = entries.get(i)[1];
            addWidgetRow(section, widgetId, TYPE_LABELS[type], TYPE_ICONS[type]);
        }
    }

    /** 单个组件实例行：类型名 + 数据来源城市 + "点击进入应用"开关；点击行弹城市单选 */
    private void addWidgetRow(LinearLayout section, final int widgetId, int typeLabelRes, int typeIconRes) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(58));
        row.setPadding(dp(16), dp(11), dp(14), dp(11));

        ImageView icon = new ImageView(this);
        icon.setImageResource(typeIconRes);
        icon.setColorFilter(COLOR_ICON);
        row.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(14);
        clp.rightMargin = dp(8);

        TextView title = new TextView(this);
        title.setText(typeLabelRes);
        title.setTextColor(COLOR_TITLE);
        title.setTextSize(15);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(title);

        TextView sub = new TextView(this);
        sub.setText(sourceText(widgetId));
        sub.setTextColor(COLOR_SUB);
        sub.setTextSize(12);
        sub.setMaxLines(2);
        col.addView(sub);
        row.addView(col, clp);

        // 点击进入应用开关：改动立即保存并重渲染该组件
        Switch sw = new Switch(this);
        sw.setChecked(WidgetPrefs.isClickable(this, widgetId));
        sw.setShowText(false);
        sw.setPadding(0, 0, 0, 0);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                WidgetPrefs.setClickable(WidgetSettingsActivity.this, widgetId, isChecked);
                WidgetSync.enqueueUpdate(WidgetSettingsActivity.this, new int[]{widgetId}, null);
            }
        });
        row.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        applySelectable(row);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCityDialog(widgetId);
            }
        });

        section.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 该实例当前数据来源城市的展示文案（跟随应用时附上解析到的城市名） */
    private String sourceText(int widgetId) {
        String fixed = WidgetPrefs.getCityId(this, widgetId);
        if (fixed != null && !fixed.isEmpty()) {
            for (City c : store.loadCities()) {
                if (c.id.equals(fixed)) return c.name;
            }
        }
        City cur = WidgetSync.resolveCity(store);
        return getString(R.string.widget_source_follow_fmt, cur.name);
    }

    /** 数据来源城市单选：第一项"跟随应用当前城市"，之后是已添加城市 */
    private void showCityDialog(final int widgetId) {
        final List<City> cities = store.loadCities();
        final String[] items = new String[cities.size() + 1];
        items[0] = getString(R.string.widget_source_follow);
        for (int i = 0; i < cities.size(); i++) items[i + 1] = cities.get(i).name;

        String cur = WidgetPrefs.getCityId(this, widgetId);
        int checked = 0; // 跟随应用（含固定城市已被删除的情况）
        if (cur != null && !cur.isEmpty()) {
            for (int i = 0; i < cities.size(); i++) {
                if (cities.get(i).id.equals(cur)) {
                    checked = i + 1;
                    break;
                }
            }
        }

        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.widget_source_title))
                .setSingleChoiceItems(items, checked, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        WidgetPrefs.setCityId(WidgetSettingsActivity.this, widgetId,
                                which == 0 ? "" : cities.get(which - 1).id);
                        dialog.dismiss();
                        renderRows();
                        // 立即按新城市刷新该组件：读该城市缓存，过期则后台拉取
                        WidgetSync.enqueueUpdate(WidgetSettingsActivity.this, new int[]{widgetId}, null);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ================= 行控件（与设置页同款风格） =================

    private void addSectionLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(COLOR_SUB);
        label.setTextSize(12.5f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        lp.topMargin = dp(16);
        lp.bottomMargin = dp(7);
        container.addView(label, lp);
    }

    private LinearLayout addSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setBackgroundResource(R.drawable.bg_settings_section);
        container.addView(section, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return section;
    }

    private void addDivider(LinearLayout section) {
        View line = new View(this);
        line.setBackgroundColor(0xFFEDF0F3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(52);
        section.addView(line, lp);
    }

    private void applySelectable(View v) {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
            v.setBackgroundResource(tv.resourceId);
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
