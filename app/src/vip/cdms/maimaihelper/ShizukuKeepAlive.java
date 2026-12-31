package vip.cdms.maimaihelper;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * 通过 Shizuku 的 shell 权限把应用加入 Doze 白名单、活跃分组，
 * 并允许后台运行，减少被系统冻结/杀死的概率。
 * 需要用户另行安装并启动 Shizuku（或 Sui）。
 *
 * 关键点：命令是否成功不看退出码——不同 ROM 的 cmd / am 对「已存在」「无输出」
 * 返回的退出码并不一致，甚至明明成功也返回 1。这里统一执行完再读回真实状态
 * （deviceidle whitelist / standby bucket / appops），以读回结果作为判定依据。
 */
final class ShizukuKeepAlive {

    static final int REQUEST_CODE = 7001;
    static final String KEY_ENABLED = "shizuku_keepalive";
    static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    static final String SUI_PKG = "rikka.sui";

    /** 结果：分别记录三项设置的真实状态。 */
    static final class Result {
        boolean whitelisted;
        boolean bucketActive;
        boolean appopAllowed;
        /** 至少有一条命令真的跑起来了（用于区分「没权限」和「设置了但被拒」）。 */
        boolean executed;
        /** 白名单仍未生效，需要拉起系统的「忽略电池优化」授权弹窗。 */
        boolean needsSystemDialog;

        /** 主要目标是省电白名单，它生效就算成功。 */
        boolean ok() {
            return whitelisted || (bucketActive && appopAllowed);
        }

        /** 白名单进了，但活跃分组没生效。 */
        boolean partial() {
            return whitelisted && !bucketActive;
        }
    }

    private ShizukuKeepAlive() {
    }

    static boolean supported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N;
    }

    static boolean enabled(Context context) {
        try {
            return WidgetStore.prefs(context).getBoolean(KEY_ENABLED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    static void setEnabled(Context context, boolean enabled) {
        WidgetStore.prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** Shizuku 服务是否已连接（冷启动时 provider 握手可能还没完成）。 */
    static boolean available() {
        try {
            return Shizuku.pingBinder() && Shizuku.getBinder() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean granted() {
        try {
            if (!available()) {
                return false;
            }
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean shouldShowRationale() {
        try {
            return available() && Shizuku.shouldShowRequestPermissionRationale();
        } catch (Throwable t) {
            return false;
        }
    }

    /** @return false 表示当前环境无法发起授权（服务未连接或版本过旧）。 */
    static boolean requestPermission() {
        try {
            if (!available() || Shizuku.isPreV11()) {
                return false;
            }
            Shizuku.requestPermission(REQUEST_CODE);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 系统自己的判定：本应用是否已加入「忽略电池优化」白名单。
     * 这个查询不需要任何权限，比解析 shell 输出可靠，作为最终判定依据。
     */
    static boolean isWhitelisted(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isInstalled(Context context, String pkg) {
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 加入白名单 + 活跃分组 + 允许后台运行，并以读回状态为准。 */
    static Result apply(Context context) {
        String pkg = context.getPackageName();
        int uid = context.getApplicationInfo().uid;

        Result current = query(context);
        if (current.whitelisted && current.bucketActive && current.appopAllowed) {
            return current;
        }

        execute(pkg, "", uid);
        Result result = query(context);

        // 工作资料 / 多用户环境下需要显式指定 user，失败时再补一次
        if (!result.whitelisted || !result.bucketActive) {
            execute(pkg, "--user current", uid);
            Result retried = query(context);
            if (retried.whitelisted || retried.bucketActive) {
                result = retried;
            }
        }

        // shell 路径没把白名单写进去：交给系统的「忽略电池优化」弹窗兜底
        if (!result.whitelisted) {
            result.needsSystemDialog = true;
        }
        return result;
    }

    static void revert(Context context) {
        String pkg = context.getPackageName();
        int uid = context.getApplicationInfo().uid;
        run("cmd deviceidle whitelist -" + pkg);
        run("am set-standby-bucket " + pkg + " working_set");
        run("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND default");
        run("cmd appops set " + pkg + " RUN_IN_BACKGROUND default");
        run("cmd netpolicy remove restrict-background-whitelist " + uid);
    }

    private static void execute(String pkg, String userOpt, int uid) {
        String prefix = userOpt.isEmpty() ? "" : userOpt + " ";
        run("cmd deviceidle whitelist +" + pkg);
        run("am set-standby-bucket " + prefix + pkg + " active");
        run("cmd appops set " + prefix + pkg + " RUN_ANY_IN_BACKGROUND allow");
        // 老版本系统与部分 ROM 仍读旧 op
        run("cmd appops set " + prefix + pkg + " RUN_IN_BACKGROUND allow");
        // 后台流量受限（流量节省）时也不掐断
        run("cmd netpolicy add restrict-background-whitelist " + uid);
        // 把应用从系统「闲置」判定里拉回来
        run("am set-inactive " + prefix + pkg + " false");
    }

    /** 读回三项真实状态；命令跑不通时保持 false。 */
    static Result query(Context context) {
        String pkg = context.getPackageName();
        Result result = new Result();

        // 先看系统自己的判定（无需权限、最准）
        result.whitelisted = isWhitelisted(context);

        String whitelist = run("cmd deviceidle whitelist");
        if (whitelist != null) {
            result.executed = true;
            // shell 与 PowerManager 任一认为已加入就算生效
            result.whitelisted |= containsPackage(whitelist, pkg);
        }

        String bucket = run("am get-standby-bucket " + pkg);
        if (bucket != null) {
            String text = bucket.trim();
            // 10 = ACTIVE；部分系统输出形如 "<pkg>: 10"
            int idx = text.lastIndexOf(':');
            if (idx >= 0) {
                text = text.substring(idx + 1).trim();
            }
            result.bucketActive = text.startsWith("10");
        }

        String appop = run("cmd appops get " + pkg + " RUN_ANY_IN_BACKGROUND");
        if (appop != null) {
            result.appopAllowed = appop.toLowerCase().contains("allow");
        }
        return result;
    }

    private static boolean containsPackage(String dump, String pkg) {
        for (String line : dump.split("\n")) {
            String text = line.trim();
            if (text.isEmpty()) {
                continue;
            }
            // 白名单输出形如 "system,com.foo" / "user,com.foo"
            int idx = text.lastIndexOf(',');
            if (idx >= 0) {
                text = text.substring(idx + 1).trim();
            }
            if (text.equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 在 Shizuku 的 shell 里执行一条命令，返回合并后的输出（含 stderr）。
     * 返回 null 表示根本没执行（服务未连接 / 抛异常），空串表示执行了但没输出。
     */
    private static String run(String command) {
        IRemoteProcess process = null;
        try {
            IShizukuService service = IShizukuService.Stub.asInterface(Shizuku.getBinder());
            if (service == null) {
                return null;
            }
            process = service.newProcess(
                    new String[]{"sh", "-c", command + " 2>&1"}, null, null);
            if (process == null) {
                return null;
            }
            String output = readAll(new ParcelFileDescriptor.AutoCloseInputStream(
                    process.getInputStream()));
            try {
                process.waitFor();
            } catch (Throwable ignored) {
            }
            return output;
        } catch (Throwable t) {
            return null;
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String readAll(InputStream in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] buffer = new byte[2048];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
