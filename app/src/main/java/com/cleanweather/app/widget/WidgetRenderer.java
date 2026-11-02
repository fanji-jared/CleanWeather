package com.cleanweather.app.widget;

import com.cleanweather.app.HourlyDetailActivity;
import com.cleanweather.app.MainActivity;
import com.cleanweather.app.R;
import com.cleanweather.app.data.City;
import com.cleanweather.app.data.WeatherData;
import com.cleanweather.app.ui.IconMapper;
import com.cleanweather.app.util.FormatUtil;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 小组件渲染器：把 WeatherData 渲染成 4 种 RemoteViews。
 * RemoteViews 不支持自定义 View 与横向滚动，因此：
 *  - 温度曲线用 Canvas 画成 Bitmap 塞进 ImageView；
 *  - 天气图标栅格化为 Bitmap（避免在第三方桌面进程里膨胀矢量图，兼容 VIVO 原子组件等）；
 *  - 逐时组件的"向左滑动"以 ‹ › 点击翻页实现。
 */
public final class WidgetRenderer {

    /** 逐时组件每页显示的小时数（与底部图标列数一致） */
    private static final int PAGE_SIZE = 5;

    private WidgetRenderer() {
    }

    /** 按组件所属 Provider 分发渲染 */
    public static void render(Context ctx, AppWidgetManager am, int appWidgetId,
                              WeatherData data, City city) {
        AppWidgetProviderInfo info = am.getAppWidgetInfo(appWidgetId);
        if (info == null || info.provider == null) return;
        String cls = info.provider.getClassName();
        RemoteViews views;
        if (cls.endsWith("HourlyWidgetProvider")) {
            views = renderHourly(ctx, am, appWidgetId, info.provider, data, city);
        } else if (cls.endsWith("RainWidgetProvider")) {
            views = renderRain(ctx, appWidgetId, data, city);
        } else if (cls.endsWith("TrendWidgetProvider")) {
            views = renderTrend(ctx, am, appWidgetId, data, city);
        } else {
            views = renderSmall(ctx, appWidgetId, data, city);
        }
        if (views != null) {
            try {
                am.updateAppWidget(appWidgetId, views);
            } catch (Exception ignore) {
            }
        }
    }

    // ================= 简约组件 (2x2) =================

