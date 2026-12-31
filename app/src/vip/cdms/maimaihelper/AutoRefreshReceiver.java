package vip.cdms.maimaihelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 后台定时到点：交给 JobService 取码（广播里不能做网络），再排下一次。
 * 取完码会写缓存并刷新所有小组件，前台收到广播后同步界面。
 */
public class AutoRefreshReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (AutoRefresh.seconds(context) <= 0) {
            return;
        }
        QrWidgetJobService.enqueue(context);
        AutoRefresh.apply(context);
    }
}
