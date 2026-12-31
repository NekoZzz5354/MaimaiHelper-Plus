package vip.cdms.maimaihelper;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

/**
 * 桌面小组件基类：点一下在原地重新取二维码，不打开应用。
 * 未配置服务端时，点一下直接进应用的连接设置。
 * 实际取图放在 JobService 里做，避免广播超时。
 */
public abstract class QrWidgetProvider extends AppWidgetProvider {

    static final String ACTION_REFRESH = "vip.cdms.maimaihelper.WIDGET_REFRESH";
    /** 后台取到新码后发给前台界面的通知（仅在应用内传递）。 */
    static final String ACTION_QR_UPDATED = "vip.cdms.maimaihelper.QR_UPDATED";

    /** 远端位图最长边：RemoteViews 单次事务约 1MB，380px 的 ARGB 约 577KB。 */
    private static final int MAX_SIDE = 380;

    protected abstract int layoutId();

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        // 先用缓存图顶上，桌面重启/换主题后不会白一下
        Bitmap cached = WidgetStore.loadLast(context, MAX_SIDE);
        boolean configured = WidgetStore.configured(context);
        for (int id : appWidgetIds) {
            manager.updateAppWidget(id,
                    build(context, id, cached, cached == null && configured, false));
        }
        if (configured) {
            requestFetch(context);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || !ACTION_REFRESH.equals(intent.getAction())) {
            return;
        }
        int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return;
        }
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        // 点击后先用旧图撑住，底部显示「正在获取…」，避免闪一下空白
        manager.updateAppWidget(id,
                build(context, id, WidgetStore.loadLast(context, MAX_SIDE), true, false));
        requestFetch(context);
    }

    void requestFetch(Context context) {
        // 所有组件共用同一个任务：只发一次请求，回来时统一刷新全部实例
        QrWidgetJobService.enqueue(context);
    }

    /** 生成一张 RemoteViews；bitmap 为空时按状态显示占位。 */
    RemoteViews build(Context context, int widgetId, Bitmap bitmap,
                      boolean loading, boolean failed) {
        RemoteViews views = new RemoteViews(context.getPackageName(), layoutId());
        render(context, views, widgetId, getClass().getName(), bitmap, loading, failed, false);
        return views;
    }

    /**
     * 统一的状态渲染：图片 / 转圈 / 图标 + 文案 / 底部状态行 / 点击行为。
     * build 与 publish 共用，保证两条链路一致。
     */
    static void render(Context context, RemoteViews views, int widgetId, String providerClass,
                       Bitmap bitmap, boolean loading, boolean failed, boolean expired) {
        boolean configured = WidgetStore.configured(context);
        boolean hasImage = bitmap != null;

        views.setViewVisibility(R.id.widget_image, hasImage ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_state, hasImage ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.widget_progress,
                (!hasImage && loading) ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_state_icon,
                (!hasImage && !loading) ? View.VISIBLE : View.GONE);

        if (hasImage) {
            views.setImageViewBitmap(R.id.widget_image, bitmap);
        } else {
            int text = loading ? R.string.widget_refreshing
                    : (!configured ? R.string.widget_unconfigured
                    : (expired ? R.string.widget_expired
                    : (failed ? R.string.widget_failed : R.string.widget_hint)));
            views.setTextViewText(R.id.widget_hint, context.getString(text));
        }
        views.setTextViewText(R.id.widget_footer,
                footerText(context, hasImage, loading, failed, configured, expired));

        Intent click;
        if (!configured) {
            click = new Intent(context, MainActivity.class);
            click.putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true);
            click.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        } else {
            click = new Intent(context, resolve(providerClass));
            click.setAction(ACTION_REFRESH);
            click.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pending = configured
                ? PendingIntent.getBroadcast(context, widgetId, click, flags)
                : PendingIntent.getActivity(context, widgetId, click, flags);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
    }

    private static String footerText(Context context, boolean hasImage, boolean loading,
                                     boolean failed, boolean configured, boolean expired) {
        if (loading) {
            return context.getString(R.string.widget_refreshing);
        }
        if (!configured) {
            return context.getString(R.string.widget_footer_setup);
        }
        if (expired) {
            return context.getString(R.string.widget_expired);
        }
        if (failed) {
            // 有旧图时也提示失败，但图继续留着，别让桌面空掉
            return context.getString(R.string.widget_footer_retry);
        }
        if (hasImage) {
            String time = WidgetStore.updatedLabel(context);
            return time.isEmpty()
                    ? context.getString(R.string.widget_footer)
                    : context.getString(R.string.widget_footer_updated, time);
        }
        return context.getString(R.string.widget_footer);
    }

    private static Class<?> resolve(String providerClass) {
        try {
            return Class.forName(providerClass);
        } catch (Throwable t) {
            return QrWidgetSmall.class;
        }
    }

    /** 刷新两种尺寸的全部组件，保证桌面上每一块显示的是同一张码。 */
    static void publishAll(Context context, Bitmap bitmap, boolean failed) {
        publishAll(context, bitmap, failed, false);
    }

    static void publishAll(Context context, Bitmap bitmap, boolean failed, boolean expired) {
        // RemoteViews 单次事务约 1MB，统一缩到 380 再下发
        Bitmap scaled = bitmap == null ? null : scaleTo(bitmap, MAX_SIDE);
        publishTo(context, QrWidgetSmall.class.getName(), R.layout.widget_qr_small, scaled, failed, expired);
        publishTo(context, QrWidgetLarge.class.getName(), R.layout.widget_qr_large, scaled, failed, expired);
    }

    /** 二维码到期：桌面组件也只留「已失效」，不再展示旧码。 */
    static void hideExpired(Context context) {
        publishAll(context, null, false, true);
    }

    /** 更新指定 Provider 的全部实例。 */
    private static void publishTo(Context context, String providerClass, int layoutId,
                                  Bitmap bitmap, boolean failed, boolean expired) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, providerClass);
        int[] ids = manager.getAppWidgetIds(component);
        if (ids == null || ids.length == 0) {
            return;
        }
        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(), layoutId);
            render(context, views, id, providerClass, bitmap, false, failed, expired);
            manager.updateAppWidget(id, views);
        }
    }

    /**
     * 应用内取到图后顺手推给小组件：桌面上的码跟应用保持一致，
     * 不用等用户再点一次小组件。
     */
    static void pushBitmap(Context context, Bitmap src) {
        if (src == null) {
            return;
        }
        WidgetStore.saveLast(context, src);
        WidgetStore.markUpdated(context);
        publishAll(context, src, false);
    }

    private static Bitmap scaleTo(Bitmap src, int maxSide) {
        try {
            int side = Math.max(src.getWidth(), src.getHeight());
            if (side <= maxSide) {
                return src;
            }
            float k = maxSide / (float) side;
            return Bitmap.createScaledBitmap(src,
                    Math.max(1, Math.round(src.getWidth() * k)),
                    Math.max(1, Math.round(src.getHeight() * k)), true);
        } catch (Throwable t) {
            return null;
        }
    }
}
