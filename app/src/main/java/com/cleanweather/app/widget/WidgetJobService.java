package com.cleanweather.app.widget;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * 小组件定时刷新任务：由 JobScheduler 按用户设置的周期唤醒（见 WidgetSync.scheduleRefresh）。
 * 具体同步在 WidgetSync 的后台单线程完成，结束后回调 jobFinished 收尾。
 */
public class WidgetJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        WidgetSync.enqueueFromJob(this, this, params);
        return true; // 工作已移交后台线程，完成时回调 jobFinished
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false; // 单次同步被系统中断时不重试，等下个周期
    }
}
