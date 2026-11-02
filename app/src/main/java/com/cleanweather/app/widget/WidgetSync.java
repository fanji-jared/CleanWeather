package com.cleanweather.app.widget;

import com.cleanweather.app.data.City;
import com.cleanweather.app.data.CityStore;
import com.cleanweather.app.data.WeatherApi;
import com.cleanweather.app.data.WeatherData;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 小组件数据管线：单后台线程串行执行 —— 读缓存 → 缓存过期则拉取 → 渲染。
 * 与 App 共用 CityStore 缓存，保证桌面与应用内数据一致。
 * 每个组件实例可有独立的数据来源城市（WidgetPrefs），按城市分组后各自走缓存/拉取。
 * 定时兜底刷新由 JobScheduler 按用户设置的周期触发（WidgetJobService）。
 */
public final class WidgetSync {

    private static final long STALE_MS = 30 * 60_000L;   // 缓存超过 30 分钟视为过期
    private static final long FETCH_DEDUP_MS = 30_000L;  // 同一城市 30 秒内不重复发起网络请求
    private static final int JOB_ID = 5101;              // 定时刷新任务 id
    private static final ExecutorService EXE = Executors.newSingleThreadExecutor();

    /** 每城市最近一次成功拉取的时间（仅 EXE 单线程读写，无需加锁） */
    private static final Map<String, Long> LAST_FETCH_OK = new HashMap<>();

    private WidgetSync() {
    }

    /** 系统更新 / 翻页 / 尺寸变化 / 参数修改时调用（result 可为 null） */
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

    /** JobScheduler 周期任务触发：刷新全部组件，完成后回调 JobService 收尾 */
    static void enqueueFromJob(Context ctx, final JobService service, final JobParameters params) {
        final Context app = ctx.getApplicationContext();
        EXE.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    sync(app, allWidgetIds(app), true);
                } finally {
                    service.jobFinished(params, false);
                }
            }
        });
    }

    /**
     * 按用户设置的周期注册定时刷新任务。
     * 周期变化时取消旧任务再按新周期注册；已存在同周期任务则不重复注册
     * （重复 schedule 会重置计时器，导致任务被无限推迟）。
     */
    public static void scheduleRefresh(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        long periodMs = Math.max(15, WidgetPrefs.getRefreshMinutes(ctx)) * 60_000L; // 系统下限 15 分钟
        JobInfo pending = findJob(js);
        if (pending != null && pending.getIntervalMillis() == periodMs) return;
        js.cancel(JOB_ID);
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, WidgetJobService.class))
                .setPeriodic(periodMs)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY) // 没网就不醒，弱网下不白耗电
                .setPersisted(true)                                // 重启后依然有效，无需开机广播
                .build();
        js.schedule(job);
    }

    private static JobInfo findJob(JobScheduler js) {
        // API 24 起可按 id 查询；更早系统无查询接口，返回 null 走"取消后重排"
        if (Build.VERSION.SDK_INT >= 24) return js.getPendingJob(JOB_ID);
        return null;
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

    /** 按数据来源城市把组件实例分组，每组各自走一遍「读缓存 → 过期拉取 → 渲染」 */
    private static void sync(Context ctx, int[] ids, boolean mayFetch) {
        if (ids == null || ids.length == 0) return;
        AppWidgetManager am = AppWidgetManager.getInstance(ctx);
        CityStore store = new CityStore(ctx);

        Map<String, City> cityById = new LinkedHashMap<>();
        Map<String, List<Integer>> idsByCity = new LinkedHashMap<>();
        for (int id : ids) {
            City c = resolveCityFor(ctx, store, id);
            List<Integer> list = idsByCity.get(c.id);
            if (list == null) {
                list = new ArrayList<>();
                idsByCity.put(c.id, list);
                cityById.put(c.id, c);
            }
            list.add(id);
        }
        for (Map.Entry<String, List<Integer>> e : idsByCity.entrySet()) {
            int[] group = new int[e.getValue().size()];
            for (int i = 0; i < group.length; i++) group[i] = e.getValue().get(i);
            syncCity(ctx, am, store, cityById.get(e.getKey()), group, mayFetch);
        }
    }

    private static void syncCity(Context ctx, AppWidgetManager am, CityStore store,
                                 City city, int[] ids, boolean mayFetch) {
        // 1. 先用该城市的离线缓存渲染（秒出，不依赖网络）
        WeatherData data = null;
        String body = store.loadWeatherCache(city.id);
        if (body != null) {
            try {
                data = WeatherData.parse(body);
            } catch (Exception ignore) {
            }
        }

        // 2. 该城市缓存缺失或过期时后台拉取新数据（失败则继续用旧缓存）
        long lastUpdate = store.getCacheTime(city.id);
        boolean stale = data == null || lastUpdate <= 0
                || System.currentTimeMillis() - lastUpdate > STALE_MS;
        Long lastOk = LAST_FETCH_OK.get(city.id);
        if (mayFetch && stale
                && (lastOk == null || System.currentTimeMillis() - lastOk > FETCH_DEDUP_MS)) {
            try {
                String freshBody = WeatherApi.fetchOverviewBody(city.lat, city.lon);
                WeatherData fresh = WeatherData.parse(freshBody);
                if (fresh != null) {
                    long now = System.currentTimeMillis();
                    store.saveWeatherCache(city.id, freshBody);
                    store.setCacheTime(city.id, now);
                    store.setLastUpdateTime(now);
                    data = fresh;
                    LAST_FETCH_OK.put(city.id, now);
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

    /** 组件实例的数据城市：设置了固定城市且该城市仍存在则用之，否则跟随应用当前城市 */
    private static City resolveCityFor(Context ctx, CityStore store, int widgetId) {
        String fixed = WidgetPrefs.getCityId(ctx, widgetId);
        if (fixed != null && !fixed.isEmpty()) {
            for (City c : store.loadCities()) {
                if (c.id.equals(fixed)) return c;
            }
        }
        return resolveCity(store);
    }

    /** 小组件显示"当前选中城市"，与 App 主页保持一致；从未打开过 App 时兜底北京 */
    public static City resolveCity(CityStore store) {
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
