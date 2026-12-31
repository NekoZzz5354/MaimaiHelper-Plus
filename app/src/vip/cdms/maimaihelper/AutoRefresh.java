package vip.cdms.maimaihelper;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 「定时获取」与「二维码有效期」两项设置的读写 + 后台闹钟排程。
 * 前台由 MainActivity 用 Handler 精确计时；退到后台后交给 AlarmManager，
 * 到点由 {@link AutoRefreshReceiver} 拉一次码再排下一次。
 */
final class AutoRefresh {

    static final String KEY_SECONDS = "auto_refresh_seconds";
    static final String KEY_TTL = "qr_ttl_seconds";
    /** 下一次自动刷新的时间戳（毫秒），用于主界面倒计时。 */
    static final String KEY_NEXT_AT = "next_refresh_at";
    /** 本次使用是否已取过第一张码：未取过不启动定时，也不显示倒计时。 */
    static final String KEY_ARMED = "auto_armed";

    /** 定时任务到点（仅应用内使用）。 */
    static final String ACTION_TICK = "vip.cdms.maimaihelper.AUTO_TICK";

    private static final int REQUEST = 5001;
    private static final int REQUEST_EXPIRY = 5002;

    private AutoRefresh() {
    }

    /** 自动刷新间隔（秒），0 表示关闭。 */
    static int seconds(Context context) {
        try {
            return Math.max(0, WidgetStore.prefs(context).getInt(KEY_SECONDS, 0));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 二维码有效期（秒），0 表示不显示倒计时；上限 300。 */
    static int ttl(Context context) {
        try {
            return Math.max(0, Math.min(300, WidgetStore.prefs(context).getInt(KEY_TTL, 0)));
        } catch (Throwable t) {
            return 0;
        }
    }

    static boolean isArmed(Context context) {
        try {
            return WidgetStore.prefs(context).getBoolean(KEY_ARMED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    static void arm(Context context) {
        WidgetStore.prefs(context).edit().putBoolean(KEY_ARMED, true).apply();
    }

    static void disarm(Context context) {
        WidgetStore.prefs(context).edit()
                .putBoolean(KEY_ARMED, false)
                .putLong(KEY_NEXT_AT, 0L)
                .apply();
    }

    static long nextAt(Context context) {
        try {
            return WidgetStore.prefs(context).getLong(KEY_NEXT_AT, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    static void setNextAt(Context context, long at) {
        WidgetStore.prefs(context).edit().putLong(KEY_NEXT_AT, at).apply();
    }

    /** 记录「从现在起 N 秒后」会再取一次；0 表示关闭。 */
    static void markNext(Context context, int seconds) {
        setNextAt(context, seconds > 0
                ? System.currentTimeMillis() + seconds * 1000L : 0L);
    }

    /** 按当前设置排下一次闹钟；关闭时撤销。 */
    static void apply(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        PendingIntent pending = pending(context);
        int seconds = seconds(context);
        if (seconds <= 0) {
            am.cancel(pending);
            return;
        }
        long now = System.currentTimeMillis();
        long at = nextAt(context);
        if (at <= now) {
            at = now + seconds * 1000L;
            setNextAt(context, at);
        }
        try {
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                // 用户授予「闹钟和提醒」时用精确闹钟，后台也能准点
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pending);
            }
        } catch (Throwable t) {
            try {
                am.set(AlarmManager.RTC_WAKEUP, at, pending);
            } catch (Throwable ignored) {
            }
        }
    }

    static void cancel(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            am.cancel(pending(context));
        }
    }

    /**
     * 给当前这张码排一个到期闹钟：即使应用被划掉、保活没开，
     * 到点也能清缓存并把桌面组件切成「已失效」。
     */
    static void scheduleExpiry(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        PendingIntent pending = expiryPending(context);
        am.cancel(pending);
        int ttl = ttl(context);
        long updated = WidgetStore.lastUpdatedMillis(context);
        if (ttl <= 0 || updated <= 0) {
            return;
        }
        long at = updated + ttl * 1000L;
        if (at <= System.currentTimeMillis()) {
            at = System.currentTimeMillis() + 500L;
        }
        try {
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, at, pending);
            }
        } catch (Throwable t) {
            try {
                am.set(AlarmManager.RTC_WAKEUP, at, pending);
            } catch (Throwable ignored) {
            }
        }
    }

    private static PendingIntent expiryPending(Context context) {
        Intent intent = new Intent(context, QrExpiryReceiver.class);
        intent.setAction("vip.cdms.maimaihelper.EXPIRY_ALARM");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQUEST_EXPIRY, intent, flags);
    }

    private static PendingIntent pending(Context context) {
        Intent intent = new Intent(context, AutoRefreshReceiver.class);
        intent.setAction(ACTION_TICK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQUEST, intent, flags);
    }
}
