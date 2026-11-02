package com.cleanweather.app.widget;

import android.content.Context;

/**
 * 小组件持久化：实例级状态（翻页页码、点击开关、数据来源城市）+ 全局刷新频率。
 * 实例级键均以 appWidgetId 为后缀，组件被删除时由 clear() 一并清理。
 */
public final class WidgetPrefs {

    private static final String PREFS = "weather_widgets";
    private static final String KEY_PAGE_PREFIX = "page_";
    private static final String KEY_CLICKABLE_PREFIX = "clickable_";
    private static final String KEY_CITY_PREFIX = "city_";
    private static final String KEY_REFRESH_MINUTES = "refresh_minutes";

    /** 全局刷新频率默认值（分钟），JobScheduler 允许的最小周期即 15 分钟 */
    public static final int DEFAULT_REFRESH_MINUTES = 30;

    private WidgetPrefs() {
    }

    // ================= 实例级：翻页页码 =================

    public static int getPage(Context ctx, int widgetId) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PAGE_PREFIX + widgetId, 0);
    }

    public static void setPage(Context ctx, int widgetId, int page) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_PAGE_PREFIX + widgetId, page).apply();
    }

    // ================= 实例级：是否可点击进入应用（默认开） =================

    public static boolean isClickable(Context ctx, int widgetId) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_CLICKABLE_PREFIX + widgetId, true);
    }

    public static void setClickable(Context ctx, int widgetId, boolean clickable) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_CLICKABLE_PREFIX + widgetId, clickable).apply();
    }

    // ================= 实例级：数据来源城市（空串 = 跟随应用当前城市） =================

    public static String getCityId(Context ctx, int widgetId) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_CITY_PREFIX + widgetId, "");
    }

    public static void setCityId(Context ctx, int widgetId, String cityId) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_CITY_PREFIX + widgetId, cityId == null ? "" : cityId).apply();
    }

    // ================= 全局：定时刷新频率（分钟） =================

    public static int getRefreshMinutes(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_REFRESH_MINUTES, DEFAULT_REFRESH_MINUTES);
    }

    public static void setRefreshMinutes(Context ctx, int minutes) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_REFRESH_MINUTES, minutes).apply();
    }

    // ================= 清理 =================

    /** 组件实例被删除时清掉它的全部键（页码 / 点击开关 / 数据来源城市） */
    public static void clear(Context ctx, int widgetId) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PAGE_PREFIX + widgetId)
                .remove(KEY_CLICKABLE_PREFIX + widgetId)
                .remove(KEY_CITY_PREFIX + widgetId)
                .apply();
    }
}