    private static RemoteViews renderSmall(Context ctx, int id, WeatherData data, City city) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_small);
        v.setTextViewText(R.id.w1City, city.name);
        if (data != null && data.current != null) {
            WeatherData.Current cur = data.current;
            v.setTextViewText(R.id.w1Temp, FormatUtil.tempWithUnit(cur.temp));
            v.setTextViewText(R.id.w1Desc, condChar(cur.icon) + aqiSuffix(cur.aqi));
            setIcon(ctx, v, R.id.w1Icon, cur.icon, dp(ctx, 40));
            String hiLo = "--° / --°";
            if (!data.days.isEmpty() && data.days.get(0).daily != null) {
                WeatherData.Daily d0 = data.days.get(0).daily;
                hiLo = FormatUtil.temp(d0.tempHi) + "° / " + FormatUtil.temp(d0.tempLo) + "°";
            }
            v.setTextViewText(R.id.w1HiLo, hiLo);
        } else {
            v.setTextViewText(R.id.w1Desc, ctx.getString(R.string.widget_no_data));
        }
        if (WidgetPrefs.isClickable(ctx, id)) {
            v.setOnClickPendingIntent(R.id.widgetRoot, mainPi(ctx));
        }
        return v;
    }

    // ================= 逐时预报组件 (4x3) =================

    private static RemoteViews renderHourly(Context ctx, AppWidgetManager am, int id,
                                            ComponentName provider, WeatherData data, City city) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_hourly);
        v.setTextViewText(R.id.w2City, city.name);

        // ---- 翻页状态：取模归一化（支持循环翻页）----
        List<WeatherData.Hour> hours = nextHours(data, 24);
        int maxPages = Math.max(1, (hours.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int raw = WidgetPrefs.getPage(ctx, id);
        int page = ((raw % maxPages) + maxPages) % maxPages;
        WidgetPrefs.setPage(ctx, id, page);
        v.setTextViewText(R.id.w2Page, (page + 1) + "/" + maxPages);

        // ---- 顶部：温度℃ + 一字天气 + 空气等级 ----
        if (data != null && data.current != null) {
            WeatherData.Current cur = data.current;
            v.setTextViewText(R.id.w2Temp, FormatUtil.tempWithUnit(cur.temp));
            v.setTextViewText(R.id.w2Cond, condChar(cur.icon));
            if (Double.isNaN(cur.aqi)) {
                v.setTextViewText(R.id.w2Aqi, "");
            } else {
                v.setTextViewText(R.id.w2Aqi, "空气" + aqiWord(cur.aqi));
                v.setTextColor(R.id.w2Aqi, aqiColor(cur.aqi));
            }
        }

        // ---- 当前页的小时数据 ----
        int from = page * PAGE_SIZE;
        int to = Math.min(from + PAGE_SIZE, hours.size());
        List<WeatherData.Hour> pageHours = from < to
                ? new ArrayList<>(hours.subList(from, to)) : new ArrayList<WeatherData.Hour>();

        // ---- 中部曲线（与底部图标列一一对应）+ 底部形象图标/时间 ----
        int[] iconIds = {R.id.w2Icon0, R.id.w2Icon1, R.id.w2Icon2, R.id.w2Icon3, R.id.w2Icon4};
        int[] timeIds = {R.id.w2Time0, R.id.w2Time1, R.id.w2Time2, R.id.w2Time3, R.id.w2Time4};
        int iconPx = dp(ctx, 20);
        String nowText = ctx.getString(R.string.widget_now);
        for (int i = 0; i < PAGE_SIZE; i++) {
            if (i < pageHours.size()) {
                WeatherData.Hour h = pageHours.get(i);
                setIcon(ctx, v, iconIds[i], h.icon, iconPx);
                v.setTextViewText(timeIds[i], page == 0 && i == 0 ? nowText : formatHour(h.valid));
                v.setViewVisibility(iconIds[i], View.VISIBLE);
                v.setViewVisibility(timeIds[i], View.VISIBLE);
            } else {
                v.setViewVisibility(iconIds[i], View.INVISIBLE);
                v.setViewVisibility(timeIds[i], View.INVISIBLE);
            }
        }

        Bundle opts = am.getAppWidgetOptions(id);
        int wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250);
        int hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180);
        int wPx = Math.max(60, (int) ((Math.max(wDp, 220) - 24) * density(ctx)));
        int hPx = Math.max(30, (int) ((Math.max(hDp, 110) - 104) * density(ctx)));
        v.setImageViewBitmap(R.id.w2Chart,
                renderCurve(ctx, pageHours, wPx, hPx, page == 0, 1, false));

        // ---- 点击行为：顶部打开主页；曲线进入逐小时详情；‹ › 翻页 ----
        if (WidgetPrefs.isClickable(ctx, id)) {
            PendingIntent main = mainPi(ctx);
            v.setOnClickPendingIntent(R.id.widgetRoot, main);
            v.setOnClickPendingIntent(R.id.w2Temp, main);
            v.setOnClickPendingIntent(R.id.w2Cond, main);
            v.setOnClickPendingIntent(R.id.w2Aqi, main);
            v.setOnClickPendingIntent(R.id.w2City, main);
            v.setOnClickPendingIntent(R.id.w2Chart, hourlyPi(ctx, city));
        }
        // 翻页按钮不受"点击进入应用"开关影响，始终保留
        v.setOnClickPendingIntent(R.id.w2Prev, pagePi(ctx, provider, id, false));
        v.setOnClickPendingIntent(R.id.w2Next, pagePi(ctx, provider, id, true));
        return v;
    }

    // ================= 降水提醒组件 (4x2) =================

    private static RemoteViews renderRain(Context ctx, int id, WeatherData data, City city) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_rain);
        v.setTextViewText(R.id.w3City, city.name);
        v.setTextViewText(R.id.w3Summary, rainSummary(ctx, data));

        List<WeatherData.Hour> hours = nextHours(data, 6);
        int[] iconIds = {R.id.w3Icon0, R.id.w3Icon1, R.id.w3Icon2,
                R.id.w3Icon3, R.id.w3Icon4, R.id.w3Icon5};
        int[] popIds = {R.id.w3Pop0, R.id.w3Pop1, R.id.w3Pop2,
                R.id.w3Pop3, R.id.w3Pop4, R.id.w3Pop5};
        int[] timeIds = {R.id.w3Time0, R.id.w3Time1, R.id.w3Time2,
                R.id.w3Time3, R.id.w3Time4, R.id.w3Time5};
        int iconPx = dp(ctx, 20);
        String nowText = ctx.getString(R.string.widget_now);
        for (int i = 0; i < 6; i++) {
            if (i < hours.size()) {
                WeatherData.Hour h = hours.get(i);
                setIcon(ctx, v, iconIds[i], h.icon, iconPx);
                boolean wet = !Double.isNaN(h.precip) && h.precip > 0;
                v.setTextViewText(popIds[i], wet ? FormatUtil.percent(h.precip) : "--");
                v.setTextColor(popIds[i], wet ? 0xFF9CD2F0 : 0x80FFFFFF);
                v.setTextViewText(timeIds[i], i == 0 ? nowText : formatHour(h.valid));
                v.setViewVisibility(iconIds[i], View.VISIBLE);
                v.setViewVisibility(popIds[i], View.VISIBLE);
                v.setViewVisibility(timeIds[i], View.VISIBLE);
            } else {
                v.setViewVisibility(iconIds[i], View.INVISIBLE);
                v.setViewVisibility(popIds[i], View.INVISIBLE);
                v.setViewVisibility(timeIds[i], View.INVISIBLE);
            }
        }
        if (WidgetPrefs.isClickable(ctx, id)) {
            v.setOnClickPendingIntent(R.id.widgetRoot, mainPi(ctx));
        }
        return v;
    }

    /** 降水摘要：分钟级降水预告优先，缺失时扫描逐小时降水概率 */
    private static String rainSummary(Context ctx, WeatherData data) {
        if (data == null) return ctx.getString(R.string.widget_no_data);
        if (data.nowcast != null) {
            String s = data.nowcast.summary != null && !data.nowcast.summary.isEmpty()
                    ? data.nowcast.summary : data.nowcast.shortSummary;
            if (s != null && !s.isEmpty()) return s;
        }
        List<WeatherData.Hour> hours = nextHours(data, 12);
        WeatherData.Hour firstWet = null;
        double maxPop = 0;
        for (WeatherData.Hour h : hours) {
            if (!Double.isNaN(h.precip)) {
                if (firstWet == null && h.precip >= 30) firstWet = h;
                maxPop = Math.max(maxPop, h.precip);
            }
        }
        if (firstWet != null) {
            return "预计 " + formatHour(firstWet.valid) + " 左右可能下雨（概率 "
                    + FormatUtil.percent(firstWet.precip) + "）";
        }
        if (maxPop > 0) return ctx.getString(R.string.widget_low_precip_12h);
        if (!hours.isEmpty()) return ctx.getString(R.string.widget_no_precip_12h);
        return ctx.getString(R.string.widget_no_data);
    }

    // ================= 温度趋势组件 (4x2) =================

    private static RemoteViews renderTrend(Context ctx, AppWidgetManager am, int id,
                                           WeatherData data, City city) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget_trend);
        v.setTextViewText(R.id.w4City, city.name);
        if (data != null && !data.days.isEmpty() && data.days.get(0).daily != null) {
            WeatherData.Daily d0 = data.days.get(0).daily;
            v.setTextViewText(R.id.w4HiLo,
                    FormatUtil.temp(d0.tempHi) + "° / " + FormatUtil.temp(d0.tempLo) + "°");
        }

        List<WeatherData.Hour> hours = nextHours(data, 24);
        Bundle opts = am.getAppWidgetOptions(id);
        int wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250);
        int hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110);
        int wPx = Math.max(60, (int) ((Math.max(wDp, 220) - 24) * density(ctx)));
        int hPx = Math.max(30, (int) ((Math.max(hDp, 110) - 68) * density(ctx)));
        v.setImageViewBitmap(R.id.w4Chart,
                renderCurve(ctx, hours, wPx, hPx, true, 4, true));

        if (WidgetPrefs.isClickable(ctx, id)) {
            v.setOnClickPendingIntent(R.id.widgetRoot, mainPi(ctx));
            v.setOnClickPendingIntent(R.id.w4Chart, hourlyPi(ctx, city));
        }
        return v;
    }

    // ================= 温度曲线 Bitmap =================

    /**
     * 温度曲线：白色平滑贝塞尔曲线 + 渐变填充 + 温度标签 + "现在"虚线基线。
     *
     * @param nowLine   是否画"现在"基线（首页第一个点即当前时刻）
     * @param labelEvery 每 n 个点画一次标签（1 = 每点都画）
     * @param hiLo      是否高亮最高/最低点标签（24 小时趋势用）
     */
    private static Bitmap renderCurve(Context ctx, List<WeatherData.Hour> hours,
                                      int wPx, int hPx, boolean nowLine,
                                      int labelEvery, boolean hiLo) {
        if (wPx <= 0) wPx = 500;
        if (hPx <= 0) hPx = 100;
        Bitmap bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        float d = density(ctx);

        // 收集温度有效的小时点（保持索引对齐图标列）
        List<Integer> idx = new ArrayList<>();
        List<Double> temps = new ArrayList<>();
        if (hours != null) {
            for (int i = 0; i < hours.size(); i++) {
                double t = hours.get(i).temp;
                if (!Double.isNaN(t) && !Double.isInfinite(t)) {
                    idx.add(i);
                    temps.add(t);
                }
            }
        }
        if (temps.size() < 2) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0x80FFFFFF);
            p.setTextSize(11 * d);
            p.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(ctx.getString(R.string.widget_no_data),
                    wPx / 2f, hPx / 2f + 4 * d, p);
            return bmp;
        }

        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (double t : temps) {
            min = Math.min(min, t);
            max = Math.max(max, t);
        }
        if (max - min < 2) {
            double mid = (max + min) / 2;
            max = mid + 1;
            min = mid - 1;
        }

        int n = hours.size();
        float colW = wPx / (float) n;
        float padTop = 15 * d, padBottom = 5 * d;
        float chartH = hPx - padTop - padBottom;

        float[] xs = new float[temps.size()], ys = new float[temps.size()];
        for (int k = 0; k < temps.size(); k++) {
            xs[k] = colW * (idx.get(k) + 0.5f);
            ys[k] = padTop + (float) ((max - temps.get(k)) / (max - min)) * chartH;
        }

        // 1. "现在"虚线基线
        if (nowLine) {
            Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
            dash.setColor(0x99FFFFFF);
            dash.setStrokeWidth(1.2f * d);
            dash.setStyle(Paint.Style.STROKE);
            dash.setPathEffect(new DashPathEffect(new float[]{4 * d, 4 * d}, 0));
            canvas.drawLine(xs[0], 2 * d, xs[0], hPx - 2 * d, dash);
        }

        // 2. 平滑曲线（相邻点中点为锚的二次贝塞尔，与 App 内 MetricChartView 同款）
        Path curve = new Path();
        curve.moveTo(xs[0], ys[0]);
        for (int k = 0; k < xs.length - 1; k++) {
            float midX = (xs[k] + xs[k + 1]) / 2f;
            float midY = (ys[k] + ys[k + 1]) / 2f;
            curve.quadTo(xs[k], ys[k], midX, midY);
        }
        curve.lineTo(xs[xs.length - 1], ys[ys.length - 1]);

        // 3. 曲线下渐变填充
        Path fill = new Path();
        fill.addPath(curve);
        fill.lineTo(xs[xs.length - 1], hPx);
        fill.lineTo(xs[0], hPx);
        fill.close();
        Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
        fp.setShader(new LinearGradient(0, padTop, 0, hPx,
                0x3DFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        canvas.drawPath(fill, fp);

        // 4. 曲线描边
        Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);
        cp.setColor(0xFFFFFFFF);
        cp.setStrokeWidth(2.2f * d);
        cp.setStyle(Paint.Style.STROKE);
        cp.setStrokeCap(Paint.Cap.ROUND);
        cp.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(curve, cp);

        // 5. 数据点
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(0xFFFFFFFF);
        for (int k = 0; k < xs.length; k++) {
            canvas.drawCircle(xs[k], ys[k], 2.2f * d, dot);
        }

        // 6. 温度标签（最高/最低点着色）
        int hiK = 0, loK = 0;
        for (int k = 0; k < temps.size(); k++) {
            if (temps.get(k) > temps.get(hiK)) hiK = k;
            if (temps.get(k) < temps.get(loK)) loK = k;
        }
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(10 * d);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        for (int k = 0; k < temps.size(); k++) {
            boolean isHi = hiLo && k == hiK;
            boolean isLo = hiLo && k == loK;
            boolean draw = k == 0 || k == temps.size() - 1 || isHi || isLo
                    || (labelEvery > 0 && idx.get(k) % labelEvery == 0);
            if (!draw) continue;
            tp.setColor(isHi ? 0xFFFFD54F : (isLo ? 0xFF4FC3F7 : 0xF2FFFFFF));
            float ly = Math.max(ys[k] - 8 * d, 9 * d);
            canvas.drawText(Math.round(temps.get(k)) + "°", xs[k], ly, tp);
        }
        return bmp;
    }

    // ================= 工具 =================

    /** 天气码 → 一字描述（雨 / 雾 / 晴 / 云 / 阴 / 雷 / 雪 / 冻 / 霾） */
    private static String condChar(int icon) {
        switch (icon) {
            case 1:
            case 29:
                return "晴";
            case 2:
            case 3:
            case 4:
            case 6:
            case 7:
            case 30:
                return "云";
            case 8:
            case 31:
            case 32:
                return "阴";
            case 5:
                return "霾";
            case 11:
                return "雾";
            case 12:
            case 13:
            case 14:
            case 18:
                return "雨";
            case 15:
            case 16:
            case 17:
                return "雷";
            case 19:
            case 20:
            case 21:
            case 22:
            case 23:
            case 24:
                return "雪";
            case 25:
            case 26:
                return "冻";
            default:
                return "云";
        }
    }

    /** AQI 三档：优 / 良 / 差 */
    private static String aqiWord(double aqi) {
        if (Double.isNaN(aqi)) return "--";
        if (aqi <= 50) return "优";
        if (aqi <= 100) return "良";
        return "差";
    }

    private static int aqiColor(double aqi) {
        if (Double.isNaN(aqi)) return 0xB3FFFFFF;
        if (aqi <= 50) return 0xFF9BE29B;
        if (aqi <= 100) return 0xFFFFD54F;
        return 0xFFFF8A80;
    }

    private static String aqiSuffix(double aqi) {
        if (Double.isNaN(aqi)) return "";
        return " · 空气" + aqiWord(aqi);
    }

    /** 从当前时刻起的未来 N 小时（含当前小时） */
    private static List<WeatherData.Hour> nextHours(WeatherData data, int count) {
        List<WeatherData.Hour> out = new ArrayList<>();
        if (data == null) return out;
        List<WeatherData.Hour> all = data.allHours();
        long now = System.currentTimeMillis();
        for (WeatherData.Hour h : all) {
            if (h.valid >= now - 3600_000L) out.add(h);
            if (out.size() >= count) break;
        }
        if (out.isEmpty() && !all.isEmpty()) {
            return new ArrayList<>(all.subList(0, Math.min(count, all.size())));
        }
        return out;
    }

    private static String formatHour(long millis) {
        if (millis <= 0) return "--:--";
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(millis));
    }

    /** 天气图标栅格化为 Bitmap（矢量图在第三方桌面进程膨胀存在兼容风险） */
    private static void setIcon(Context ctx, RemoteViews v, int viewId, int iconCode, int sizePx) {
        try {
            Drawable dr = ctx.getDrawable(IconMapper.iconRes(iconCode));
            if (dr == null) return;
            Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            dr.setBounds(0, 0, sizePx, sizePx);
            dr.draw(c);
            v.setImageViewBitmap(viewId, bmp);
        } catch (Exception ignore) {
        }
    }

    private static float density(Context ctx) {
        return ctx.getResources().getDisplayMetrics().density;
    }

    private static int dp(Context ctx, int value) {
        return (int) (value * density(ctx) + 0.5f);
    }

    private static int piFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    /** 打开主页 */
    private static PendingIntent mainPi(Context ctx) {
        Intent it = new Intent(ctx, MainActivity.class);
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(ctx, 1001, it, piFlags());
    }

    /** 打开逐小时详情页（"相应界面"） */
    private static PendingIntent hourlyPi(Context ctx, City city) {
        Intent it = new Intent(ctx, HourlyDetailActivity.class);
        it.putExtra("city_name", city.name);
        it.putExtra("cache_id", city.id);
        it.putExtra("lat", city.lat);
        it.putExtra("lon", city.lon);
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(ctx, 1002, it, piFlags());
    }

    /** 翻页广播：带组件 id，交回所属 Provider 处理 */
    private static PendingIntent pagePi(Context ctx, ComponentName provider,
                                        int widgetId, boolean next) {
        Intent it = new Intent();
        it.setComponent(provider);
        it.setAction(next ? WeatherWidgetBase.ACTION_PAGE_NEXT : WeatherWidgetBase.ACTION_PAGE_PREV);
        it.putExtra(WeatherWidgetBase.EXTRA_WIDGET_ID, widgetId);
        return PendingIntent.getBroadcast(ctx, widgetId * 2 + (next ? 1 : 0), it, piFlags());
    }
}
