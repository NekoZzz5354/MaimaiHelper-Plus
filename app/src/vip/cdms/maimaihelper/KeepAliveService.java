package vip.cdms.maimaihelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * 前台保活服务：让「定时获取」与「有效期到期作废」在划掉后台后仍然有效。
 *
 * - 通知栏常驻一条低优先级通知（用户可在二维码设置里关闭）。
 * - 定时到点通过 {@link QrWidgetJobService} 取码，统一刷新缓存与桌面组件。
 * - 每秒检查一次有效期，到点由 {@link QrExpiry} 清理界面 / 缓存 / 桌面并作废旧码。
 */
public class KeepAliveService extends Service {

    static final String KEY_ENABLED = "keep_alive";
    private static final String CHANNEL_ID = "keep_alive_silent";
    private static final String LEGACY_CHANNEL_ID = "keep_alive";
    private static final int NOTIFICATION_ID = 6001;
    private static final long REAPPLY_INTERVAL_MS = 5 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private volatile boolean shizukuReapplying;
    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            if (!active(KeepAliveService.this)) {
                stopSelf();
                return;
            }
            QrWidgetJobService.enqueue(KeepAliveService.this);
            refreshNotification();
            scheduleAuto();
        }
    };
    private final Runnable ttlTick = new Runnable() {
        @Override
        public void run() {
            if (!active(KeepAliveService.this)) {
                stopSelf();
                return;
            }
            QrExpiry.expire(KeepAliveService.this);
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable reapplyTick = new Runnable() {
        @Override
        public void run() {
            if (!active(KeepAliveService.this)) {
                stopSelf();
                return;
            }
            reapplyShizuku();
            handler.postDelayed(this, REAPPLY_INTERVAL_MS);
        }
    };

    /** 用户是否开启后台保活（默认开启）。 */
    static boolean enabled(Context context) {
        try {
            return WidgetStore.prefs(context).getBoolean(KEY_ENABLED, true);
        } catch (Throwable t) {
            return true;
        }
    }

    static void setEnabled(Context context, boolean enabled) {
        WidgetStore.prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** Android 13+ 未授权通知时前台服务的通知不可见，不应让服务与唤醒锁在后台空转。 */
    static boolean canRun(Context context) {
        return Build.VERSION.SDK_INT < 33
                || context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 是否有需要后台执行的任务（定时获取 / 有效期）。 */
    static boolean hasTasks(Context context) {
        return AutoRefresh.isArmed(context)
                && (AutoRefresh.seconds(context) > 0 || AutoRefresh.ttl(context) > 0);
    }

    /**
     * 服务是否应该常驻。
     * 「后台保活通知」开关开启即常驻，不再依赖定时任务或 Shizuku；
     * 通知权限未授予时不启动，避免通知不可见却仍持有唤醒锁。
     */
    static boolean active(Context context) {
        if (!canRun(context)) {
            return false;
        }
        return enabled(context) || ShizukuKeepAlive.enabled(context);
    }

    /** 按当前设置启动 / 停止服务。 */
    static void sync(Context context) {
        boolean need = active(context);
        Intent intent = new Intent(context, KeepAliveService.class);
        try {
            if (need) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent);
                } else {
                    context.startService(intent);
                }
            } else {
                context.stopService(intent);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!active(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification());
        acquireWakeLock();
        handler.removeCallbacks(reapplyTick);
        reapplyTick.run();
        int seconds = AutoRefresh.seconds(this);
        int ttl = AutoRefresh.ttl(this);
        boolean tasks = AutoRefresh.isArmed(this) && (seconds > 0 || ttl > 0);
        scheduleAuto();
        handler.removeCallbacks(ttlTick);
        if (tasks && ttl > 0) {
            handler.postDelayed(ttlTick, 1000L);
        }
        return START_STICKY;
    }

    private void scheduleAuto() {
        handler.removeCallbacks(autoTick);
        int seconds = AutoRefresh.seconds(this);
        if (seconds > 0 && AutoRefresh.isArmed(this)) {
            long now = System.currentTimeMillis();
            long next = AutoRefresh.nextAt(this);
            if (next <= now) {
                // 没有待执行的计划才从现在起算，避免每次 start 都把倒计时清零
                next = now + seconds * 1000L;
                AutoRefresh.setNextAt(this, next);
            }
            handler.postDelayed(autoTick, Math.max(200L, next - now));
        } else {
            AutoRefresh.setNextAt(this, 0);
        }
    }

    /** 部分唤醒锁：屏幕熄灭后 CPU 仍能跑定时链，避免进程被当作闲置冻结。 */
    private void acquireWakeLock() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                            "maimaihelper:keepalive");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire();
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Shizuku 的 shell / root 会话可能被系统休眠，活跃分组也可能被改回常规。
     * 服务存活期间定期补一次白名单、活跃分组、后台运行与后台流量授权。
     */
    private void reapplyShizuku() {
        if (!ShizukuKeepAlive.enabled(this)) {
            return;
        }
        if (!ShizukuKeepAlive.available() || !ShizukuKeepAlive.granted()) {
            return;
        }
        if (shizukuReapplying) {
            return;
        }
        shizukuReapplying = true;
        try {
            new Thread(() -> {
                try {
                    ShizukuKeepAlive.apply(KeepAliveService.this);
                } catch (Throwable ignored) {
                } finally {
                    shizukuReapplying = false;
                }
            }, "shizuku-reapply").start();
        } catch (Throwable t) {
            shizukuReapplying = false;
        }
    }

    private void refreshNotification() {
        NotificationManager nm =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, flags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.ic_stat_qr)
                .setContentTitle(getString(R.string.notify_running))
                .setContentText(notificationDetail())
                .setContentIntent(pending)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setPriority(Notification.PRIORITY_MIN);
        return builder.build();
    }

    private String notificationDetail() {
        int seconds = AutoRefresh.seconds(this);
        int ttl = AutoRefresh.ttl(this);
        if (seconds > 0 && ttl > 0) {
            return getString(R.string.notify_detail_both, seconds, ttl);
        }
        if (seconds > 0) {
            return getString(R.string.notify_detail_auto, seconds);
        }
        if (ttl > 0) {
            return getString(R.string.notify_detail_ttl, ttl);
        }
        if (ShizukuKeepAlive.enabled(this)) {
            return getString(R.string.notify_detail_shizuku);
        }
        if (enabled(this)) {
            return getString(R.string.notify_detail_keepalive);
        }
        return getString(R.string.notify_detail_idle);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        // 旧渠道的重要性创建后不能再调低，换新渠道并删掉旧渠道，保证升级后通知也是最低优先级
        if (nm.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
            nm.deleteNotificationChannel(LEGACY_CHANNEL_ID);
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                getString(R.string.notify_channel_name), NotificationManager.IMPORTANCE_MIN);
        channel.setDescription(getString(R.string.notify_channel_desc));
        channel.setShowBadge(false);
        channel.enableVibration(false);
        channel.setSound(null, null);
        nm.createNotificationChannel(channel);
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 划掉最近任务后继续运行：重启服务把通知与计时接回来
        if (active(this)) {
            try {
                Intent restart = new Intent(getApplicationContext(), KeepAliveService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(restart);
                } else {
                    startService(restart);
                }
            } catch (Throwable ignored) {
            }
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(autoTick);
        handler.removeCallbacks(ttlTick);
        handler.removeCallbacks(reapplyTick);
        releaseWakeLock();
        /*
         * 只有「用户真的关了任务」才清零下次刷新时间。
         * 划卡重启（onTaskRemoved 会立刻拉起新实例）和系统回收后的 START_STICKY 重建
         * 也会走到这里——若无条件清零，scheduleAuto() 只能从「现在 + 间隔」重新起算，
         * 每次服务重启都把定时刷新往后推一轮，与「前后台切换不清零」的约定相悖。
         */
        if (!active(this)) {
            AutoRefresh.markNext(this, 0);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
