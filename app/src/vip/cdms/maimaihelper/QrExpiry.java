package vip.cdms.maimaihelper;

import android.content.Context;
import android.content.Intent;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 二维码到期的统一处理：界面、缓存、桌面组件、服务端一起收尾。
 * 幂等：时间戳清零后再调用不会重复发请求。
 */
final class QrExpiry {

    static final String ACTION_EXPIRED = "vip.cdms.maimaihelper.QR_EXPIRED";

    private QrExpiry() {
    }

    static boolean isExpired(Context context) {
        int ttl = AutoRefresh.ttl(context);
        long updated = WidgetStore.lastUpdatedMillis(context);
        return ttl > 0 && updated > 0
                && System.currentTimeMillis() - updated >= ttl * 1000L;
    }

    /** 到期：清缓存、清桌面、通知界面、并让服务端作废旧码（多入口调用保持幂等）。 */
    static void expire(Context context) {
        synchronized (QrExpiry.class) {
            doExpire(context, false);
        }
    }

    /** 广播里用：同步把作废请求发完，避免进程随后被杀导致请求没发出去。 */
    static void expireAndWait(Context context) {
        synchronized (QrExpiry.class) {
            doExpire(context, true);
        }
    }

    private static void doExpire(Context context, boolean waitDiscard) {
        if (!isExpired(context)) {
            return;
        }
        WidgetStore.clearLast(context);
        WidgetStore.markCleared(context);
        WidgetStore.setExpired(context, true);
        try {
            QrWidgetProvider.hideExpired(context);
        } catch (Throwable ignored) {
        }
        Intent intent = new Intent(ACTION_EXPIRED);
        intent.setPackage(context.getPackageName());
        context.sendBroadcast(intent);
        if (waitDiscard) {
            discardNow(context);
        } else {
            discard(context);
        }
    }

    /**
     * 只向服务器发一次请求，读完丢弃：让服务端轮换 / 作废这张码。
     * 不写缓存、不更新时间戳、不碰界面。
     */
    static void discard(final Context context) {
        if (!configuredForDiscard(context)) {
            return;
        }
        new Thread(() -> discardNow(context), "qr-discard").start();
    }

    /** 同步版本：读完丢弃，供 goAsync 的广播使用。 */
    static void discardNow(final Context context) {
        if (!configuredForDiscard(context)) {
            return;
        }
        final String base = WidgetStore.prefs(context)
                .getString(WidgetStore.KEY_URL, "").trim();
        final String token = WidgetStore.prefs(context)
                .getString(WidgetStore.KEY_TOKEN, "").trim();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(base + "?token=" + token).openConnection();
            // 广播里同步执行，整体要控制在 10 秒内
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "MaimaiHelper-Android/" + BuildInfo.VERSION_NAME);
            conn.setRequestProperty("Connection", "close");
            if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                InputStream in = conn.getInputStream();
                try {
                    byte[] buffer = new byte[4096];
                    while (in.read(buffer) != -1) {
                        // 丢弃
                    }
                } finally {
                    try {
                        in.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static boolean configuredForDiscard(Context context) {
        if (WidgetStore.testMode(context)) {
            return false;
        }
        String base = WidgetStore.prefs(context).getString(WidgetStore.KEY_URL, "").trim();
        return !base.isEmpty();
    }
}
