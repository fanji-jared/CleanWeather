package com.cleanweather.app.widget;

import android.content.Context;

/** 小组件实例级状态（翻页页码）持久化 */
public final class WidgetPrefs {

    private static final String PREFS = "weather_widgets";
    private static final String KEY_PAGE_PREFIX = "page_";

    private WidgetPrefs() {
    }

    public static int getPage(Context ctx, int widgetId) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PAGE_PREFIX + widgetId, 0);
    }

    public static void setPage(Context ctx, int widgetId, int page) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_PAGE_PREFIX + widgetId, page).apply();
    }

    public static void clear(Context ctx, int widgetId) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_PAGE_PREFIX + widgetId).apply();
    }
}
