package com.cleanweather.app.widget;

import com.cleanweather.app.data.City;
import com.cleanweather.app.data.CityStore;
import com.cleanweather.app.data.WeatherApi;
import com.cleanweather.app.data.WeatherData;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 小组件数据管线：单后台线程串行执行 —— 读缓存 → 缓存过期则拉取 → 渲染。
 * 与 App 共用 CityStore 缓存，保证桌面与应用内数据一致。
 */
public final class WidgetSync {

    private static final long STALE_MS = 30 * 60_000L;   // 缓存超过 30 分钟视为过期
    private static final long FETCH_DEDUP_MS = 30_000L;  // 30 秒内不重复发起网络请求
    private static final ExecutorService EXE = Executors.newSingleThreadExecutor();
    private static volatile long lastFetchOk = 0L;

    private WidgetSync() {
    }

    /** 系统更新 / 翻页 / 尺寸变化时调用（result 可为 null） */
    public static void enqueueUpdate(Context ctx, int[] ids, BroadcastReceiver.PendingResult result) {
        if (ids == null || ids.length == 0) {
            if (result != null) result.finish();
            return;
        }
        final Context app = ctx.getApplicationContext();
        final int[] copy = ids.clone();
        EXE.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    sync(app, copy, true);
                } finally {
                    if (result != null) result.finish();
                }
            }
        });
    }

    /** App 内天气刷新成功后调用：立即用最新缓存刷新全部小组件 */
    public static void updateAllFromApp(Context ctx) {
        final Context app = ctx.getApplicationContext();
        EXE.execute(new Runnable() {
            @Override
            public void run() {
                sync(app, allWidgetIds(app), false);
            }
        });
    }

    private static int[] allWidgetIds(Context ctx) {
        AppWidgetManager am = AppWidgetManager.getInstance(ctx);
        int[] all = new int[0];
        all = concat(all, am.getAppWidgetIds(new ComponentName(ctx, SmallWidgetProvider.class)));
        all = concat(all, am.getAppWidgetIds(new ComponentName(ctx, HourlyWidgetProvider.class)));
        all = concat(all, am.getAppWidgetIds(new ComponentName(ctx, RainWidgetProvider.class)));
        all = concat(all, am.getAppWidgetIds(new ComponentName(ctx, TrendWidgetProvider.class)));
        return all;
    }

    private static int[] concat(int[] a, int[] b) {
        if (b == null || b.length == 0) return a;
        int[] out = new int[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static void sync(Context ctx, int[] ids, boolean mayFetch) {
        if (ids == null || ids.length == 0) return;
        AppWidgetManager am = AppWidgetManager.getInstance(ctx);
        CityStore store = new CityStore(ctx);
        City city = resolveCity(store);

        // 1. 先用离线缓存渲染（秒出，不依赖网络）
        WeatherData data = null;
        String body = store.loadWeatherCache(city.id);
        if (body != null) {
            try {
                data = WeatherData.parse(body);
            } catch (Exception ignore) {
            }
        }

        // 2. 缓存缺失或过期时后台拉取新数据（失败则继续用旧缓存）
        long lastUpdate = store.getLastUpdateTime();
        boolean stale = data == null || lastUpdate <= 0
                || System.currentTimeMillis() - lastUpdate > STALE_MS;
        if (mayFetch && stale && System.currentTimeMillis() - lastFetchOk > FETCH_DEDUP_MS) {
            try {
                String freshBody = WeatherApi.fetchOverviewBody(city.lat, city.lon);
                WeatherData fresh = WeatherData.parse(freshBody);
                if (fresh != null) {
                    store.saveWeatherCache(city.id, freshBody);
                    store.setLastUpdateTime(System.currentTimeMillis());
                    data = fresh;
                    lastFetchOk = System.currentTimeMillis();
                }
            } catch (Exception ignore) {
            }
        }

        // 3. 逐个渲染（按各自 Provider 分发）
        for (int id : ids) {
            try {
                WidgetRenderer.render(ctx, am, id, data, city);
            } catch (Exception ignore) {
            }
        }
    }

    /** 小组件显示"当前选中城市"，与 App 主页保持一致；从未打开过 App 时兜底北京 */
    private static City resolveCity(CityStore store) {
        String sel = store.getSelectedCityId();
        List<City> all = store.loadCities();
        for (City c : all) {
            if (c.id.equals(sel)) return c;
        }
        if (!all.isEmpty()) return all.get(0);
        City def = new City();
        def.name = "北京市";
        def.lat = 39.9042;
        def.lon = 116.4074;
        return def;
    }
}
