package com.cleanweather.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * 小组件基类：统一处理系统更新 / 翻页 / 尺寸变化 / 删除清理。
 * 真正的数据加载与渲染全部委托给 WidgetSync（后台单线程）。
 */
public abstract class WeatherWidgetBase extends AppWidgetProvider {

    public static final String ACTION_PAGE_NEXT = "com.cleanweather.app.widget.action.PAGE_NEXT";
    public static final String ACTION_PAGE_PREV = "com.cleanweather.app.widget.action.PAGE_PREV";
    public static final String EXTRA_WIDGET_ID = "widget_id";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        // goAsync() 拿到 ~10s 窗口，网络请求与渲染在 WidgetSync 的后台线程完成
        WidgetSync.enqueueUpdate(context, appWidgetIds, goAsync());
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        // 首个组件实例被添加时确保定时刷新任务已注册（应用未启动也能按周期更新）
        WidgetSync.scheduleRefresh(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager,
                                          int appWidgetId, Bundle newOptions) {
        // 尺寸变化（拉伸/旋转）时按新尺寸重绘曲线 Bitmap
        WidgetSync.enqueueUpdate(context, new int[]{appWidgetId}, null);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        for (int id : appWidgetIds) WidgetPrefs.clear(context, id);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        String action = intent.getAction();
        if (ACTION_PAGE_NEXT.equals(action) || ACTION_PAGE_PREV.equals(action)) {
            int id = intent.getIntExtra(EXTRA_WIDGET_ID, -1);
            if (id <= 0) return;
            int cur = WidgetPrefs.getPage(context, id);
            // 页码先原样 ±1，渲染时按数据量取模归一化（支持循环翻页）
            WidgetPrefs.setPage(context, id, ACTION_PAGE_NEXT.equals(action) ? cur + 1 : cur - 1);
            WidgetSync.enqueueUpdate(context, new int[]{id}, null);
        }
    }
}
