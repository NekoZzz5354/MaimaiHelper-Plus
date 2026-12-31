package vip.cdms.maimaihelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 有效期到点的闹钟：即使应用被划掉也把旧码清掉。 */
public class QrExpiryReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                QrExpiry.expireAndWait(context);
            } finally {
                pending.finish();
            }
        }, "qr-expiry").start();
    }
}
