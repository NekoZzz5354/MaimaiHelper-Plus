package vip.cdms.maimaihelper;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;

/**
 * 在后台取二维码并刷新小组件，避免 BroadcastReceiver 的 10 秒限制。
 *
 * 全应用只有一个任务 ID：桌面上放了几块组件、点哪一块、定时器到点，
 * 都汇到同一次请求里，回来后再统一刷新所有实例。
 * 这样既不会出现两块组件显示不同二维码，也不会一次点出好几条连接。
 */
public class QrWidgetJobService extends JobService {

    private static final int JOB_ID = 4100;
    /** 短时间内重复入队直接忽略（多块组件同时 update 时会连续调用）。 */
    private static final long ENQUEUE_GAP_MS = 700L;
    private static volatile long lastEnqueue;

    private Thread worker;

    static void enqueue(Context context) {
        long now = System.currentTimeMillis();
        if (now - lastEnqueue < ENQUEUE_GAP_MS) {
            return;
        }
        lastEnqueue = now;
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) {
            return;
        }
        JobInfo info = new JobInfo.Builder(JOB_ID,
                new ComponentName(context, QrWidgetJobService.class))
                .setOverrideDeadline(1000)
                .setMinimumLatency(0)
                .build();
        scheduler.schedule(info);
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        final Context context = getApplicationContext();
        if (!WidgetStore.configured(context)) {
            QrWidgetProvider.publishAll(context, null, false);
            return false;
        }
        worker = new Thread(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = WidgetStore.load(context, 1200);
            } catch (Throwable ignored) {
            }
            final boolean failed = bitmap == null;
            if (bitmap != null) {
                // 缓存 + 时间戳：前台与小组件都用它算「更新于 / 剩余有效期」
                WidgetStore.saveLast(context, bitmap);
                WidgetStore.markUpdated(context);
            } else {
                // 取图失败时保留上一张，只把底部切换成「重试」提示
                bitmap = WidgetStore.loadLast(context, 1200);
            }
            QrWidgetProvider.publishAll(context, bitmap, failed);
            Intent updated = new Intent(QrWidgetProvider.ACTION_QR_UPDATED);
            updated.setPackage(context.getPackageName());
            context.sendBroadcast(updated);
            jobFinished(params, false);
        }, "qr-fetch");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        return false;
    }
}
