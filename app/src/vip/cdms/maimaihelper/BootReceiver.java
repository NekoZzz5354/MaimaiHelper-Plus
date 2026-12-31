package vip.cdms.maimaihelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机后把「定时获取」的闹钟补回来（系统重启会清空所有闹钟）。 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))) {
            // 关闭保活时才依赖闹钟；开启时由前台服务继续计时
            AutoRefresh.scheduleExpiry(context);
            if (KeepAliveService.active(context)) {
                KeepAliveService.sync(context);
            } else {
                AutoRefresh.apply(context);
            }
        }
    }
}
