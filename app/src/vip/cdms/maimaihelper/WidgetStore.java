package vip.cdms.maimaihelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * 小组件与主界面共用的配置读取 + 取图逻辑。
 * 不依赖 Activity，可以在 JobService 里直接调用。
 */
final class WidgetStore {

    static final String PREFS = "settings";
    static final String KEY_URL = "url";
    static final String KEY_TOKEN = "token";
    static final String KEY_TEST_MODE = "test_mode";
    static final String KEY_UPDATED = "widget_updated_at";
    /** 上次的码是否因到期被作废（用于重启后仍显示「已失效」而不是空态）。 */
    static final String KEY_EXPIRED = "qr_expired";

    /** 最近一次成功取到的二维码，桌面重启后先显示它，避免白屏。 */
    private static final String LAST_FILE = "widget_last.png";

    private WidgetStore() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean testMode(Context context) {
        return prefs(context).getBoolean(KEY_TEST_MODE, false);
    }

    static boolean configured(Context context) {
        return testMode(context) || prefs(context).contains(KEY_URL);
    }

    /** 记录最近一次出图时间，小组件底部用它显示「更新于 21:13」。 */
    static void markUpdated(Context context) {
        prefs(context).edit()
                .putLong(KEY_UPDATED, System.currentTimeMillis())
                .putBoolean(KEY_EXPIRED, false)
                .apply();
        // 每张新码都排一个到期闹钟，进程被杀也能按时作废
        AutoRefresh.scheduleExpiry(context);
    }

    static boolean expired(Context context) {
        return prefs(context).getBoolean(KEY_EXPIRED, false);
    }

    static void setExpired(Context context, boolean expired) {
        prefs(context).edit().putBoolean(KEY_EXPIRED, expired).apply();
    }

    /** 最近一次成功取图的时间戳；0 表示没有记录。 */
    static long lastUpdatedMillis(Context context) {
        return prefs(context).getLong(KEY_UPDATED, 0L);
    }

    /** 更新时间文本（HH:mm）；没有记录时返回空串。 */
    static String updatedLabel(Context context) {
        long ts = lastUpdatedMillis(context);
        if (ts <= 0L) {
            return "";
        }
        try {
            return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts));
        } catch (Throwable t) {
            return "";
        }
    }

    /** 缓存最近一张二维码（最长边压到 1200，主界面复用不糊，小组件再单独缩到 380）。 */
    static void saveLast(Context context, Bitmap bitmap) {
        if (bitmap == null) {
            return;
        }
        FileOutputStream out = null;
        // shrink 可能返回一张新的缩放图（最大 1200×1200，约 5.5MB），压缩完要当场回收；
        // 入参 bitmap 是调用方的（小组件刷新还要用），不能动。
        Bitmap cached = null;
        try {
            cached = shrink(bitmap, 1200);
            out = new FileOutputStream(new File(context.getFilesDir(), LAST_FILE));
            cached.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (Throwable ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            if (cached != null && cached != bitmap && !cached.isRecycled()) {
                cached.recycle();
            }
        }
    }

    /** 标记「当前没有有效二维码」：时间戳清零，倒计时不会重复触发。 */
    static void markCleared(Context context) {
        prefs(context).edit().putLong(KEY_UPDATED, 0L).apply();
    }

    /** 删除缓存：二维码失效后不再让它出现在界面或桌面上。 */
    static void clearLast(Context context) {
        try {
            File file = new File(context.getFilesDir(), LAST_FILE);
            if (file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 读取缓存的二维码；不存在或损坏时返回 null。 */
    static Bitmap loadLast(Context context, int maxSide) {
        try {
            File file = new File(context.getFilesDir(), LAST_FILE);
            if (!file.exists()) {
                return null;
            }
            return scale(BitmapFactory.decodeFile(file.getAbsolutePath()), maxSide);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 取一张二维码；测试模式下本地生成，否则走服务端。失败返回 null。 */
    static Bitmap load(Context context, int maxSide) {
        if (testMode(context)) {
            return testQr(maxSide);
        }
        String base = prefs(context).getString(KEY_URL, "").trim();
        String token = prefs(context).getString(KEY_TOKEN, "").trim();
        if (base.isEmpty()) {
            return null;
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(base + "?token=" + token).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(25000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "MaimaiHelper-Android/" + BuildInfo.VERSION_NAME);
            // 不复用连接：每次取完就释放端口，避免服务端堆积大量 TIME_WAIT
            conn.setRequestProperty("Connection", "close");
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }
            InputStream in = conn.getInputStream();
            Bitmap raw;
            try {
                raw = BitmapFactory.decodeStream(in);
            } finally {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            return scale(raw, maxSide);
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    static Bitmap testQr(int size) {
        try {
            String content = "https://maimai-plus.example.com/test?mode=local&ts="
                    + System.currentTimeMillis();
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            BitMatrix matrix = new QRCodeWriter().encode(
                    content, BarcodeFormat.QR_CODE, size, size, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    pixels[y * w + x] = matrix.get(x, y) ? 0xFF1D1B20 : 0xFFFFFFFF;
                }
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.setPixels(pixels, 0, w, 0, 0, w, h);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 只缩小，不改动传入的 Bitmap。 */
    private static Bitmap shrink(Bitmap src, int maxSide) {
        int side = Math.max(src.getWidth(), src.getHeight());
        if (side <= maxSide) {
            return src;
        }
        float k = maxSide / (float) side;
        return Bitmap.createScaledBitmap(src,
                Math.max(1, Math.round(src.getWidth() * k)),
                Math.max(1, Math.round(src.getHeight() * k)), true);
    }

    private static Bitmap scale(Bitmap src, int maxSide) {
        if (src == null || maxSide <= 0) {
            return src;
        }
        int side = Math.max(src.getWidth(), src.getHeight());
        if (side <= maxSide) {
            return src;
        }
        float k = maxSide / (float) side;
        Bitmap out = Bitmap.createScaledBitmap(src,
                Math.max(1, Math.round(src.getWidth() * k)),
                Math.max(1, Math.round(src.getHeight() * k)), true);
        if (out != src) {
            src.recycle();
        }
        return out;
    }
}
