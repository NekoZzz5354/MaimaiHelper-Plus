package vip.cdms.maimaihelper;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.BitmapShader;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.Html;
import android.text.TextUtils;
import android.text.method.PasswordTransformationMethod;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * MaimaiHelper 客户端 —— Material 3 界面版本。
 *
 * 行为：点击按钮才向服务端请求二维码图片，可解析二维码内容并复制；
 * 外观支持跟随系统 / 浅色 / 深色，切换时在同一窗口内重建视图并交叉淡入，
 * 不重建 Activity，因此不会出现窗口销毁造成的闪屏。
 */
public class MainActivity extends Activity {

    private static final String KEY_URL = "url";
    private static final String KEY_TOKEN = "token";
    private static final String DEFAULT_URL = "http://0.0.0.0:16643/maimaihelper";
    private static final String DEFAULT_TOKEN = "DO_NOT_USE_DEFAULT_TOKEN";

    private static final String UI_PREFS = "ui";
    /** 换肤过渡时长：与系统栏、幕布淡出共用，保证两条动画同频。 */
    /**
     * 换肤过渡总时长（幕布揭示 + 系统栏配色）。
     *
     * <p>原先 460ms：日夜切换是高频操作，接近半秒的观感偏拖沓，而且与内容入场
     * 同时跑满整段，等于两段动画互相抢注意力。收到 380ms 接近系统自身深色切换的节奏。
     */
    private static final int FADE_MS = 400;
    /** 新内容入场的时长，刻意短于 FADE_MS：让揭示圈成为主运动，内容先落位。 */
    private static final int CONTENT_IN_MS = 320;
    /** 幕布标记，用于连点切换时回收上一次还没淡完的旧图。 */
    private static final String CURTAIN_TAG = "ui-curtain";
    private static final String KEY_THEME = "theme";
    private static final String KEY_UI_STYLE = "ui_style";
    private static final String UI_MD3 = "md3";
    private static final String UI_MIUIX = "miuix";
    private static final String THEME_AUTO = "auto";
    private static final String THEME_LIGHT = "light";
    private static final String THEME_DARK = "dark";

    /** 主题配色键；默认项跟随界面风格自带的主色（MD3 紫 / Miuix 蓝）。 */
    private static final String KEY_ACCENT = "accent";
    private static final String ACCENT_DEFAULT = "default";
    /** 可选配色，顺序与设置页的色点一一对应。 */
    private static final String[] ACCENT_KEYS = {
            ACCENT_DEFAULT, "blue", "green", "orange", "red", "teal"
    };

    /** 首次安装后的配置引导只提示一次。 */
    /** 从控制中心磁贴启动时带上的标记：进入后自动取一次二维码。 */
    public static final String EXTRA_FROM_TILE = "from_qs_tile";
    /** 从小组件（未配置状态）点进来时，直接落在连接设置页。 */
    public static final String EXTRA_OPEN_SETTINGS = "open_settings";

    private static final String KEY_SETUP_HINT = "setup_hint_shown";
    /** 测试模式：不访问服务器，本地生成示例二维码。 */
    private static final String KEY_TEST_MODE = "test_mode";

    private static final String KEY_LANG = "lang";
    private static final String LANG_ZH_CN = "zh-CN";
    private static final String LANG_ZH_TW = "zh-TW";
    private static final String LANG_EN = "en";
    private static final String[] LANGS = {LANG_ZH_CN, LANG_ZH_TW, LANG_EN};
    private static final int[] LANG_LABELS = {
            R.string.lang_zh_cn, R.string.lang_zh_tw, R.string.lang_en};

    private static final int TAB_HOME = 0;
    private static final int TAB_STATUS = 1;
    private static final int TAB_SEARCH = 2;
    private static final int TAB_SETTINGS = 3;

    private static final int REQ_PICK_SEARCH_IMAGE = 9101;

    private static final int DETAIL_CONNECTION = 0;
    private static final int DETAIL_QR = 1;
    private static final int DETAIL_LANGUAGE = 2;
    private static final int DETAIL_ABOUT = 3;

    private static final String KEY_QR_SERVICE = "qr_service";
    /** 自定义接口列表（JSON 数组，元素为 {id,name,url}）。 */
    private static final String KEY_QR_LIST = "qr_custom_list";
    /** 旧版只能存一条地址，用于一次性迁移。 */
    private static final String KEY_QR_CUSTOM_URL_LEGACY = "qr_custom_url";
    private static final String QR_AUTO = "auto";
    private static final String QR_LOCAL = "local";
    private static final String QR_GOQR = "goqr";
    private static final String QR_ZXING = "zxing";
    private static final String QR_CUSTOM_PREFIX = "custom:";
    private static final String[] QR_IDS = {QR_AUTO, QR_LOCAL, QR_GOQR, QR_ZXING};
    private static final int[] QR_NAME_RES = {
            R.string.qr_name_auto, R.string.qr_name_local,
            R.string.qr_name_goqr, R.string.qr_name_zxing};
    private static final int[] QR_DESC_RES = {
            R.string.qr_desc_auto, R.string.qr_desc_local,
            R.string.qr_desc_goqr, R.string.qr_desc_zxing};
    private static final boolean[] QR_TESTABLE = {false, false, true, true};
    private static final String GOQR_URL = "https://api.qrserver.com/v1/read-qr-code/?outputformat=json";
    private static final String ZXING_URL = "https://zxing.org/w/decode";

    /** 进程内缓存，切换外观或重建视图后不必重新请求。 */
    private static Bitmap sLastBitmap;
    private static String sLastQrText;

    private SharedPreferences prefs;
    private SharedPreferences uiPrefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ExecutorService updateNet = Executors.newSingleThreadExecutor();
    private boolean updateChecking;

    /** 带 uiMode 覆盖的主题上下文，所有颜色与样式都从这里取。 */
    private Context themeCtx;

    private View card;
    private View pageHome;
    private ScrollView homeScroll;
    /** 状态页的滚动容器（3.0.0 加 id，用于换肤后恢复滚动位置）。 */
    private ScrollView statusScroll;
    private View actionRow;
    private View resultBox;
    private TextView resultText;
    private ImageView btnCopy;
    private View pageSettings;
    private ImageView image;
    private View stateBox;
    private ImageView stateIcon;
    private ProgressBar progress;
    private TextView stateTitle;
    private TextView stateDetail;
    private TextView btnFetch;
    private TextView btnRefetch;
    private TextView btnParse;
    private EditText inputUrl;
    private EditText inputToken;
    private TextView footer;

    private View navHome;
    private View navStatus;
    private View navSettings;
    private View indHome;
    private View indStatus;
    private View indSettings;
    private ImageView iconHome;
    private ImageView iconStatus;
    private ImageView iconSettings;
    private TextView labelHome;
    private TextView labelStatus;
    private TextView labelSettings;

    // ---- 查歌 ----
    private View pageSearch;
    private ScrollView searchScroll;
    private EditText inputSearch;
    private TextView btnSearch;
    private TextView btnSearchImage;
    private TextView btnSearchRefresh;
    private TextView searchStatus;
    private ProgressBar searchProgress;
    private LinearLayout searchResults;
    private View navSearch;
    private View indSearch;
    private ImageView iconSearch;
    private TextView labelSearch;
    private SearchClient.Library searchLibrary;
    private List<SearchClient.Match> searchMatches;
    private String lastSearchQuery;
    private boolean searchLibraryLoading;
    private int libraryGen;
    private int searchGen;
    private int searchBusyRes;
    private View searchDetail;
    private ScrollView songDetailScroll;
    private TextView songDetailTitle;
    private LinearLayout songDetailBody;
    private ImageView btnSongBack;
    private ImageView btnSongCopy;
    private SearchClient.Match songDetailMatch;
    private boolean songDetailShowing;
    private final LruCache<String, Bitmap> coverCache = new LruCache<String, Bitmap>(48 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };
    private final ExecutorService coverNet = Executors.newFixedThreadPool(6);
    private final ExecutorService searchNet = Executors.newSingleThreadExecutor();

    // ---- 服务器状态 ----
    private View pageStatus;
    private LinearLayout statusList;
    private TextView statusVerdict;
    private TextView statusSummary;
    private TextView statusUpdated;
    private TextView statusBroadcast;
    private TextView btnStatusRefresh;
    private ProgressBar statusProgress;
    private StatusClient.Snapshot statusSnapshot;
    private long statusFetchedAt;
    private boolean statusLoading;
    private final ExecutorService statusNet = Executors.newSingleThreadExecutor();
    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            if (tab == TAB_STATUS) {
                loadStatus(true);
                ui.postDelayed(this, 60000L);
            }
        }
    };

    // ---- Shizuku ----
    private Switch switchShizuku;
    private TextView shizukuStatus;
    private Shizuku.OnRequestPermissionResultListener shizukuPermissionListener;
    private Shizuku.OnBinderReceivedListener shizukuBinderListener;
    private Shizuku.OnBinderDeadListener shizukuDeadListener;
    /** 正在执行 shell 命令，避免重复点击叠加多个任务。 */
    private boolean shizukuBusy;
    /** 本次进程内是否已经尝试过下发（退到 Shizuku 授权后回来会重新下发一次）。 */
    private boolean shizukuAppliedOnce;
    /** 代码同步开关状态时忽略监听，避免死循环。 */
    private boolean shizukuSyncing;
    private View detailLanguage;
    private View detailAbout;
    private TextView aboutVersionValue;
    private TextView aboutPackageValue;
    private LinearLayout languageOptions;
    private TextView itemLanguageDesc;
    private TextView btnTest;
    private Switch switchTestMode;
    private TextView testResult;
    private Typeface monoTypeface;

    private ScrollView settingsList;
    private ScrollView settingsDetail;
    private TextView detailTitle;
    private View detailConnection;
    private View detailQr;
    private LinearLayout qrOptions;
    private View customUrlBox;
    private EditText inputCustomUrl;
    private EditText inputCustomName;
    private TextView btnCustomSave;
    private TextView btnCustomDelete;
    private View btnAddCustom;
    /** 正在编辑的自定义接口 id，null 表示新建。 */
    private String editingCustomId;
    private TextView itemQrDesc;
    private ImageView btnEye;
    private boolean tokenVisible = false;
    private boolean detailOpen = false;

    // ---- 定时获取 / 有效期 ----
    private View statusRow;
    private TextView ttlLabel;
    private TextView nextLabel;
    private Switch switchAutoRefresh;
    private View rowAutoInterval;
    private EditText inputAutoSeconds;
    private EditText inputTtlSeconds;
    private BroadcastReceiver qrUpdatedReceiver;
    private Switch switchKeepAlive;
    /** 通知权限说明只主动弹一次。 */
    private boolean rationaleShown;
    /** 通知授权通过后是否需要继续开启 Shizuku 保活。 */
    private boolean pendingShizukuAfterNotify;
    /** 当前二维码是否已判定失效（界面只留「重新获取」入口）。 */
    private boolean expired;
    /** 本次进入应用是否已经手动取过码：未取过则定时任务不往界面推图。 */
    private boolean sessionStarted;
    /** 状态胶囊的刷新代次，避免切页/重排时留下多条计时链。 */
    private int statusGen;

    private final List<View> qrRows = new ArrayList<>();
    private SegmentGroup themeGroup;
    /** 长按拖动期间为 true：胶囊跟手，不做格点动画。 */
    private boolean pillFollowing;
    private TextView segAuto;
    private TextView segLight;
    private TextView segDark;
    private ThemeTouch themeTouch;
    /** 换肤动画的起点（窗口坐标）；未知时退回控件中心。 */
    private float revealX = -1f;
    private float revealY = -1f;
    /** 揭幕动画句柄：连点切换时先取消上一轮，避免两个半径同时在跑。 */
    private ValueAnimator curtainReveal;

    private Animator pulse;
    /** 是否 HyperOS（Miuix）风格：动效走另一套参数。 */
    private boolean hyper;
    /** Miuix 同名资源缓存（0 表示没有对应资源，回落 MD3）。 */
    private final Map<Integer, Integer> mxColorCache = new HashMap<>();
    private final Map<Integer, Integer> mxDrawableCache = new HashMap<>();
    /** Miuix 大标题：非主页时隐藏，避免和页内标题上下叠两个大号黑体。 */
    private TextView appbarTitle;
    /** 上次算好的图片显示尺寸，换肤重建时直接复用，避免首帧尺寸变化导致跳动。 */
    private int[] lastImageSize;
    private View.OnLayoutChangeListener pendingFit;
    private int seq = 0;
    private int pageSeq = 0;
    private int tab = TAB_HOME;
    private boolean rebuilding = false;
    /** 重建期间收到的最后一次主题切换请求；本次过渡播完后补跑。 */
    private String pendingTheme;
    private boolean offlineShown = false;

    private final ConnectivityManager.NetworkCallback networkCallback =
            new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    ui.postDelayed(MainActivity.this::refreshNetworkState, 250);
                }

                @Override
                public void onLost(Network network) {
                    ui.postDelayed(MainActivity.this::refreshNetworkState, 250);
                }
            };

    private interface ShotCallback {
        void onShot(Bitmap shot);
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // 与小组件共用同一份配置（原先用 Activity 私有文件，小组件读不到）
        prefs = WidgetStore.prefs(this);
        // 全新进入（非旋转重建）一律从「未开始」状态起步：不继承上次的定时
        if (savedInstanceState == null) {
            AutoRefresh.disarm(this);
        }
        migrateLegacyPrefs();
        uiPrefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE);

        buildThemeContext();
        hyper = miuixUi();
        // 首帧就把窗口底色定成当前主题：滚动回弹、卡片缝隙不会闪白
        getWindow().setBackgroundDrawable(new ColorDrawable(windowSurfaceColor()));
        View content = inflateContent();
        setContentView(content);
        bindViews();
        bindListeners();
        updateThemeSegments();
        // 强调色不进 XML（ColorStateList 的主题属性要 API 23+），统一在这里刷
        tintSwitches(content);
        bindAccentRow();

        getWindow().setStatusBarColor(windowSurfaceColor());
        getWindow().setNavigationBarColor(windowSurfaceColor());
        applySystemBarIcons();

        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt("tab", TAB_HOME);
            sessionStarted = savedInstanceState.getBoolean("session", false);
            expired = savedInstanceState.getBoolean("expired", false);
            String savedQuery = savedInstanceState.getString("search_query", null);
            if (savedQuery != null && !savedQuery.isEmpty()) {
                lastSearchQuery = savedQuery;
                if (inputSearch != null) {
                    inputSearch.setText(savedQuery);
                }
            }
        }
        if (!configured()) {
            showNotConfigured();
            selectTab(TAB_HOME, false);
            maybeShowSetupHint();
        } else if (!isOnline() && !testMode()) {
            showOffline();
            selectTab(TAB_HOME, false);
        } else if (savedInstanceState != null && expired) {
            showExpired();
            selectTab(tab, false);
        } else if (savedInstanceState != null && sLastBitmap != null) {
            showBitmap(sLastBitmap, false);
            if (sLastQrText != null) {
                showResult(sLastQrText, false);
            }
            selectTab(tab, false);
        } else {
            // 不再恢复上次的二维码：每次进入都是初始状态，由用户手动获取
            showIdle();
            selectTab(tab, false);
        }

        handleTileLaunch(getIntent());
        handleOpenSettings(getIntent());
    }

    /** 从小组件点进来且没配置好：直接打开连接设置。 */
    private void handleOpenSettings(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            return;
        }
        intent.removeExtra(EXTRA_OPEN_SETTINGS);
        selectTab(TAB_SETTINGS, false);
    }

    /** 从磁贴进来时：回到主界面并立即请求一次二维码。 */
    private void handleTileLaunch(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_FROM_TILE, false)) {
            return;
        }
        intent.removeExtra(EXTRA_FROM_TILE);
        if (tab != TAB_HOME) {
            selectTab(TAB_HOME, false);
        }
        if (configured()) {
            fetchQr();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleTileLaunch(intent);
        handleOpenSettings(intent);
    }

    /** 旧版本把 url/token 存在 Activity 私有文件里，升级时搬到 settings。 */
    private void migrateLegacyPrefs() {
        if (prefs.contains(KEY_URL)) {
            return;
        }
        SharedPreferences old = getSharedPreferences(getLocalClassName(), MODE_PRIVATE);
        if (!old.contains(KEY_URL)) {
            return;
        }
        prefs.edit()
                .putString(KEY_URL, old.getString(KEY_URL, DEFAULT_URL))
                .putString(KEY_TOKEN, old.getString(KEY_TOKEN, DEFAULT_TOKEN))
                .putBoolean(KEY_TEST_MODE, old.getBoolean(KEY_TEST_MODE, false))
                .apply();
    }

    private View inflateContent() {
        int layout = miuixUi() ? R.layout.activity_main_miuix : R.layout.activity_main;
        return LayoutInflater.from(themeCtx).inflate(layout, null);
    }

    /** 当前选择的界面风格（默认 Material 3）。 */
    private String uiStyle() {
        String style = uiPrefs.getString(KEY_UI_STYLE, UI_MD3);
        return UI_MIUIX.equals(style) ? UI_MIUIX : UI_MD3;
    }

    /** 窗口底色跟随界面风格：Miuix 用 mx_surface，避免切过去后状态栏偏紫。 */
    private int windowSurfaceColor() {
        return color(hyper ? R.color.mx_surface : R.color.surface);
    }

    private boolean miuixUi() {
        // 旧的独立 Miuix 包里 bool 为 true，作为兜底
        return UI_MIUIX.equals(uiStyle())
                || getResources().getBoolean(R.bool.miuix_style);
    }

    private void updateUiStyleDesc() {
        TextView desc = findViewById(R.id.item_ui_desc);
        if (desc == null) {
            return;
        }
        String current = str(miuixUi() ? R.string.ui_miuix : R.string.ui_md3);
        desc.setText(str(R.string.item_ui_desc) + " · " + current);
    }

    private void showUiStyleDialog() {
        final String[] labels = {str(R.string.ui_md3), str(R.string.ui_miuix)};
        final String[] descs = {str(R.string.ui_md3_desc), str(R.string.ui_miuix_desc)};
        final String[] values = {UI_MD3, UI_MIUIX};
        final String current = miuixUi() ? UI_MIUIX : UI_MD3;

        LinearLayout box = new LinearLayout(themeCtx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) dp(20);
        box.setPadding(pad, (int) dp(2), pad, 0);

        final AlertDialog[] holder = new AlertDialog[1];
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            final String label = labels[i];
            boolean on = value.equals(current);

            LinearLayout row = new LinearLayout(themeCtx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(drawable(R.drawable.bg_item));
            row.setClickable(true);
            row.setFocusable(true);
            int rp = (int) dp(14);
            row.setPadding(rp, rp, rp, rp);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = (int) dp(8);
            row.setLayoutParams(rowParams);

            LinearLayout column = new LinearLayout(themeCtx);
            column.setOrientation(LinearLayout.VERTICAL);

            TextView title = new TextView(themeCtx);
            title.setText(label);
            title.setTextSize(15);
            title.setTextColor(color(R.color.on_surface));
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            column.addView(title);

            TextView desc = new TextView(themeCtx);
            desc.setText(descs[i]);
            desc.setTextSize(12);
            desc.setTextColor(color(R.color.on_surface_variant));
            LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            descParams.topMargin = (int) dp(3);
            column.addView(desc, descParams);

            row.addView(column, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            ImageView check = new ImageView(themeCtx);
            check.setImageResource(R.drawable.ic_check);
            check.setColorFilter(accent());
            check.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                    (int) dp(20), (int) dp(20));
            checkParams.leftMargin = (int) dp(8);
            row.addView(check, checkParams);

            row.setOnClickListener(v -> {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                applyUiStyle(value, label);
            });
            box.addView(row);
        }

        AlertDialog dialog = new AlertDialog.Builder(themeCtx)
                .setTitle(R.string.ui_style_title)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        holder[0] = dialog;
        dialog.show();
        styleDialog(dialog);
    }

    /** 落盘并就地重建界面（不重建 Activity，避免闪屏）。 */
    private void applyUiStyle(String style, String label) {
        if (style.equals(uiStyle()) || rebuilding) {
            return;
        }
        uiPrefs.edit().putString(KEY_UI_STYLE, style).apply();
        toast(R.string.ui_switched, label);
        rebuildUi();
    }

    /**
     * 构造带 uiMode 覆盖的主题上下文：手动选日夜时改写 uiMode，
     * 颜色与样式随之切换；不重建 Activity，因此没有闪屏。
     */
    private void buildThemeContext() {
        Configuration cfg = new Configuration(getResources().getConfiguration());
        String mode = uiPrefs.getString(KEY_THEME, THEME_AUTO);
        if (THEME_LIGHT.equals(mode)) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | Configuration.UI_MODE_NIGHT_NO;
        } else if (THEME_DARK.equals(mode)) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | Configuration.UI_MODE_NIGHT_YES;
        }
        Locale locale = Locale.forLanguageTag(langTag());
        cfg.setLocale(locale);
        Locale.setDefault(locale);
        // 配色覆盖层继承 AppTheme，只改强调色；默认项等价于 AppTheme
        ContextThemeWrapper wrapper = new ContextThemeWrapper(this, accentStyleRes());
        wrapper.applyOverrideConfiguration(cfg);
        themeCtx = wrapper;
    }

    /** 当前主题配色键；未知值回落默认。 */
    private String accentKey() {
        String key = uiPrefs.getString(KEY_ACCENT, ACCENT_DEFAULT);
        for (String k : ACCENT_KEYS) {
            if (k.equals(key)) {
                return key;
            }
        }
        return ACCENT_DEFAULT;
    }

    private int accentStyleRes() {
        return accentStyleRes(accentKey());
    }

    /**
     * 配色键 → 主题覆盖样式。
     *
     * <p>默认项必须按界面风格分开：MD3 用 AppTheme 自带的紫，Miuix 用 mx_primary 的蓝。
     * 2.4.0 把 drawable 里的写死色改成了 ?attr/accentPrimary 之后，两者共用同一个默认值，
     * Miuix 下按钮就变成了 MD3 的紫——这是「Miuix 风格下主界面还是 MD3 按钮」的原因。
     */
    private int accentStyleRes(String key) {
        if (ACCENT_DEFAULT.equals(key)) {
            return miuixUi() ? R.style.AppTheme_AccentMiuix : R.style.AppTheme;
        }
        switch (key) {
            case "blue":
                return R.style.AppTheme_AccentBlue;
            case "green":
                return R.style.AppTheme_AccentGreen;
            case "orange":
                return R.style.AppTheme_AccentOrange;
            case "red":
                return R.style.AppTheme_AccentRed;
            case "teal":
                return R.style.AppTheme_AccentTeal;
            default:
                return R.style.AppTheme;
        }
    }

    /**
     * 指定配色的强调色。
     *
     * <p>默认项必须走 {@link #color(int)} 才能拿到 Miuix 的 {@code mx_primary}，
     * 直接从主题属性取会拿到 MD3 的紫色；其余配色按各自的覆盖样式解析。
     */
    private int accentColor(String key) {
        if (ACCENT_DEFAULT.equals(key)) {
            return color(R.color.primary);
        }
        TypedArray ta = new ContextThemeWrapper(this, accentStyleRes(key))
                .getTheme().obtainStyledAttributes(new int[]{R.attr.accentPrimary});
        int c = ta.getColor(0, color(R.color.primary));
        ta.recycle();
        return c;
    }

    private int accentOnColor(String key) {
        if (ACCENT_DEFAULT.equals(key)) {
            return color(R.color.on_primary);
        }
        TypedArray ta = new ContextThemeWrapper(this, accentStyleRes(key))
                .getTheme().obtainStyledAttributes(new int[]{R.attr.accentOnPrimary});
        int c = ta.getColor(0, color(R.color.on_primary));
        ta.recycle();
        return c;
    }

    /** 当前强调色（供代码里给图标/文字着色用，避免直接写 color(R.color.primary)）。 */
    private int accent() {
        return accentColor(accentKey());
    }

    /** 圆角矩形色块：底部导航的选中指示器用，圆角取高度一半即胶囊。 */
    private Drawable accentPill(int fill) {
        GradientDrawable pill = new GradientDrawable();
        pill.setShape(GradientDrawable.RECTANGLE);
        pill.setCornerRadius(dp(16));
        pill.setColor(fill);
        return pill;
    }

    /** 圆形色块：主题配色选择用的实心圆，不依赖 tint，任何 API 上都稳定。 */
    private Drawable accentCircle(int fill) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(fill);
        return circle;
    }

    /**
     * 开关的轨道/拇指着色。
     *
     * <p>XML 里的 switch_track 是 ColorStateList，引用 @color/primary 编译期就固定了；
     * 而「带主题属性的 ColorStateList」要求 API 23+，本工程 minSdk 是 21。
     * 所以统一在这里按当前强调色重设一遍，所有开关、两套皮肤都能覆盖。
     */
    private void tintSwitches(View root) {
        int accent = accentColor(accentKey());
        int onAccent = accentOnColor(accentKey());
        ColorStateList track = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, new int[]{}},
                new int[]{accent, color(R.color.outline_variant)});
        ColorStateList thumb = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, new int[]{}},
                new int[]{onAccent, 0xFFFFFFFF});
        applySwitchTint(root, track, thumb);
    }

    private void applySwitchTint(View view, ColorStateList track, ColorStateList thumb) {
        if (view instanceof Switch) {
            Switch sw = (Switch) view;
            sw.setTrackTintList(track);
            sw.setThumbTintList(thumb);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applySwitchTint(group.getChildAt(i), track, thumb);
            }
        }
    }

    /** 设置页的配色色点：填色、点击切换、选中打勾。 */
    private void bindAccentRow() {
        for (int i = 0; i < ACCENT_KEYS.length; i++) {
            final String key = ACCENT_KEYS[i];
            TextView dot = findViewById(accentDotId(i));
            if (dot == null) {
                continue;
            }
            dot.setBackground(accentCircle(accentColor(key)));
            dot.setOnClickListener(v -> {
                if (accentKey().equals(key)) {
                    return;
                }
                uiPrefs.edit().putString(KEY_ACCENT, key).apply();
                /*
                 * 不再调 recreate()：整 Activity 重建会先黑一帧再重新 inflate，就是「闪屏」。
                 * 换色本来就只是换主题上下文，走同一条换肤流水线即可——幕布遮住、圆从色点绽开。
                 */
                setRevealAtView(v);
                rebuildUi();
            });
        }
        updateAccentDots();
    }

    private void updateAccentDots() {
        String current = accentKey();
        for (int i = 0; i < ACCENT_KEYS.length; i++) {
            String key = ACCENT_KEYS[i];
            TextView dot = findViewById(accentDotId(i));
            if (dot == null) {
                continue;
            }
            boolean on = key.equals(current);
            dot.setText(on ? "\u2713" : "");
            dot.setTextColor(accentOnColor(key));
            dot.setContentDescription(accentLabel(key));
        }
    }

    private static int accentDotId(int index) {
        switch (index) {
            case 0:
                return R.id.accent_0;
            case 1:
                return R.id.accent_1;
            case 2:
                return R.id.accent_2;
            case 3:
                return R.id.accent_3;
            case 4:
                return R.id.accent_4;
            default:
                return R.id.accent_5;
        }
    }

    private String accentLabel(String key) {
        switch (key) {
            case "blue":
                return str(R.string.accent_blue);
            case "green":
                return str(R.string.accent_green);
            case "orange":
                return str(R.string.accent_orange);
            case "red":
                return str(R.string.accent_red);
            case "teal":
                return str(R.string.accent_teal);
            default:
                return str(R.string.accent_default);
        }
    }

    private int color(int resId) {
        if (hyper) {
            Integer mx = mxResource(resId, "color", mxColorCache);
            if (mx != null) {
                return themeCtx.getResources().getColor(mx);
            }
        }
        return themeCtx.getResources().getColor(resId);
    }

    /**
     * 代码里写死的 drawable 也要走风格映射：Miuix 专用背景都带了 {@code mx_} 前缀，
     * 否则切换风格后卡片/单选框仍是 Material 的紫调描边。
     */
    private int drawable(int resId) {
        if (hyper) {
            Integer mx = mxResource(resId, "drawable", mxDrawableCache);
            if (mx != null) {
                return mx;
            }
        }
        return resId;
    }

    /** 查同名 {@code mx_xxx} 资源；查不到记 0，避免每次点击都走一遍 getIdentifier。 */
    private Integer mxResource(int resId, String type, Map<Integer, Integer> cache) {
        Integer cached = cache.get(resId);
        if (cached != null) {
            return cached == 0 ? null : cached;
        }
        int found = 0;
        try {
            String name = getResources().getResourceEntryName(resId);
            found = getResources().getIdentifier("mx_" + name, type, getPackageName());
        } catch (Throwable ignored) {
            found = 0;
        }
        cache.put(resId, found);
        return found == 0 ? null : found;
    }

    private String str(int resId) {
        return themeCtx.getString(resId);
    }

    private boolean isNight() {
        return (themeCtx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    // ------------------------------------------------------------ 换肤状态保持

    /**
     * 换肤重建前后的界面状态。
     *
     * <p>换肤本质是重新 inflate 一整套视图，天然会把滚动位置、打开着的二级页、没保存的
     * 输入全部清掉——这就是「切个日夜界面像被重置」的来源。这里在重建前抓一份快照，
     * 重建后按快照复原。
     */
    private static final class UiSnapshot {
        int tab;
        boolean detailOpen;
        int detailWhich = DETAIL_CONNECTION;
        int homeY;
        int statusY;
        int settingsY;
        int detailY;
        int searchY;
        String url;
        String token;
        String autoSeconds;
        String ttlSeconds;
        String searchQuery;
        /** 重建前是否正在取码（进度圈可见且还没有图）。 */
        boolean loading;
        /** 自定义接口编辑器：展开状态与未保存草稿。 */
        boolean customOpen;
        String customEditingId;
        String customName;
        String customUrl;
        int searchBusy;
        boolean songDetailOpen;
        int songDetailY;
        SearchClient.Match songDetailMatch;
    }

    private UiSnapshot snapshotUi() {
        UiSnapshot s = new UiSnapshot();
        s.tab = tab;
        s.detailOpen = detailOpen;
        if (detailQr != null && detailQr.getVisibility() == View.VISIBLE) {
            s.detailWhich = DETAIL_QR;
        } else if (detailLanguage != null && detailLanguage.getVisibility() == View.VISIBLE) {
            s.detailWhich = DETAIL_LANGUAGE;
        } else if (detailAbout != null && detailAbout.getVisibility() == View.VISIBLE) {
            s.detailWhich = DETAIL_ABOUT;
        } else {
            s.detailWhich = DETAIL_CONNECTION;
        }
        s.homeY = scrollYOf(homeScroll);
        s.statusY = scrollYOf(statusScroll);
        s.settingsY = scrollYOf(settingsList);
        s.detailY = scrollYOf(settingsDetail);
        s.searchY = scrollYOf(searchScroll);
        s.url = textOf(inputUrl);
        s.token = textOf(inputToken);
        s.autoSeconds = textOf(inputAutoSeconds);
        s.ttlSeconds = textOf(inputTtlSeconds);
        s.searchQuery = textOf(inputSearch);
        s.searchBusy = searchBusyRes;
        s.songDetailOpen = songDetailShowing;
        s.songDetailY = scrollYOf(songDetailScroll);
        s.songDetailMatch = songDetailShowing ? songDetailMatch : null;
        /*
         * 取码中途换肤：请求还在网上飞，但 restoreState() 只看 sLastBitmap/expired，
         * 会把进度圈复原成「点击获取」——用户以为没点上，再点一次就发了第二条请求。
         * 记下加载态，重建后把进度圈接回去；原请求的 seq 回调仍然有效，回来直接出图。
         */
        s.loading = progress != null && progress.getVisibility() == View.VISIBLE
                && sLastBitmap == null;
        /*
         * 自定义接口编辑器和那四个输入框是同一类草稿：openDetail(DETAIL_QR) 会
         * hideCustomEditor()，不记下来换肤后编辑到一半的接口就整个没了。
         */
        s.customOpen = customUrlBox != null && customUrlBox.getVisibility() == View.VISIBLE;
        s.customEditingId = editingCustomId;
        s.customName = textOf(inputCustomName);
        s.customUrl = textOf(inputCustomUrl);
        return s;
    }

    /** 按快照复原。必须在 {@link #restoreState()} 之后调用（那边会重置页签与二级页）。 */
    private void applyUiSnapshot(UiSnapshot s) {
        if (s == null) {
            return;
        }
        if (s.loading && configured() && sLastBitmap == null
                && (testMode() || isOnline())) {
            // 请求还在飞：把进度圈接回去，别让用户对着「点击获取」再点一次
            showLoading();
        }
        if (s.detailOpen) {
            // openDetail 内部会把 token 重新读成 prefs 里的值，所以草稿要在它之后再写回
            openDetail(s.detailWhich, false);
        }
        setTextIfPresent(inputUrl, s.url);
        setTextIfPresent(inputToken, s.token);
        setTextIfPresent(inputAutoSeconds, s.autoSeconds);
        setTextIfPresent(inputTtlSeconds, s.ttlSeconds);
        setTextIfPresent(inputSearch, s.searchQuery);
        if (searchMatches != null) {
            renderSearchResults(searchMatches, false);
        }
        if (s.songDetailMatch != null) {
            openSongDetail(s.songDetailMatch, false);
        }
        if (s.searchBusy != 0) {
            showSearchBusy(s.searchBusy);
        }
        if (s.customOpen && s.detailOpen && s.detailWhich == DETAIL_QR) {
            // 直接落位：不播展开动画、不 requestFocus（幕布下弹键盘会把布局顶起来）
            editingCustomId = s.customEditingId;
            setTextIfPresent(inputCustomName, s.customName);
            setTextIfPresent(inputCustomUrl, s.customUrl);
            btnCustomDelete.setVisibility(s.customEditingId == null ? View.GONE : View.VISIBLE);
            btnCustomSave.setText(s.customEditingId == null
                    ? R.string.action_save_custom : R.string.action_update_custom);
            customUrlBox.setVisibility(View.VISIBLE);
            customUrlBox.setAlpha(1f);
            customUrlBox.setTranslationY(0f);
        }
        // 视图还没布局完时 scrollTo 无效，post 到下一帧再滚
        postScroll(homeScroll, s.homeY);
        postScroll(statusScroll, s.statusY);
        postScroll(settingsList, s.settingsY);
        postScroll(settingsDetail, s.detailY);
        postScroll(searchScroll, s.searchY);
        postScroll(songDetailScroll, s.songDetailY);
    }

    private static int scrollYOf(ScrollView view) {
        return view == null ? 0 : view.getScrollY();
    }

    private static String textOf(EditText view) {
        return view == null ? null : view.getText().toString();
    }

    private static void setTextIfPresent(EditText view, String text) {
        if (view != null && text != null && !text.contentEquals(view.getText())) {
            view.setText(text);
        }
    }

    private void postScroll(final ScrollView view, final int y) {
        if (view == null || y <= 0) {
            return;
        }
        view.post(() -> view.scrollTo(0, y));
    }

    /**
     * 等新界面画出第一帧再开始揭示。
     *
     * <p>之前是 setContentView 之后立刻起揭示：Miuix 布局很大，首帧还没画完圈里就是窗口底色
     * （深色下接近纯黑），观感就是「闪一下黑」。这里等一次 pre-draw 再揭，并留 150ms 兜底，
     * 保证幕布不会因为等不到绘制而卡住。
     */
    private void revealAfterFirstDraw(final CurtainView curtain, final float cx, final float cy) {
        final View root = findViewById(android.R.id.content);
        if (root == null) {
            revealCurtain(curtain, cx, cy);
            return;
        }
        final boolean[] done = {false};
        final ViewTreeObserver.OnPreDrawListener listener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (done[0]) {
                    return true;
                }
                done[0] = true;
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                revealCurtain(curtain, cx, cy);
                return true;
            }
        };
        root.getViewTreeObserver().addOnPreDrawListener(listener);
        ui.postDelayed(() -> {
            if (done[0]) {
                return;
            }
            done[0] = true;
            root.getViewTreeObserver().removeOnPreDrawListener(listener);
            revealCurtain(curtain, cx, cy);
        }, 150);
    }

    // ------------------------------------------------------------ 绑定

    private void bindViews() {
        appbarTitle = findViewById(R.id.appbar_title);
        card = findViewById(R.id.image_card);
        pageHome = findViewById(R.id.page_home);
        homeScroll = findViewById(R.id.home_scroll);
        actionRow = findViewById(R.id.action_row);
        resultBox = findViewById(R.id.result_box);
        resultText = findViewById(R.id.result_text);
        btnCopy = findViewById(R.id.btn_copy);
        pageSettings = findViewById(R.id.page_settings);
        pageSearch = findViewById(R.id.page_search);
        searchScroll = findViewById(R.id.search_scroll);
        inputSearch = findViewById(R.id.input_search);
        btnSearch = findViewById(R.id.btn_search);
        btnSearchImage = findViewById(R.id.btn_search_image);
        btnSearchRefresh = findViewById(R.id.btn_search_refresh);
        searchStatus = findViewById(R.id.search_status);
        searchProgress = findViewById(R.id.search_progress);
        searchResults = findViewById(R.id.search_results);
        searchDetail = findViewById(R.id.search_detail);
        songDetailScroll = findViewById(R.id.song_detail_scroll);
        songDetailTitle = findViewById(R.id.song_detail_title);
        songDetailBody = findViewById(R.id.song_detail_body);
        btnSongBack = findViewById(R.id.btn_song_back);
        btnSongCopy = findViewById(R.id.btn_song_copy);
        image = findViewById(R.id.image);
        stateBox = findViewById(R.id.state_box);
        stateIcon = findViewById(R.id.state_icon);
        progress = findViewById(R.id.progress);
        stateTitle = findViewById(R.id.state_title);
        stateDetail = findViewById(R.id.state_detail);
        btnFetch = findViewById(R.id.btn_fetch);
        btnRefetch = findViewById(R.id.btn_refetch);
        btnParse = findViewById(R.id.btn_parse);
        inputUrl = findViewById(R.id.input_url);
        inputToken = findViewById(R.id.input_token);
        footer = findViewById(R.id.footer);
        statusRow = findViewById(R.id.status_row);
        ttlLabel = findViewById(R.id.ttl_label);
        nextLabel = findViewById(R.id.next_label);
        switchAutoRefresh = findViewById(R.id.switch_auto_refresh);
        rowAutoInterval = findViewById(R.id.row_auto_interval);
        inputAutoSeconds = findViewById(R.id.input_auto_seconds);
        inputTtlSeconds = findViewById(R.id.input_ttl_seconds);
        switchKeepAlive = findViewById(R.id.switch_keep_alive);
        switchKeepAlive.setChecked(KeepAliveService.enabled(this));
        switchShizuku = findViewById(R.id.switch_shizuku);
        switchShizuku.setChecked(ShizukuKeepAlive.enabled(this));
        shizukuStatus = findViewById(R.id.shizuku_status);
        updateShizukuStatus();

        navHome = findViewById(R.id.nav_home);
        navStatus = findViewById(R.id.nav_status);
        navSearch = findViewById(R.id.nav_search);
        navSettings = findViewById(R.id.nav_settings);
        indHome = findViewById(R.id.ind_home);
        indStatus = findViewById(R.id.ind_status);
        indSearch = findViewById(R.id.ind_search);
        indSettings = findViewById(R.id.ind_settings);
        iconHome = findViewById(R.id.icon_home);
        iconStatus = findViewById(R.id.icon_status);
        iconSearch = findViewById(R.id.icon_search);
        iconSettings = findViewById(R.id.icon_settings);
        labelHome = findViewById(R.id.label_home);
        labelStatus = findViewById(R.id.label_status);
        labelSearch = findViewById(R.id.label_search);
        labelSettings = findViewById(R.id.label_settings);
        settingsList = findViewById(R.id.settings_list);
        statusScroll = findViewById(R.id.status_scroll);
        settingsDetail = findViewById(R.id.settings_detail);
        detailTitle = findViewById(R.id.detail_title);
        detailConnection = findViewById(R.id.detail_connection);
        detailQr = findViewById(R.id.detail_qr);
        qrOptions = findViewById(R.id.qr_options);
        customUrlBox = findViewById(R.id.custom_url_box);
        inputCustomUrl = findViewById(R.id.input_custom_url);
        inputCustomName = findViewById(R.id.input_custom_name);
        btnCustomSave = findViewById(R.id.btn_custom_save);
        btnCustomDelete = findViewById(R.id.btn_custom_delete);
        btnAddCustom = findViewById(R.id.btn_add_custom);
        itemQrDesc = findViewById(R.id.item_qr_desc);
        itemLanguageDesc = findViewById(R.id.item_language_desc);
        detailLanguage = findViewById(R.id.detail_language);
        detailAbout = findViewById(R.id.detail_about);
        aboutVersionValue = findViewById(R.id.about_version_value);
        aboutPackageValue = findViewById(R.id.about_package_value);
        setupStatusViews();
        languageOptions = findViewById(R.id.language_options);
        btnTest = findViewById(R.id.btn_test);
        switchTestMode = findViewById(R.id.switch_test_mode);
        switchTestMode.setChecked(testMode());
        testResult = findViewById(R.id.test_result);
        btnEye = findViewById(R.id.btn_eye);
        migrateLegacyCustomUrl();
        segAuto = findViewById(R.id.seg_auto);
        segLight = findViewById(R.id.seg_light);
        segDark = findViewById(R.id.seg_dark);
        themeGroup = findViewById(R.id.theme_group);
        if (themeGroup != null) {
            /*
             * 胶囊底色不能复用 secondary_container：Miuix 下它和轨道底（surface_container_high）
             * 几乎同色（浅色 #EDEDED vs #F2F2F2，深色 #2A2A2A vs #292929），滑块会「隐形」。
             * 改用专门的 segment_pill：MD3 保持淡紫，Miuix 浅色用白、深色用比轨道亮一档的灰。
             */
            themeGroup.setPillColor(color(R.color.segment_pill));
        }

        card.setClipToOutline(true);
        image.setClipToOutline(true);

        inputUrl.setText(prefs.getString(KEY_URL, DEFAULT_URL));
        inputToken.setText(prefs.getString(KEY_TOKEN, DEFAULT_TOKEN));

        int autoSeconds = AutoRefresh.seconds(this);
        switchAutoRefresh.setChecked(autoSeconds > 0);
        inputAutoSeconds.setText(autoSeconds > 0 ? String.valueOf(autoSeconds) : "");
        rowAutoInterval.setVisibility(autoSeconds > 0 ? View.VISIBLE : View.GONE);
        int ttlSeconds = AutoRefresh.ttl(this);
        inputTtlSeconds.setText(ttlSeconds > 0 ? String.valueOf(ttlSeconds) : "");
        footer.setText(str(R.string.version_footer).replace("%1$s", versionName()));
        if (resultText != null) {
            resultText.setTypeface(monoTypeface());
        }
        updateLanguageDesc();
        updateUiStyleDesc();
    }

    private void bindListeners() {
        image.setOnClickListener(v -> {
            if (tab == TAB_SETTINGS) {
                return;
            }
            if (sLastBitmap == null) {
                onFetchClicked();
            } else {
                animateImageTap();
            }
        });
        btnFetch.setOnClickListener(v -> onFetchClicked());
        btnFetch.setOnTouchListener(pressScale());
        btnRefetch.setOnClickListener(v -> fetchQr());
        btnRefetch.setOnTouchListener(pressScale());
        btnParse.setOnClickListener(v -> parseQr());
        btnParse.setOnTouchListener(pressScale());
        btnCopy.setOnClickListener(v -> copyResult());

        TextView btnSave = findViewById(R.id.btn_save);
        TextView btnReset = findViewById(R.id.btn_reset);

        btnSave.setOnTouchListener(pressScale());
        btnSave.setOnClickListener(v -> saveSettings());
        btnReset.setOnClickListener(v -> {
            inputUrl.setText(DEFAULT_URL);
            inputToken.setText(DEFAULT_TOKEN);
            toast(R.string.toast_reset);
        });
        footer.setOnClickListener(v -> showLicense());
        findViewById(R.id.item_qr).setOnClickListener(v -> openDetail(DETAIL_QR));
        findViewById(R.id.btn_back).setOnClickListener(v -> closeDetail(true));
        btnEye.setOnClickListener(v -> toggleTokenVisibility());
        findViewById(R.id.item_language).setOnClickListener(v -> openDetail(DETAIL_LANGUAGE));
        findViewById(R.id.item_about).setOnClickListener(v -> openDetail(DETAIL_ABOUT));
        findViewById(R.id.item_ui).setOnClickListener(v -> showUiStyleDialog());
        findViewById(R.id.item_update).setOnClickListener(v -> checkForUpdates());
        btnTest.setOnClickListener(v -> runConnectionTest());
        switchTestMode.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(KEY_TEST_MODE, checked).apply();
            toast(checked ? R.string.test_mode_on : R.string.test_mode_off);
            if (checked && !isOnline()) {
                showIdle();
            }
        });
        findViewById(R.id.row_test_mode).setOnClickListener(v ->
                switchTestMode.setChecked(!switchTestMode.isChecked()));
        switchAutoRefresh.setOnCheckedChangeListener((button, checked) -> {
            rowAutoInterval.setVisibility(checked ? View.VISIBLE : View.GONE);
            if (checked && inputAutoSeconds.getText().toString().trim().isEmpty()) {
                inputAutoSeconds.setText("60");
            }
            // 开关立即落盘并生效，不必等「保存」按钮
            persistRefreshSettings();
            restartAutoTimer(true);
        });
        findViewById(R.id.row_auto_refresh).setOnClickListener(v ->
                switchAutoRefresh.setChecked(!switchAutoRefresh.isChecked()));
        findViewById(R.id.row_keep_alive).setOnClickListener(v ->
                switchKeepAlive.setChecked(!switchKeepAlive.isChecked()));
        inputTtlSeconds.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                persistRefreshSettings();
                refreshStatusRow();
            }
        });
        inputAutoSeconds.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                persistRefreshSettings();
                restartAutoTimer(true);
                KeepAliveService.sync(this);
            }
        });
        switchKeepAlive.setOnCheckedChangeListener((button, checked) -> {
            if (checked && needsNotificationPermission()) {
                // 先说明用途，再申请系统权限
                showNotificationRationale();
                return;
            }
            KeepAliveService.setEnabled(this, checked);
            KeepAliveService.sync(this);
            restartAutoTimer();
        });
        btnAddCustom.setOnClickListener(v -> openCustomEditor(null));
        btnCustomSave.setOnClickListener(v -> saveCustomEditor());
        btnCustomDelete.setOnClickListener(v -> deleteCustomEditor());

        navHome.setOnClickListener(v -> selectTab(TAB_HOME));
        navStatus.setOnClickListener(v -> selectTab(TAB_STATUS));
        navSearch.setOnClickListener(v -> selectTab(TAB_SEARCH));
        navSettings.setOnClickListener(v -> selectTab(TAB_SETTINGS));
        btnStatusRefresh.setOnClickListener(v -> loadStatus(true));
        btnSearch.setOnClickListener(v -> doSearch());
        btnSearchImage.setOnClickListener(v -> pickSearchImage());
        btnSearchRefresh.setOnClickListener(v -> loadSearchLibrary(true));
        btnSongBack.setOnClickListener(v -> closeSongDetail(true));
        btnSongCopy.setOnClickListener(v -> copySongDetail());
        inputSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN)) {
                doSearch();
                return true;
            }
            return false;
        });
        bindShizuku();

        if (themeGroup != null) {
            if (themeTouch != null) {
                themeTouch.release();
            }
            themeTouch = new ThemeTouch();
            themeGroup.setOnTouchListener(themeTouch);
            themeGroup.setOnClickListener(null);
        }

        updateQrRows();
    }

    // ------------------------------------------------------------ 外观切换

    private String themeMode() {
        return uiPrefs.getString(KEY_THEME, THEME_AUTO);
    }

    private static String themeAt(int index) {
        if (index == 1) {
            return THEME_LIGHT;
        }
        if (index == 2) {
            return THEME_DARK;
        }
        return THEME_AUTO;
    }

    private static int themeIndex(String mode) {
        if (THEME_LIGHT.equals(mode)) {
            return 1;
        }
        if (THEME_DARK.equals(mode)) {
            return 2;
        }
        return 0;
    }

    private void updateThemeSegments() {
        paintSegments(themeIndex(themeMode()), false);
    }

    /**
     * 刷新三档文案并移动高亮胶囊。
     *
     * <p>胶囊由 {@link SegmentGroup} 自己绘制：拖动时它跟着手指走、松手才换肤，
     * 这样不会因为半路 rebuildUi 把正在拖的控件换掉。
     */
    private void paintSegments(int selected, boolean animate) {
        if (segAuto == null || segLight == null || segDark == null) {
            return;
        }
        styleSegment(segAuto, selected == 0);
        styleSegment(segLight, selected == 1);
        styleSegment(segDark, selected == 2);
        // 拖动时胶囊由 followTouch 直接定位，这里再吸附会把它弹回格点
        if (!pillFollowing && themeGroup != null) {
            themeGroup.snapTo(selected, animate);
        }
    }

    private void styleSegment(TextView v, boolean selected) {
        v.setBackgroundResource(0);
        v.setTextColor(color(selected ? R.color.on_secondary_container : R.color.on_surface_variant));
        v.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        float scale = selected ? 1f : 0.97f;
        v.animate().scaleX(scale).scaleY(scale)
                .setDuration(selected ? 220 : 160)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void changeTheme(String mode) {
        if (mode.equals(themeMode())) {
            return;
        }
        /*
         * 重建期间（截图 + 换布局）再点主题，原先直接丢弃，表现为「点快了不跟手」。
         * 改成记下最后一次请求，重建收尾时补跑一次——只保留最后一个，不会堆积。
         */
        if (rebuilding) {
            pendingTheme = mode;
            return;
        }
        uiPrefs.edit().putString(KEY_THEME, mode).apply();
        // 圆心跟着滑块走，而不是上一次手指落点
        setRevealAtSegment(themeIndex(mode));
        rebuildUi();
    }

    /**
     * 主题选择器的触摸逻辑。
     *
     * <ul>
     *   <li>轻点：直接落到对应档位；</li>
     *   <li>长按 360ms：进入拖动，边拖边预览（胶囊跟手、文案变色、每跨一格轻震）；</li>
     *   <li>松手：把预览档位真正写盘并换肤。</li>
     * </ul>
     * 未进入拖动前若纵向移动超过阈值，直接放弃本次手势，把滚动交还给外层 ScrollView。
     */
    private final class ThemeTouch implements View.OnTouchListener {
        private static final long LONG_PRESS_MS = 360;

        private final Runnable arm = this::startDrag;
        private float downX;
        private float downY;
        private boolean dragging;
        private boolean aborted;
        private int preview = -1;

        private void startDrag() {
            if (aborted || dragging || themeGroup == null) {
                return;
            }
            dragging = true;
            preview = themeGroup.indexAt(downX);
            pillFollowing = true;
            themeGroup.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            // 按压反馈交给胶囊自己收起，整条轨道不再放大——放大才是越界观感的来源之一
            themeGroup.setLifted(true);
            // 拖动期间不让 ScrollView 抢事件
            if (themeGroup.getParent() != null) {
                themeGroup.getParent().requestDisallowInterceptTouchEvent(true);
            }
            paintSegments(preview, true);
            // 长按一下就让胶囊落到手指下方，别等第一次 MOVE 才动
            themeGroup.followTouch(downX);
        }

        @Override
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    dragging = false;
                    aborted = false;
                    preview = -1;
                    ui.postDelayed(arm, LONG_PRESS_MS);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getX() - downX;
                    float dy = event.getY() - downY;
                    if (dragging) {
                        themeGroup.followTouch(event.getX());
                        int idx = themeGroup.indexAt(event.getX());
                        if (idx != preview) {
                            preview = idx;
                            paintSegments(idx, true);
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                    } else if (Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > dp(10)) {
                        // 纵向滑动：取消待触发的长按，把事件还给列表
                        aborted = true;
                        ui.removeCallbacks(arm);
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    ui.removeCallbacks(arm);
                    endLift();
                    if (dragging) {
                        int idx = preview >= 0 ? preview : themeGroup.indexAt(event.getX());
                        pillFollowing = false;
                        themeGroup.snapTo(idx, true);
                        revealX = event.getRawX();
                        revealY = event.getRawY();
                        changeTheme(themeAt(idx));
                    } else if (!aborted) {
                        int idx = themeGroup.indexAt(event.getX());
                        revealX = event.getRawX();
                        revealY = event.getRawY();
                        changeTheme(themeAt(idx));
                    }
                    dragging = false;
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    ui.removeCallbacks(arm);
                    endLift();
                    dragging = false;
                    aborted = false;
                    pillFollowing = false;
                    updateThemeSegments();
                    return true;
                }
                default:
                    return false;
            }
        }

        private void endLift() {
            if (themeGroup != null) {
                themeGroup.setLifted(false);
            }
        }

        void release() {
            ui.removeCallbacks(arm);
            dragging = false;
            pillFollowing = false;
        }
    }

    /**
     * 不重建 Activity：截屏 → 换主题上下文 → 重新 inflate → 圆形揭幕。
     *
     * <p>深色切换最容易出问题的不是重建本身，而是重建过程中露出的那一帧：
     * {@code setContentView} 之后窗口背景还是旧主题的 windowBackground，
     * 卡片缝隙、列表留白会闪一下白底；截图稍慢（PixelCopy 排队等合成）还会直接跳变。
     * 所以先把旧画面贴到 DecorView 最上层当幕布，再动内容——
     * 幕布以触点为中心圆形揭开，圈内已经是完整的新界面，用户只会看到过渡。
     */
    private void rebuildUi() {
        if (rebuilding) {
            return;
        }
        rebuilding = true;
        stopPulse();
        removeCurtain();
        // 快照必须在换视图之前抓：滚动位置、二级页、输入草稿都只存在于旧视图上
        final UiSnapshot snapshot = snapshotUi();
        final int fromStatus = getWindow().getStatusBarColor();
        final int fromNav = getWindow().getNavigationBarColor();
        final int oldSurface = windowSurfaceColor();
        // 换肤动画的圆心：点在哪儿就从哪儿绽开。必须在换视图前取，旧控件的坐标才有意义
        final float[] origin = revealOrigin();
        final boolean[] handled = {false};

        final ShotCallback apply = shot -> {
            if (handled[0]) {
                return;
            }
            handled[0] = true;

            // 1) 旧画面先盖住整个窗口（含状态栏区域），后面怎么改都看不见
            final CurtainView curtain = addCurtain(shot, oldSurface);

            // 2) 换主题上下文并重建内容
            buildThemeContext();
            hyper = miuixUi();
            try {
                setContentView(inflateContent());
            } catch (Throwable t) {
                // 极端情况下 Miuix 布局不可用：退回 MD3，别让界面留在空窗
                uiPrefs.edit().putString(KEY_UI_STYLE, UI_MD3).apply();
                hyper = false;
                setContentView(LayoutInflater.from(themeCtx)
                        .inflate(R.layout.activity_main, null));
                toast(R.string.ui_switch_failed);
            }

            // 3) 窗口底色跟着换，幕布揭开后露出的必须是新底色
            getWindow().setBackgroundDrawable(new ColorDrawable(windowSurfaceColor()));

            bindViews();
            bindListeners();
            updateThemeSegments();
            /*
             * 重建视图会把代码里设的东西全部丢掉：色点的实心圆背景、开关的强调色 tint。
             * 这里必须重新套一遍，否则切完日夜或换完界面风格后「主题配色」会整排变空白。
             */
            View rebuilt = findViewById(android.R.id.content);
            if (rebuilt != null) {
                tintSwitches(rebuilt);
            }
            bindAccentRow();
            /*
             * 重新 inflate 后二级页本来就都是 GONE，这里只需要把标志位归零，
             * 让 applyUiSnapshot 里的 openDetail 能重新打开；不再直接把用户踢回列表页。
             */
            detailOpen = false;
            rebuildQrListIfNeeded();
            restoreState();
            applyUiSnapshot(snapshot);
            restartAutoTimer();


            // 4) 幕布从触点向外揭开，新界面同步淡入，系统栏一起过渡
            animateContentIn();
            animateSystemBars(fromStatus, fromNav);
            // 等新界面画出第一帧再揭：否则圈里是窗口底色，深色下就是「闪黑」
            revealAfterFirstDraw(curtain, origin[0], origin[1]);
            rebuilding = false;

            /*
             * 重建期间用户又选了别的主题：等本次过渡播完再补跑最后一次。
             * 不能在这里立刻重建——会把刚起的揭示打断，幕布停半路遮住整屏。
             */
            final String queued = pendingTheme;
            pendingTheme = null;
            if (queued != null && !queued.equals(themeMode())) {
                ui.postDelayed(() -> changeTheme(queued), FADE_MS + 60);
            }
        };

        captureScreen(apply);
    }

    /**
     * 取换肤动画圆心（窗口坐标）。
     *
     * <p>点击/拖动结束时记的是屏幕坐标，这里换算成 DecorView 坐标；
     * 系统触发（例如跟随系统昼夜切换）没有触点，就用主题控件中心，
     * 控件不可见时退回屏幕中心。
     */
    private float[] revealOrigin() {
        View decor = getWindow().getDecorView();
        int[] dloc = new int[2];
        decor.getLocationOnScreen(dloc);
        float x = revealX;
        float y = revealY;
        revealX = -1f;
        revealY = -1f;
        if (x < 0f || y < 0f) {
            if (themeGroup != null && themeGroup.isShown()) {
                int[] loc = new int[2];
                themeGroup.getLocationOnScreen(loc);
                x = loc[0] + themeGroup.getWidth() / 2f;
                y = loc[1] + themeGroup.getHeight() / 2f;
            } else {
                x = dloc[0] + decor.getWidth() / 2f;
                y = dloc[1] + decor.getHeight() / 2f;
            }
        }
        return new float[]{x - dloc[0], y - dloc[1]};
    }

    /**
     * 把揭示圆心对齐到「滑块（胶囊）最终落点」的中心。
     *
     * <p>原先用的是 ACTION_UP 的手指坐标：拖动时手指早就偏离了最终吸附的格子，
     * 甚至连点两下也会让圆心停在上一格，观感就是「动画没对齐滑块」。
     * 胶囊位置是可以算出来的，直接按格心定位。
     */
    private void setRevealAtSegment(int index) {
        if (themeGroup == null || !themeGroup.isShown()) {
            return;
        }
        int padL = themeGroup.getPaddingLeft();
        int padR = themeGroup.getPaddingRight();
        float inner = themeGroup.getWidth() - padL - padR;
        if (inner <= 0f) {
            return;
        }
        int clamped = Math.max(0, Math.min(SegmentGroup.COUNT - 1, index));
        float cell = inner / SegmentGroup.COUNT;
        int[] loc = new int[2];
        themeGroup.getLocationOnScreen(loc);
        revealX = loc[0] + padL + (clamped + 0.5f) * cell;
        revealY = loc[1] + themeGroup.getHeight() / 2f;
    }

    /** 以某个控件的中心作为揭示圆心（配色色点用）。 */
    private void setRevealAtView(View anchor) {
        if (anchor == null) {
            return;
        }
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        revealX = loc[0] + anchor.getWidth() / 2f;
        revealY = loc[1] + anchor.getHeight() / 2f;
    }

    /** 连点切换时，上一轮幕布可能还在揭开：先摘掉，避免两张叠在一起变暗。 */
    private void removeCurtain() {
        if (curtainReveal != null) {
            curtainReveal.cancel();
            curtainReveal = null;
        }
        ViewGroup decor = (ViewGroup) getWindow().getDecorView();
        View old = decor.findViewWithTag(CURTAIN_TAG);
        if (old != null) {
            old.animate().cancel();
            decor.removeView(old);
            disposeCurtain(old);
        }
    }

    /**
     * 释放幕布持有的位图。
     *
     * <p>整屏截图是 ARGB_8888，1080×2400 约 10MB。换一次肤就分配一张，等 GC 回收太被动，
     * 连续切换时很容易在切换瞬间抖一下；这里在幕布离屏后立刻 recycle。
     */
    private void disposeCurtain(View curtain) {
        if (curtain instanceof CurtainView) {
            ((CurtainView) curtain).release();
        }
    }

    /**
     * 把旧画面贴到 DecorView 最上层（DecorView 是 FrameLayout，能盖住系统栏背景）。
     * 截图拿不到时用旧主题底色兜底，至少还是「旧色 → 新色」的渐变，而不是硬切。
     */
    private CurtainView addCurtain(Bitmap shot, int fallbackColor) {
        ViewGroup decor = (ViewGroup) getWindow().getDecorView();
        CurtainView curtain = new CurtainView(this);
        if (shot != null) {
            curtain.setShot(shot);
        } else {
            curtain.setFallbackColor(fallbackColor);
        }
        curtain.setTag(CURTAIN_TAG);
        // 过渡期间吞掉点击，避免连点把页签状态切乱
        curtain.setClickable(true);
        decor.addView(curtain, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return curtain;
    }

    /**
     * 旧画面从触点向外「绽开」：圆形裁剪半径从 0 涨到最远角距离，
     * 圈内已经是新界面，圈外还是旧截图——视觉上是新主题从指尖长出来，
     * 比整屏淡入更有方向感，也彻底避开换肤中途的底色闪白。
     */
    private void revealCurtain(final CurtainView curtain, float cx, float cy) {
        if (curtain == null) {
            return;
        }
        if (!curtain.hasShot()) {
            // 截图没拿到（极少数）：没有像素可挖洞，退化成整体淡出，别硬做圆形揭示
            curtainReveal = ValueAnimator.ofFloat(1f, 0f);
            curtainReveal.setDuration(FADE_MS);
            curtainReveal.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
            curtainReveal.addUpdateListener(a -> curtain.setAlpha((float) a.getAnimatedValue()));
            curtainReveal.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    ViewGroup parent = (ViewGroup) curtain.getParent();
                    if (parent != null) {
                        parent.removeView(curtain);
                    }
                    disposeCurtain(curtain);
                    curtainReveal = null;
                }
            });
            curtainReveal.start();
            return;
        }
        final int w = curtain.getWidth();
        final int h = curtain.getHeight();
        if (w <= 0 || h <= 0) {
            ViewGroup parent = (ViewGroup) curtain.getParent();
            if (parent != null) {
                parent.removeView(curtain);
            }
            disposeCurtain(curtain);
            return;
        }
        final float ox = Math.max(0f, Math.min(w, cx));
        final float oy = Math.max(0f, Math.min(h, cy));
        curtain.setOrigin(ox, oy);
        final float maxR = (float) Math.hypot(Math.max(ox, w - ox), Math.max(oy, h - oy));

        curtainReveal = ValueAnimator.ofFloat(0f, 1f);
        curtainReveal.setDuration(FADE_MS);
        // 起手快、收尾缓：前 70% 把大面积铺开，最后一段只在四角收边
        curtainReveal.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        curtainReveal.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            curtain.setReveal(maxR * t);
        });
        curtainReveal.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                ViewGroup parent = (ViewGroup) curtain.getParent();
                if (parent != null) {
                    parent.removeView(curtain);
                }
                disposeCurtain(curtain);
                curtainReveal = null;
            }
        });
        curtainReveal.start();
    }

    /**
     * 新界面入场。
     *
     * <p>3.0.1 起不再对新内容做整层 alpha / 缩放：对 {@code android.R.id.content} 这种根
     * ViewGroup 动透明度，等于每帧给整屏申请一张离屏层再合成，是换肤卡顿的主要来源之一。
     * 揭示圈本身已经把「旧 → 新」的过渡表达清楚了，这里只负责把可能残留的动画值归位。
     */
    private void animateContentIn() {
        View content = findViewById(android.R.id.content);
        if (content == null) {
            return;
        }
        content.animate().cancel();
        content.setAlpha(1f);
        content.setScaleX(1f);
        content.setScaleY(1f);
    }

    /**
     * 旧画面幕布：整张截图铺满，圆心处挖一个半径可变的透明洞。
     *
     * <p>用离屏层 + {@link PorterDuff.Mode#CLEAR} 挖洞，而不是 {@link Canvas#clipPath}：
     * 硬件加速下任意路径裁剪在部分老设备上会被忽略（表现为「不淡出、到点直接跳」），
     * 而 saveLayer + CLEAR 是 HWUI 稳定支持的能力，低端机也能拿到同样的效果。
     */
    /**
     * 换肤幕布：把旧界面截图铺满整屏，圆心处挖一个半径可变的洞。
     *
     * <p>3.0.1 换了实现：原来是 {@code saveLayer + PorterDuff.CLEAR}，等于每帧都要申请
     * 一张全屏离屏层再合成，中低端机上就是稳定掉帧。现在用 {@link BitmapShader} 提供像素、
     * 用「外框矩形 + 内圆」的奇偶填充路径一次画出来——单次 drawPath，没有离屏层。
     *
     * <p>截图拿不到时（极少数）退化成纯色 + 整体淡出，不再假装还能挖洞。
     */
    private static final class CurtainView extends View {
        private final Paint shotPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint solidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path cutout = new Path();
        private Bitmap bitmap;
        private float cx;
        private float cy;
        /** 负数表示不挖洞（整块铺满）。 */
        private float radius = -1f;

        CurtainView(Context context) {
            super(context);
            solidPaint.setColor(0xFF000000);
        }

        void setShot(Bitmap shot) {
            bitmap = shot;
            if (shot != null) {
                shotPaint.setShader(new BitmapShader(shot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                applyShaderMatrix(getWidth(), getHeight());
            }
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            applyShaderMatrix(w, h);
        }

        /** 截图可能是半分辨率的，按视图尺寸把 shader 放回去，避免只画到左上角。 */
        private void applyShaderMatrix(int viewW, int viewH) {
            Shader shader = shotPaint.getShader();
            if (shader == null || bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0
                    || viewW <= 0 || viewH <= 0) {
                return;
            }
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setScale(viewW / (float) bitmap.getWidth(), viewH / (float) bitmap.getHeight());
            shader.setLocalMatrix(matrix);
        }

        void setFallbackColor(int color) {
            solidPaint.setColor(color);
            invalidate();
        }

        boolean hasShot() {
            return bitmap != null && !bitmap.isRecycled();
        }

        void setOrigin(float x, float y) {
            cx = x;
            cy = y;
        }

        void setReveal(float r) {
            radius = r;
            invalidate();
        }

        /** 释放截图。离屏后不再绘制，recycle 是安全的。 */
        void release() {
            shotPaint.setShader(null);
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
            bitmap = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (!hasShot()) {
                canvas.drawRect(0f, 0f, w, h, solidPaint);
                return;
            }
            if (radius < 0f) {
                // 还没开始揭示：整张铺满
                canvas.drawRect(0f, 0f, w, h, shotPaint);
                return;
            }
            if (radius <= 0f) {
                // 半径为 0：整张都还在
                canvas.drawRect(0f, 0f, w, h, shotPaint);
                return;
            }
            cutout.reset();
            cutout.setFillType(Path.FillType.EVEN_ODD);
            cutout.addRect(0f, 0f, w, h, Path.Direction.CW);
            cutout.addCircle(cx, cy, radius, Path.Direction.CW);
            canvas.drawPath(cutout, shotPaint);
        }
    }

    /** 语言切换后列表文案需要按新语言重算。 */
    private void rebuildQrListIfNeeded() {
        if (qrOptions != null) {
            buildQrOptions();
        }
        updateLanguageDesc();
    }

    private void restoreState() {
        if (!configured()) {
            showNotConfigured();
            selectTab(TAB_SETTINGS, false);
        } else if (!isOnline() && !testMode()) {
            showOffline();
            selectTab(tab, false);
        } else if (sLastBitmap != null) {
            showBitmap(sLastBitmap, false);
            if (sLastQrText != null) {
                showResult(sLastQrText, false);
            }
            selectTab(tab, false);
        } else if (expired) {
            showExpired();
            selectTab(tab, false);
        } else {
            showIdle();
            selectTab(tab, false);
        }
    }

    /**
     * 取当前窗口画面。
     *
     * <p>先走同步 {@link View#draw(Canvas)}：本界面没有 SurfaceView / TextureView，
     * 一次软件绘制通常 5–10ms 就能拿到，深色切换时不会像 PixelCopy 那样排队等合成
     * （等不到就只能超时降级成硬切，这正是之前「深色切换不平滑」的根因）。
     * 绘制失败再退到 PixelCopy，900ms 超时兜底，并保证回调只触发一次。
     */
    private void captureScreen(final ShotCallback onReady) {
        final View decor = getWindow().getDecorView();
        final int w = decor.getWidth();
        final int h = decor.getHeight();
        if (w <= 0 || h <= 0) {
            onReady.onShot(null);
            return;
        }

        /*
         * 半分辨率截图：幕布只在揭示的 400ms 里可见，缩放后的差别肉眼看不出来，
         * 但绘制量、内存和每帧贴图带宽都省 4 倍——这是点下去那一瞬间的手感来源。
         */
        final Bitmap shot = Bitmap.createBitmap(Math.max(1, w / 2), Math.max(1, h / 2),
                Bitmap.Config.ARGB_8888);
        if (drawInto(decor, shot, w, h)) {
            onReady.onShot(shot);
            return;
        }
        shot.recycle();

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            onReady.onShot(null);
            return;
        }
        final Bitmap async = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final AtomicBoolean done = new AtomicBoolean(false);
        final Runnable timeout = () -> {
            if (done.compareAndSet(false, true)) {
                async.recycle();
                onReady.onShot(null);
            }
        };
        ui.postDelayed(timeout, 900);
        try {
            PixelCopy.request(getWindow(), async, result -> {
                if (!done.compareAndSet(false, true)) {
                    return;
                }
                ui.removeCallbacks(timeout);
                if (result == PixelCopy.SUCCESS) {
                    onReady.onShot(async);
                } else {
                    async.recycle();
                    onReady.onShot(null);
                }
            }, ui);
        } catch (Throwable ignored) {
            if (done.compareAndSet(false, true)) {
                ui.removeCallbacks(timeout);
                async.recycle();
                onReady.onShot(null);
            }
        }
    }

    /** 把 view（按 targetW×targetH 布局）画进可能更小的位图里。 */
    private boolean drawInto(View view, Bitmap target, int targetW, int targetH) {
        try {
            Canvas canvas = new Canvas(target);
            if (target.getWidth() != targetW || target.getHeight() != targetH) {
                canvas.scale(target.getWidth() / (float) targetW,
                        target.getHeight() / (float) targetH);
            }
            view.draw(canvas);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void animateSystemBars(int fromStatus, int fromNav) {
        final int target = windowSurfaceColor();
        final ArgbEvaluator evaluator = new ArgbEvaluator();
        final boolean[] iconsApplied = {false};
        // 每帧都调 setStatusBarColor 等于每帧发一次窗口事务；量化到 20 段够顺滑也够省
        final int[] lastStep = {-1};

        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(FADE_MS);
        animator.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        animator.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            int step = Math.round(t * 20f);
            if (step != lastStep[0]) {
                lastStep[0] = step;
                getWindow().setStatusBarColor((Integer) evaluator.evaluate(t, fromStatus, target));
                getWindow().setNavigationBarColor((Integer) evaluator.evaluate(t, fromNav, target));
            }
            if (!iconsApplied[0] && t >= 0.5f) {
                iconsApplied[0] = true;
                applySystemBarIcons();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                // 落最终值：插值误差别把底色停在中间灰
                getWindow().setStatusBarColor(target);
                getWindow().setNavigationBarColor(target);
                applySystemBarIcons();
            }
        });
        animator.start();
    }

    /** 浅色主题下把状态栏/导航栏图标切成深色，避免图标与背景同色。 */
    private void applySystemBarIcons() {
        int flags = 0;
        if (!isNight()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    // ------------------------------------------------------------ 底部导航

    private void selectTab(int index) {
        selectTab(index, true);
    }

    private void selectTab(int index, boolean animate) {
        final View[] pages = {pageHome, pageStatus, pageSearch, pageSettings};
        if (index < 0 || index >= pages.length) {
            index = TAB_HOME;
        }
        final int previousTab = tab;
        tab = index;
        ui.post(this::refreshStatusRow);
        if (index == TAB_HOME && detailOpen) {
            closeDetail(false);
        }
        if (index != TAB_SEARCH && songDetailShowing) {
            closeSongDetail(false);
        }
        final View in = pages[index];
        View found = null;
        for (View page : pages) {
            if (page != in && page.getVisibility() == View.VISIBLE) {
                found = page;
                break;
            }
        }
        final View out = found;
        final int token = ++pageSeq;
        final int dir = index > previousTab ? 1 : -1;

        if (!animate) {
            for (View page : pages) {
                if (page == in) {
                    continue;
                }
                page.setVisibility(View.GONE);
                page.setAlpha(1f);
                page.setTranslationY(0f);
                page.setTranslationX(0f);
                page.setScaleX(1f);
                page.setScaleY(1f);
            }
            in.setVisibility(View.VISIBLE);
            in.setAlpha(1f);
            in.setTranslationY(0f);
            in.setTranslationX(0f);
            in.setScaleX(1f);
            in.setScaleY(1f);
        } else if (hyper) {
            // HyperOS：左右推移 + 轻微缩放，进出方向相反
            in.setVisibility(View.VISIBLE);
            in.setAlpha(0f);
            in.setTranslationX(dir * dp(34));
            in.setScaleX(0.97f);
            in.setScaleY(0.97f);
            in.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(320)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
            if (out != null && out.getVisibility() == View.VISIBLE) {
                out.animate()
                        .alpha(0f)
                        .translationX(-dir * dp(22))
                        .scaleX(0.98f)
                        .scaleY(0.98f)
                        .setDuration(220)
                        .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                        .withEndAction(() -> {
                            if (token != pageSeq) {
                                return;
                            }
                            out.setVisibility(View.GONE);
                            out.setAlpha(1f);
                            out.setTranslationX(0f);
                            out.setScaleX(1f);
                            out.setScaleY(1f);
                        })
                        .start();
            }
        } else {
            in.setVisibility(View.VISIBLE);
            in.setAlpha(0f);
            in.setTranslationX(0f);
            in.setTranslationY(dp(12));
            in.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(240)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            if (out != null && out.getVisibility() == View.VISIBLE) {
                out.animate()
                        .alpha(0f)
                        .translationY(dp(-8))
                        .setDuration(150)
                        .withEndAction(() -> {
                            if (token != pageSeq) {
                                return;
                            }
                            out.setVisibility(View.GONE);
                            out.setAlpha(1f);
                            out.setTranslationY(0f);
                        })
                        .start();
            }
        }
        updateNav(index);
        ui.removeCallbacks(statusTick);
        if (index == TAB_STATUS) {
            loadStatus(false);
        }
        if (index == TAB_SEARCH) {
            loadSearchLibrary(false);
        } else {
            hideSearchKeyboard();
        }
    }

    private void updateNav(int index) {
        final View[] inds = {indHome, indStatus, indSearch, indSettings};
        final ImageView[] icons = {iconHome, iconStatus, iconSearch, iconSettings};
        final TextView[] labels = {labelHome, labelStatus, labelSearch, labelSettings};
        final int[] onIcons = {R.drawable.ic_image, R.drawable.ic_server,
                R.drawable.ic_search, R.drawable.ic_settings};
        final int[] offIcons = {R.drawable.ic_image_outline, R.drawable.ic_server_outline,
                R.drawable.ic_search_outline, R.drawable.ic_settings_outline};

        boolean hyperStyle = hyper;
        /*
         * 选中指示器也跟强调色：取 18% 透明的强调色铺一层，深浅色下都能透出导航栏底色。
         * 之前用的是固定的 secondary_container / primary_container，换配色后会与图标撞色。
         */
        int indicatorFill = (accent() & 0x00FFFFFF) | 0x2E000000;
        for (View indicator : inds) {
            indicator.setBackground(accentPill(indicatorFill));
        }
        int activeTint = hyperStyle ? accent() : color(R.color.on_secondary_container);
        int inactiveTint = color(R.color.on_surface_variant);
        int activeLabel = hyperStyle ? accent() : color(R.color.on_surface);
        int inactiveLabel = color(R.color.on_surface_variant);
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        Typeface normal = Typeface.create("sans-serif", Typeface.NORMAL);

        for (int i = 0; i < inds.length; i++) {
            boolean on = i == index;
            View ind = inds[i];
            if (on) {
                if (ind.getVisibility() != View.VISIBLE || ind.getAlpha() < 1f) {
                    ind.setVisibility(View.VISIBLE);
                    ind.setAlpha(0f);
                    ind.setScaleX(hyperStyle ? 0.3f : 0.7f);
                    ind.animate()
                            .alpha(1f)
                            .scaleX(1f)
                            .setDuration(hyperStyle ? 300 : 220)
                            .setInterpolator(hyperStyle
                                    ? new android.view.animation.OvershootInterpolator(1.6f)
                                    : new DecelerateInterpolator())
                            .start();
                }
            } else if (ind.getVisibility() == View.VISIBLE) {
                ind.animate()
                        .alpha(0f)
                        .scaleX(0.3f)
                        .setDuration(hyperStyle ? 160 : 120)
                        .withEndAction(() -> ind.setVisibility(View.INVISIBLE))
                        .start();
            }
            icons[i].setImageResource(on ? onIcons[i] : offIcons[i]);
            icons[i].setColorFilter(on ? activeTint : inactiveTint);
            labels[i].setTextColor(on ? activeLabel : inactiveLabel);
            labels[i].setTypeface(on ? medium : normal);
        }
        // Miuix 的大标题只在主页出现：设置页/状态页自带 30sp 页标题，
        // 两个叠在一起会连着出现两行同样大小的黑体字。
        if (appbarTitle != null) {
            appbarTitle.setVisibility(hyper && index != TAB_HOME ? View.GONE : View.VISIBLE);
        }
        View activeLabelView = labels[index];
        activeLabelView.setAlpha(0.4f);
        activeLabelView.animate().alpha(1f).setDuration(200).start();
    }

    // ------------------------------------------------------------ 服务器状态

    private void setupStatusViews() {
        pageStatus = findViewById(R.id.page_status);
        statusList = findViewById(R.id.status_list);
        statusVerdict = findViewById(R.id.status_verdict);
        statusSummary = findViewById(R.id.status_summary);
        statusUpdated = findViewById(R.id.status_updated);
        statusBroadcast = findViewById(R.id.status_broadcast);
        btnStatusRefresh = findViewById(R.id.btn_status_refresh);
        statusProgress = findViewById(R.id.status_progress);
    }

    private void loadStatus(boolean force) {
        if (statusLoading) {
            return;
        }
        if (!force && statusSnapshot != null
                && System.currentTimeMillis() - statusFetchedAt < 30000L) {
            renderStatus();
            return;
        }
        if (!isOnline()) {
            showStatusError();
            return;
        }
        statusLoading = true;
        statusProgress.setVisibility(View.VISIBLE);
        if (statusSnapshot == null) {
            statusVerdict.setText(R.string.status_loading);
            statusVerdict.setTextColor(color(R.color.on_surface));
            statusSummary.setText(R.string.status_sub);
            statusUpdated.setText("");
        }
        statusNet.execute(() -> {
            StatusClient.Snapshot snapshot = null;
            try {
                snapshot = StatusClient.fetch();
            } catch (Throwable ignored) {
            }
            final StatusClient.Snapshot result = snapshot;
            ui.post(() -> {
                statusLoading = false;
                statusProgress.setVisibility(View.GONE);
                if (result == null) {
                    showStatusError();
                    return;
                }
                statusSnapshot = result;
                statusFetchedAt = System.currentTimeMillis();
                renderStatus();
                ui.removeCallbacks(statusTick);
                if (tab == TAB_STATUS) {
                    ui.postDelayed(statusTick, 60000L);
                }
            });
        });
    }

    private void renderStatus() {
        StatusClient.Snapshot snapshot = statusSnapshot;
        if (snapshot == null) {
            return;
        }
        statusVerdict.setText(verdictLabel(snapshot.verdict));
        statusVerdict.setTextColor(verdictColor(snapshot.verdict));
        statusSummary.setText(snapshot.summary.isEmpty()
                ? snapshot.verdictText : snapshot.summary);
        statusUpdated.setText(str(R.string.status_updated).replace("%1$s",
                clock(snapshot.updatedAt)));

        if (snapshot.broadcast.isEmpty()) {
            statusBroadcast.setVisibility(View.GONE);
        } else {
            statusBroadcast.setVisibility(View.VISIBLE);
            statusBroadcast.setText(str(R.string.status_broadcast)
                    .replace("%1$s", snapshot.broadcast));
        }

        statusList.removeAllViews();
        for (StatusClient.Service service : snapshot.services) {
            statusList.addView(statusRow(service));
        }
        if (!snapshot.services.isEmpty()) {
            TextView footer = new TextView(themeCtx);
            footer.setTextSize(11);
            footer.setTextColor(color(R.color.on_surface_variant));
            StringBuilder text = new StringBuilder();
            if (!snapshot.loadText.isEmpty() || !snapshot.volatilityText.isEmpty()) {
                text.append(str(R.string.status_load)
                        .replace("%1$s", snapshot.loadText.isEmpty() ? "—" : snapshot.loadText)
                        .replace("%2$s", snapshot.volatilityText.isEmpty() ? "—" : snapshot.volatilityText));
            }
            if (text.length() > 0) {
                text.append("\n");
            }
            text.append(str(R.string.status_reports)
                    .replace("%1$d", String.valueOf(snapshot.anomalyCount))
                    .replace("%2$d", String.valueOf(snapshot.normalCount)));
            footer.setText(text.toString());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) dp(12);
            statusList.addView(footer, lp);
        }
    }

    private View statusRow(StatusClient.Service service) {
        int stateColor = stateColor(service.state);

        LinearLayout row = new LinearLayout(themeCtx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(drawable(R.drawable.bg_item));
        row.setPadding((int) dp(14), (int) dp(12), (int) dp(14), (int) dp(12));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = (int) dp(8);
        row.setLayoutParams(rowParams);

        View dot = new View(themeCtx);
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        shape.setColor(stateColor);
        dot.setBackground(shape);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams((int) dp(9), (int) dp(9));
        dotParams.rightMargin = (int) dp(10);
        row.addView(dot, dotParams);

        LinearLayout column = new LinearLayout(themeCtx);
        column.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(themeCtx);
        name.setText(service.name.isEmpty() ? service.key : service.name);
        name.setTextSize(15);
        name.setTextColor(color(R.color.on_surface));
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        column.addView(name);

        String sub = str(stateLabel(service.state));
        if (!service.duration.isEmpty()) {
            sub = sub + " · " + service.duration;
        }
        TextView state = new TextView(themeCtx);
        state.setText(sub);
        state.setTextSize(12);
        state.setTextColor(stateColor);
        LinearLayout.LayoutParams stateParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        stateParams.topMargin = (int) dp(2);
        column.addView(state, stateParams);
        row.addView(column, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView latency = new TextView(themeCtx);
        latency.setTextSize(12);
        latency.setTextColor(color(R.color.on_surface_variant));
        latency.setText(service.latency == null
                ? str(R.string.status_latency_none)
                : str(R.string.status_latency).replace("%1$d",
                String.valueOf(service.latency)));
        LinearLayout.LayoutParams latencyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        latencyParams.leftMargin = (int) dp(10);
        row.addView(latency, latencyParams);
        return row;
    }

    private void showStatusError() {
        statusProgress.setVisibility(View.GONE);
        statusVerdict.setText(R.string.status_error);
        statusVerdict.setTextColor(color(R.color.status_error));
        statusSummary.setText(R.string.status_error_detail);
        statusUpdated.setText("");
        statusBroadcast.setVisibility(View.GONE);
        statusList.removeAllViews();
    }

    private int verdictColor(String verdict) {
        switch (verdict) {
            case "normal":
                return color(R.color.status_ok);
            case "recovering":
            case "degraded":
                return color(R.color.status_warn);
            case "outage":
                return color(R.color.status_error);
            case "maintenance":
                return color(R.color.status_maint);
            default:
                return color(R.color.status_unknown);
        }
    }

    private int verdictLabel(String verdict) {
        switch (verdict) {
            case "normal":
                return R.string.verdict_normal;
            case "recovering":
                return R.string.verdict_recovering;
            case "degraded":
                return R.string.verdict_degraded;
            case "outage":
                return R.string.verdict_outage;
            case "maintenance":
                return R.string.verdict_maintenance;
            default:
                return R.string.verdict_nodata;
        }
    }

    private int stateColor(String state) {
        switch (state) {
            case "ok":
                return color(R.color.status_ok);
            case "degraded":
            case "recovering":
                return color(R.color.status_warn);
            case "down":
                return color(R.color.status_error);
            case "maintenance":
                return color(R.color.status_maint);
            default:
                return color(R.color.status_unknown);
        }
    }

    private int stateLabel(String state) {
        switch (state) {
            case "ok":
                return R.string.state_ok;
            case "down":
                return R.string.state_down;
            case "degraded":
                return R.string.state_degraded;
            case "recovering":
                return R.string.state_recovering;
            case "maintenance":
                return R.string.state_maintenance;
            default:
                return R.string.state_nodata;
        }
    }

    private String clock(long millis) {
        return new java.text.SimpleDateFormat("HH:mm",
                java.util.Locale.getDefault()).format(new java.util.Date(millis));
    }

    // ------------------------------------------------------------ Shizuku

    private void bindShizuku() {
        findViewById(R.id.row_shizuku).setOnClickListener(v ->
                switchShizuku.setChecked(!switchShizuku.isChecked()));
        switchShizuku.setOnCheckedChangeListener((button, checked) -> {
            if (shizukuSyncing) {
                return;
            }
            if (checked) {
                if (needsNotificationPermission()) {
                    showNotificationRationale(true);
                    return;
                }
                ShizukuKeepAlive.setEnabled(this, true);
                enableShizuku(false);
            } else {
                disableShizuku();
            }
        });

        try {
            shizukuPermissionListener = (requestCode, grantResult) -> {
                if (requestCode != ShizukuKeepAlive.REQUEST_CODE) {
                    return;
                }
                ui.post(() -> {
                    if (grantResult == PackageManager.PERMISSION_GRANTED) {
                        applyShizuku(false);
                    } else {
                        ShizukuKeepAlive.setEnabled(this, false);
                        setShizukuSwitch(false);
                        toast(R.string.shizuku_denied);
                    }
                });
            };
            Shizuku.addRequestPermissionResultListener(shizukuPermissionListener);
        } catch (Throwable t) {
            shizukuPermissionListener = null;
        }

        try {
            // sticky：服务已在运行时立即回调，用户中途启动 Shizuku 也会收到
            shizukuBinderListener = () -> ui.post(this::onShizukuReady);
            Shizuku.addBinderReceivedListenerSticky(shizukuBinderListener,
                    new Handler(Looper.getMainLooper()));
            shizukuDeadListener = () -> ui.post(this::syncShizukuSwitchState);
            Shizuku.addBinderDeadListener(shizukuDeadListener,
                    new Handler(Looper.getMainLooper()));
        } catch (Throwable ignored) {
        }

        // 上次已开启：启动时静默重放一次（白名单可能被系统清掉）
        if (ShizukuKeepAlive.enabled(this)) {
            onShizukuReady();
        }
    }

    /** Shizuku 服务连上了：已开启的用户自动补一次设置。 */
    private void onShizukuReady() {
        if (!ShizukuKeepAlive.enabled(this)) {
            syncShizukuSwitchState();
            return;
        }
        if (!ShizukuKeepAlive.available()) {
            return;
        }
        if (!ShizukuKeepAlive.granted()) {
            // 授权被撤销：开关跟着关掉，等用户重新开启
            setShizukuSwitch(false);
            return;
        }
        if (!shizukuAppliedOnce) {
            applyShizuku(true);
        }
    }

    private void syncShizukuSwitchState() {
        if (!ShizukuKeepAlive.enabled(this)) {
            setShizukuSwitch(false);
            return;
        }
        if (!ShizukuKeepAlive.available()) {
            // 服务断开时保持开关，重新连上会自动重放
            return;
        }
        setShizukuSwitch(ShizukuKeepAlive.granted());
    }

    private void enableShizuku(boolean quiet) {
        if (!ShizukuKeepAlive.supported()) {
            if (!quiet) {
                toast(R.string.shizuku_unsupported);
            }
            setShizukuSwitch(false);
            return;
        }
        if (shizukuBusy) {
            return;
        }
        shizukuBusy = true;
        new Thread(() -> {
            // 冷启动时 provider 握手可能还没完成，先等一小会儿
            boolean ready = waitForShizuku(2500);
            ui.post(() -> {
                shizukuBusy = false;
                if (!ready) {
                    setShizukuSwitch(false);
                    if (!quiet) {
                        showShizukuMissing();
                    }
                    return;
                }
                if (!ShizukuKeepAlive.granted()) {
                    boolean sent = ShizukuKeepAlive.requestPermission();
                    if (sent) {
                        if (!quiet) {
                            toast(R.string.shizuku_request_sent);
                        }
                    } else {
                        setShizukuSwitch(false);
                        if (!quiet) {
                            toast(R.string.shizuku_denied);
                        }
                    }
                    return;
                }
                applyShizuku(quiet);
            });
        }, "shizuku-check").start();
    }

    private void disableShizuku() {
        ShizukuKeepAlive.setEnabled(this, false);
        setShizukuSwitch(false);
        new Thread(() -> {
            ShizukuKeepAlive.revert(this);
            ui.post(() -> {
                updateShizukuStatus();
                KeepAliveService.sync(this);
            });
        }, "shizuku-revert").start();
    }

    private boolean waitForShizuku(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (ShizukuKeepAlive.available()) {
                return true;
            }
            try {
                Thread.sleep(120);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return ShizukuKeepAlive.available();
    }

    private void applyShizuku(boolean quiet) {
        if (shizukuBusy) {
            return;
        }
        shizukuBusy = true;
        new Thread(() -> {
            ShizukuKeepAlive.Result result;
            try {
                result = ShizukuKeepAlive.apply(this);
            } catch (Throwable t) {
                result = new ShizukuKeepAlive.Result();
            }
            final ShizukuKeepAlive.Result outcome = result;
            ui.post(() -> {
                shizukuBusy = false;
                boolean ok = outcome.ok();
                if (ok) {
                    ShizukuKeepAlive.setEnabled(this, true);
                    shizukuAppliedOnce = true;
                } else {
                    // 失败不清掉用户设置：服务重连或回到前台时自动重试一次
                    shizukuAppliedOnce = false;
                }
                setShizukuSwitch(ShizukuKeepAlive.enabled(this));
                updateShizukuStatus();
                KeepAliveService.sync(this);
                if (outcome.needsSystemDialog) {
                    if (!quiet) {
                        promptSystemWhitelist();
                    }
                    return;
                }
                if (quiet) {
                    return;
                }
                if (ok && outcome.partial()) {
                    toast(R.string.shizuku_partial);
                } else if (ok) {
                    toast(R.string.shizuku_applied);
                } else if (outcome.executed) {
                    toast(R.string.shizuku_verify_failed);
                } else {
                    toast(R.string.shizuku_failed);
                }
            });
        }, "shizuku-apply").start();
    }

    /** 刷新「系统白名单」这一行，用户能直接看到是否真的生效。 */
    private void updateShizukuStatus() {
        if (shizukuStatus == null) {
            return;
        }
        boolean whitelisted = ShizukuKeepAlive.isWhitelisted(this);
        shizukuStatus.setText(whitelisted
                ? R.string.shizuku_status_on : R.string.shizuku_status_off);
        shizukuStatus.setTextColor(color(whitelisted
                ? R.color.status_ok : R.color.on_surface_variant));
    }

    /** shell 通道写不进白名单时，改用系统自带的「忽略电池优化」授权。 */
    private void promptSystemWhitelist() {
        AlertDialog dialog = new AlertDialog.Builder(themeCtx)
                .setTitle(R.string.shizuku_system_title)
                .setMessage(R.string.shizuku_system_body)
                .setPositiveButton(R.string.shizuku_system_open,
                        (d, w) -> openBatteryOptimizationSettings())
                .setNegativeButton(R.string.shizuku_ok, null)
                .create();
        dialog.show();
        styleDialog(dialog);
    }

    /** 原生 Android 的电池优化入口：直连授权页 → 列表页 → 应用详情，逐级降级。 */
    private void openBatteryOptimizationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            return;
        } catch (Throwable ignored) {
            // 部分 ROM 拦掉了带 package 的直连页
        }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            return;
        } catch (Throwable ignored) {
            // 再降级
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            toast(R.string.shizuku_failed);
        }
    }

    /** 只在代码里改开关，不触发监听。 */
    private void setShizukuSwitch(boolean checked) {
        shizukuSyncing = true;
        switchShizuku.setChecked(checked);
        shizukuSyncing = false;
    }

    private void showShizukuMissing() {
        boolean installed = ShizukuKeepAlive.isInstalled(this, ShizukuKeepAlive.SHIZUKU_PKG)
                || ShizukuKeepAlive.isInstalled(this, ShizukuKeepAlive.SUI_PKG);
        AlertDialog.Builder builder = new AlertDialog.Builder(themeCtx)
                .setTitle(installed ? R.string.shizuku_not_running_title
                        : R.string.shizuku_missing_title)
                .setMessage(installed ? R.string.shizuku_not_running_body
                        : R.string.shizuku_not_installed_body);
        if (installed) {
            builder.setPositiveButton(R.string.shizuku_open, (d, w) -> openShizuku());
            builder.setNegativeButton(R.string.shizuku_ok, null);
        } else {
            builder.setPositiveButton(R.string.shizuku_ok, null);
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        styleDialog(dialog);
    }

    private void openShizuku() {
        String[] pkgs = {ShizukuKeepAlive.SHIZUKU_PKG, ShizukuKeepAlive.SUI_PKG};
        for (String pkg : pkgs) {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent == null) {
                continue;
            }
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Throwable ignored) {
            }
        }
        toast(R.string.shizuku_failed);
    }

    // ------------------------------------------------------------ 设置二级页

    private void openDetail(int which) {
        openDetail(which, true);
    }

    /**
     * @param animate false 用于换肤后按快照复位：此时整屏正在换肤揭示，
     *                再播一遍「二级页推入」会显得界面在抖
     */
    private void openDetail(int which, boolean animate) {
        if (detailOpen) {
            return;
        }
        detailOpen = true;
        int title = R.string.detail_connection_title;
        if (which == DETAIL_QR) {
            title = R.string.detail_qr_title;
        } else if (which == DETAIL_LANGUAGE) {
            title = R.string.detail_language_title;
        } else if (which == DETAIL_ABOUT) {
            title = R.string.detail_about_title;
        }
        detailTitle.setText(title);
        boolean qrSection = which == DETAIL_QR || which == DETAIL_CONNECTION;
        detailConnection.setVisibility(qrSection ? View.VISIBLE : View.GONE);
        detailQr.setVisibility(which == DETAIL_QR ? View.VISIBLE : View.GONE);
        detailLanguage.setVisibility(which == DETAIL_LANGUAGE ? View.VISIBLE : View.GONE);
        detailAbout.setVisibility(which == DETAIL_ABOUT ? View.VISIBLE : View.GONE);

        if (which == DETAIL_QR) {
            hideCustomEditor();
            buildQrOptions();
            inputToken.setText(prefs.getString(KEY_TOKEN, DEFAULT_TOKEN));
            hideTestResult();
        } else if (which == DETAIL_LANGUAGE) {
            buildLanguageOptions();
        } else if (which == DETAIL_ABOUT) {
            if (aboutVersionValue != null) {
                aboutVersionValue.setText(str(R.string.about_version_value)
                        .replace("%1$s", versionName())
                        .replace("%2$d", String.valueOf(currentVersionCode())));
            }
            if (aboutPackageValue != null) {
                aboutPackageValue.setText(getPackageName());
            }
        } else {
            inputToken.setText(prefs.getString(KEY_TOKEN, DEFAULT_TOKEN));
            hideTestResult();
        }

        settingsDetail.scrollTo(0, 0);
        settingsDetail.setVisibility(View.VISIBLE);
        if (!animate) {
            // 直接落位：新界面还在幕布下面，此时播入场动画只会让画面抖一下
            settingsDetail.setAlpha(1f);
            settingsDetail.setTranslationX(0f);
            settingsList.setAlpha(0f);
            settingsList.setTranslationX(0f);
            settingsList.setVisibility(View.GONE);
            return;
        }
        if (hyper) {
            // HyperOS：二级页从右侧整块推入，列表同时向左退让（视差）
            float width = getResources().getDisplayMetrics().widthPixels;
            settingsDetail.setAlpha(0.35f);
            settingsDetail.setTranslationX(width * 0.28f);
            settingsDetail.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
            settingsList.animate()
                    .alpha(0f)
                    .translationX(-dp(28))
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .withEndAction(() -> {
                        settingsList.setVisibility(View.GONE);
                        settingsList.setTranslationX(0f);
                    })
                    .start();
            return;
        }
        settingsDetail.setAlpha(0f);
        settingsDetail.setTranslationX(dp(24));
        settingsDetail.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        settingsList.animate()
                .alpha(0f)
                .setDuration(140)
                .withEndAction(() -> settingsList.setVisibility(View.GONE))
                .start();
    }

    private void closeDetail(boolean animate) {
        if (!detailOpen) {
            return;
        }
        detailOpen = false;
        hideCustomEditor();
        settingsList.setVisibility(View.VISIBLE);
        if (!animate) {
            settingsList.setAlpha(1f);
            settingsList.setTranslationX(0f);
            settingsDetail.setVisibility(View.GONE);
            return;
        }
        if (hyper) {
            float width = getResources().getDisplayMetrics().widthPixels;
            settingsList.setAlpha(0f);
            settingsList.setTranslationX(-dp(28));
            settingsList.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
            settingsDetail.animate()
                    .alpha(0f)
                    .translationX(width * 0.28f)
                    .setDuration(260)
                    .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                    .withEndAction(() -> settingsDetail.setVisibility(View.GONE))
                    .start();
            return;
        }
        settingsList.setAlpha(0f);
        settingsList.setTranslationX(-dp(16));
        settingsList.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(200)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        settingsDetail.animate()
                .alpha(0f)
                .translationX(dp(24))
                .setDuration(160)
                .withEndAction(() -> settingsDetail.setVisibility(View.GONE))
                .start();
    }

    private void toggleTokenVisibility() {
        tokenVisible = !tokenVisible;
        int selection = inputToken.getSelectionEnd();
        inputToken.setTransformationMethod(tokenVisible
                ? null : PasswordTransformationMethod.getInstance());
        if (selection > 0) {
            inputToken.setSelection(Math.min(selection, inputToken.getText().length()));
        }
        btnEye.setImageResource(tokenVisible
                ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
        btnEye.setContentDescription(str(tokenVisible ? R.string.token_hide : R.string.token_show));
    }

    // ------------------------------------------------------------ 解析服务选择

    private String qrMode() {
        String mode = uiPrefs.getString(KEY_QR_SERVICE, QR_AUTO);
        if (mode == null) {
            return QR_AUTO;
        }
        for (String id : QR_IDS) {
            if (id.equals(mode)) {
                return mode;
            }
        }
        if (mode.startsWith(QR_CUSTOM_PREFIX) && findCustom(mode) != null) {
            return mode;
        }
        return QR_AUTO;
    }

    // ------------------------------------------------------------ 自定义接口存储

    private JSONArray qrCustomList() {
        try {
            JSONArray array = new JSONArray(uiPrefs.getString(KEY_QR_LIST, "[]"));
            JSONArray clean = new JSONArray();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String url = item.optString("url", "").trim();
                String name = item.optString("name", "").trim();
                if (url.isEmpty() || name.isEmpty()) {
                    continue;
                }
                JSONObject kept = new JSONObject();
                kept.put("id", item.optString("id", QR_CUSTOM_PREFIX + System.currentTimeMillis() + i));
                kept.put("name", name);
                kept.put("url", url);
                clean.put(kept);
            }
            return clean;
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    private void saveQrCustomList(JSONArray array) {
        uiPrefs.edit().putString(KEY_QR_LIST, array.toString()).apply();
    }

    private JSONObject findCustom(String id) {
        JSONArray array = qrCustomList();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) {
                return item;
            }
        }
        return null;
    }

    /** 旧版的单条自定义地址迁移成列表项，避免升级后配置丢失。 */
    private void migrateLegacyCustomUrl() {
        String legacy = uiPrefs.getString(KEY_QR_CUSTOM_URL_LEGACY, "").trim();
        if (legacy.isEmpty()) {
            return;
        }
        JSONArray array = qrCustomList();
        boolean exists = false;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && legacy.equals(item.optString("url"))) {
                exists = true;
                break;
            }
        }
        if (!exists) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", QR_CUSTOM_PREFIX + System.currentTimeMillis());
                item.put("name", str(R.string.qr_default_custom));
                item.put("url", legacy);
            } catch (Throwable ignored) {
            }
            array.put(item);
            saveQrCustomList(array);
        }
        uiPrefs.edit().remove(KEY_QR_CUSTOM_URL_LEGACY).apply();
    }

    private String qrModeName(String id) {
        for (int i = 0; i < QR_IDS.length; i++) {
            if (QR_IDS[i].equals(id)) {
                return str(QR_NAME_RES[i]);
            }
        }
        JSONObject item = findCustom(id);
        if (item != null) {
            return item.optString("name", str(R.string.qr_default_custom));
        }
        return str(QR_NAME_RES[0]);
    }

    private String qrModeTarget(String id) {
        if (QR_GOQR.equals(id)) {
            return GOQR_URL;
        }
        if (QR_ZXING.equals(id)) {
            return ZXING_URL;
        }
        JSONObject item = findCustom(id);
        return item == null ? "" : item.optString("url", "");
    }

    // ------------------------------------------------------------ 解析服务列表

    private void buildQrOptions() {
        qrRows.clear();
        qrOptions.removeAllViews();
        String current = qrMode();

        for (int i = 0; i < QR_IDS.length; i++) {
            qrOptions.addView(buildServiceRow(QR_IDS[i], str(QR_NAME_RES[i]), str(QR_DESC_RES[i]),
                    QR_TESTABLE[i], current));
        }

        JSONArray custom = qrCustomList();
        if (custom.length() > 0) {
            TextView header = new TextView(themeCtx);
            header.setText(R.string.qr_custom_section);
            header.setTextSize(12f);
            header.setLetterSpacing(0.04f);
            header.setTextColor(color(R.color.on_surface_variant));
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hp.topMargin = (int) dp(20);
            header.setLayoutParams(hp);
            qrOptions.addView(header);
        }

        for (int i = 0; i < custom.length(); i++) {
            JSONObject item = custom.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = item.optString("id");
            String url = item.optString("url", "");
            qrOptions.addView(buildServiceRow(id, item.optString("name",
                            str(R.string.qr_default_custom)),
                    shorten(url), true, current));
        }

        if (custom.length() == 0) {
            TextView empty = new TextView(themeCtx);
            empty.setText(R.string.qr_custom_empty);
            empty.setTextSize(12f);
            empty.setTextColor(color(R.color.on_surface_variant));
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ep.topMargin = (int) dp(14);
            ep.leftMargin = (int) dp(4);
            empty.setLayoutParams(ep);
            qrOptions.addView(empty);
        }

        updateQrRows();
    }

    private String shorten(String url) {
        return url.length() <= 46 ? url : url.substring(0, 43) + "…";
    }

    private View buildServiceRow(final String id, String name, String desc,
                                 boolean testable, String current) {
        LinearLayout row = new LinearLayout(themeCtx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int vpad = (int) dp(14);
        row.setPadding((int) dp(16), vpad, (int) dp(8), vpad);
        row.setBackgroundResource(drawable(R.drawable.bg_item));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = (int) dp(10);
        row.setLayoutParams(rowParams);

        ImageView radio = new ImageView(themeCtx);
        radio.setLayoutParams(new LinearLayout.LayoutParams((int) dp(20), (int) dp(20)));
        row.addView(radio);

        LinearLayout texts = new LinearLayout(themeCtx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.leftMargin = (int) dp(12);
        texts.setLayoutParams(textParams);

        TextView nameView = new TextView(themeCtx);
        nameView.setText(name);
        nameView.setTextSize(15f);
        nameView.setTextColor(color(R.color.on_surface));
        nameView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(nameView);

        final TextView descView = new TextView(themeCtx);
        descView.setText(desc);
        descView.setTextSize(12f);
        descView.setTextColor(color(R.color.on_surface_variant));
        descView.setPadding(0, (int) dp(2), 0, 0);
        texts.addView(descView);
        row.addView(texts);

        if (testable) {
            TextView test = new TextView(themeCtx);
            test.setText(R.string.speed_test);
            test.setTextSize(13f);
            test.setTextColor(accent());
            int pad = (int) dp(8);
            test.setPadding(pad, pad, pad, pad);
            test.setOnClickListener(v -> runSpeedTest(id, descView));
            row.addView(test);
        }

        final boolean isCustom = id.startsWith(QR_CUSTOM_PREFIX);
        if (isCustom) {
            ImageView edit = new ImageView(themeCtx);
            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams((int) dp(34), (int) dp(34));
            ep.leftMargin = (int) dp(2);
            edit.setLayoutParams(ep);
            edit.setPadding((int) dp(7), (int) dp(7), (int) dp(7), (int) dp(7));
            edit.setImageResource(R.drawable.ic_edit);
            edit.setColorFilter(color(R.color.on_surface_variant));
            edit.setContentDescription(str(R.string.edit_custom));
            edit.setBackgroundResource(drawable(R.drawable.bg_icon_ripple));
            edit.setOnClickListener(v -> openCustomEditor(id));
            row.addView(edit);
        }

        row.setTag(id);
        row.setOnClickListener(v -> selectQrService(id));
        row.setAlpha(id.equals(current) ? 1f : 0.92f);
        qrRows.add(row);
        return row;
    }

    private void updateQrRows() {
        String current = qrMode();
        for (View row : qrRows) {
            Object tag = row.getTag();
            boolean selected = tag != null && tag.equals(current);
            ImageView radio = (ImageView) ((LinearLayout) row).getChildAt(0);
            radio.setImageResource(selected ? drawable(R.drawable.bg_radio_on) : drawable(R.drawable.bg_radio));
        }
        if (itemQrDesc != null) {
            itemQrDesc.setText(str(R.string.qr_current_fmt).replace("%1$s", qrModeName(current)));
        }
    }

    private void selectQrService(String id) {
        uiPrefs.edit().putString(KEY_QR_SERVICE, id).apply();
        updateQrRows();
        hideCustomEditor();
    }

    // ------------------------------------------------------------ 自定义接口编辑

    private void openCustomEditor(String id) {
        editingCustomId = id;
        JSONObject item = id == null ? null : findCustom(id);
        inputCustomName.setText(item == null ? "" : item.optString("name", ""));
        inputCustomUrl.setText(item == null ? "" : item.optString("url", ""));
        btnCustomDelete.setVisibility(item == null ? View.GONE : View.VISIBLE);
        btnCustomSave.setText(item == null
                ? R.string.action_save_custom : R.string.action_update_custom);

        customUrlBox.setVisibility(View.VISIBLE);
        customUrlBox.setAlpha(0f);
        customUrlBox.setTranslationY(dp(8));
        customUrlBox.animate().alpha(1f).translationY(0f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        settingsDetail.post(() -> settingsDetail.smoothScrollTo(0, customUrlBox.getTop()));
        inputCustomName.requestFocus();
    }

    private void hideCustomEditor() {
        editingCustomId = null;
        customUrlBox.setVisibility(View.GONE);
    }

    private void saveCustomEditor() {
        String name = inputCustomName.getText().toString().trim();
        String url = inputCustomUrl.getText().toString().trim();
        if (name.isEmpty()) {
            toast(R.string.custom_need_name);
            return;
        }
        if (url.isEmpty()) {
            toast(R.string.custom_need_url);
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast(R.string.custom_bad_url);
            return;
        }

        JSONArray array = qrCustomList();
        String savedId = editingCustomId;
        try {
            if (savedId == null) {
                savedId = QR_CUSTOM_PREFIX + System.currentTimeMillis();
                JSONObject item = new JSONObject();
                item.put("id", savedId);
                item.put("name", name);
                item.put("url", url);
                array.put(item);
            } else {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item != null && savedId.equals(item.optString("id"))) {
                        item.put("name", name);
                        item.put("url", url);
                        break;
                    }
                }
            }
            saveQrCustomList(array);
            // 保存后直接选中该接口，避免「填了地址却还在用别的服务」
            uiPrefs.edit().putString(KEY_QR_SERVICE, savedId).apply();
        } catch (Throwable t) {
            toast(R.string.qr_failed);
            return;
        }

        hideCustomEditor();
        buildQrOptions();
        toast(R.string.custom_saved, name);
    }

    private void deleteCustomEditor() {
        if (editingCustomId == null) {
            return;
        }
        JSONArray array = qrCustomList();
        JSONArray kept = new JSONArray();
        String removedId = editingCustomId;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null && removedId.equals(item.optString("id"))) {
                continue;
            }
            kept.put(item);
        }
        saveQrCustomList(kept);
        if (removedId.equals(uiPrefs.getString(KEY_QR_SERVICE, QR_AUTO))) {
            uiPrefs.edit().putString(KEY_QR_SERVICE, QR_AUTO).apply();
        }
        hideCustomEditor();
        buildQrOptions();
        toast(R.string.custom_deleted);
    }

    private void runSpeedTest(final String id, final TextView desc) {
        desc.setText(R.string.speed_testing);
        net.execute(() -> {
            boolean online = isOnline();
            long ms = -1;
            if (online) {
                String target = qrModeTarget(id);
                if (!target.isEmpty()) {
                    ms = latency(target);
                }
            }
            final long result = ms;
            final boolean netOk = online;
            ui.post(() -> {
                if (result >= 0) {
                    desc.setText(str(R.string.speed_result).replace("%1$d", String.valueOf(result)));
                } else {
                    desc.setText(netOk ? R.string.speed_unavailable : R.string.speed_offline);
                }
            });
        });
    }

    /** 以本机网络为准，测一次 GET 的连接+首字节耗时。 */
    private long latency(String url) {
        HttpURLConnection conn = null;
        try {
            long start = System.currentTimeMillis();
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "MaimaiHelper-Android/" + versionName());
        // 取完即断，长期高频刷新时不会占着服务端端口
        conn.setRequestProperty("Connection", "close");
            int code = conn.getResponseCode();
            long ms = System.currentTimeMillis() - start;
            return code > 0 ? ms : -1;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    // ------------------------------------------------------------ 语言

    private String langTag() {
        String tag = uiPrefs.getString(KEY_LANG, null);
        if (tag == null) {
            // 首次启动跟随系统：英文环境用英文，繁体地区用繁体，其余用简体
            Locale system = Locale.getDefault();
            String language = system.getLanguage();
            if ("en".equals(language)) {
                return LANG_EN;
            }
            if ("zh".equals(language)) {
                String country = system.getCountry();
                if ("TW".equals(country) || "HK".equals(country) || "MO".equals(country)) {
                    return LANG_ZH_TW;
                }
            }
            return LANG_ZH_CN;
        }
        for (String id : LANGS) {
            if (id.equals(tag)) {
                return tag;
            }
        }
        return LANG_ZH_CN;
    }

    private void updateLanguageDesc() {
        if (itemLanguageDesc == null) {
            return;
        }
        int label = LANG_LABELS[0];
        String tag = langTag();
        for (int i = 0; i < LANGS.length; i++) {
            if (LANGS[i].equals(tag)) {
                label = LANG_LABELS[i];
            }
        }
        itemLanguageDesc.setText(str(label));
    }

    private void buildLanguageOptions() {
        languageOptions.removeAllViews();
        String current = langTag();
        for (int i = 0; i < LANGS.length; i++) {
            final String tag = LANGS[i];
            LinearLayout row = new LinearLayout(themeCtx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int vpad = (int) dp(16);
            row.setPadding((int) dp(16), vpad, (int) dp(16), vpad);
            row.setBackgroundResource(drawable(R.drawable.bg_item));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) dp(10);
            row.setLayoutParams(lp);

            ImageView radio = new ImageView(themeCtx);
            radio.setLayoutParams(new LinearLayout.LayoutParams((int) dp(20), (int) dp(20)));
            radio.setImageResource(tag.equals(current)
                    ? drawable(R.drawable.bg_radio_on) : drawable(R.drawable.bg_radio));
            row.addView(radio);

            TextView label = new TextView(themeCtx);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = (int) dp(12);
            label.setLayoutParams(tlp);
            label.setText(LANG_LABELS[i]);
            label.setTextSize(15f);
            label.setTextColor(color(R.color.on_surface));
            row.addView(label);

            row.setOnClickListener(v -> selectLanguage(tag));
            languageOptions.addView(row);
        }
    }

    private void selectLanguage(String tag) {
        if (tag.equals(langTag())) {
            return;
        }
        uiPrefs.edit().putString(KEY_LANG, tag).apply();
        // 同一窗口内重建视图，语言与配色一起切换，不销毁窗口
        rebuildUi();
    }

    // ------------------------------------------------------------ 连接测试

    /** 本地生成失败时的原因，便于定位（避免只显示一个 "QR"）。 */
    private String testQrError;

    /** 本地生成示例二维码，用于测试模式。 */
    private Bitmap generateTestQr() {
        try {
            String content = "https://maimai-plus.example.com/test?mode=local&ts="
                    + System.currentTimeMillis();
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            BitMatrix matrix = new QRCodeWriter().encode(
                    content, BarcodeFormat.QR_CODE, 720, 720, hints);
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
            testQrError = null;
            return bmp;
        } catch (Throwable t) {
            testQrError = t.getClass().getSimpleName();
            return null;
        }
    }

    private void runConnectionTest() {
        if (testMode()) {
            Bitmap bmp = generateTestQr();
            if (bmp == null) {
                showTestResult(str(R.string.err_generic).replace("%1$s",
                                testQrError == null ? "QR" : testQrError),
                        R.color.error, true);
                return;
            }
            sLastBitmap = bmp;
            sLastQrText = null;
            showTestResult(str(R.string.test_mode_result), R.color.primary, true);
            showBitmap(bmp, false);
            return;
        }
        final String base = inputUrl.getText().toString().trim();
        final String token = inputToken.getText().toString().trim();
        if (base.isEmpty()) {
            toast(R.string.toast_url_empty);
            return;
        }
        if (token.isEmpty()) {
            toast(R.string.toast_token_empty);
            return;
        }
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            showTestResult(str(R.string.err_url), R.color.error, true);
            return;
        }
        if (!isOnline()) {
            showTestResult(str(R.string.speed_offline), R.color.error, true);
            return;
        }

        final String spec = base + "?token=" + token;
        btnTest.setEnabled(false);
        showTestResult(str(R.string.test_running), R.color.on_surface_variant, true);
        final long start = System.currentTimeMillis();

        net.execute(() -> {
            Bitmap bmp = null;
            String err = null;
            try {
                bmp = fetch(spec);
            } catch (Throwable t) {
                err = describe(t);
            }
            String qr = null;
            if (bmp != null) {
                try {
                    qr = decodeQrBySetting(bmp);
                } catch (Throwable ignored) {
                    qr = null;
                }
            }
            final long ms = System.currentTimeMillis() - start;
            final Bitmap image = bmp;
            final String failure = err;
            final String qrText = qr;
            ui.post(() -> {
                btnTest.setEnabled(true);
                if (image == null) {
                    String reason = failure == null ? str(R.string.err_not_image) : failure;
                    showTestResult(str(R.string.test_fail).replace("%1$s", reason),
                            R.color.error, true);
                    return;
                }
                if (qrText == null) {
                    showTestResult(str(R.string.test_no_qr), R.color.error, true);
                    return;
                }
                // 测试成功：顺带把这张画面留在主界面，省得再请求一次
                sLastBitmap = image;
                sLastQrText = null;
                showTestResult(str(R.string.test_ok).replace("%1$d", String.valueOf(ms)),
                        R.color.primary, true);
                showBitmap(image, false);
                if (tab != TAB_SETTINGS) {
                    return;
                }
            });
        });
    }

    private void showTestResult(String text, int colorRes, boolean animate) {
        if (testResult == null) {
            return;
        }
        testResult.setText(text);
        testResult.setTextColor(color(colorRes));
        if (testResult.getVisibility() != View.VISIBLE) {
            testResult.setVisibility(View.VISIBLE);
            if (animate) {
                testResult.setAlpha(0f);
                testResult.animate().alpha(1f).setDuration(180).start();
            }
        }
    }

    private void hideTestResult() {
        if (testResult != null) {
            testResult.setVisibility(View.GONE);
        }
    }

    private void toast(int resId) {
        Toast.makeText(themeCtx, resId, Toast.LENGTH_SHORT).show();
    }

    private void toast(int resId, Object... args) {
        Toast.makeText(themeCtx, themeCtx.getString(resId, args), Toast.LENGTH_SHORT).show();
    }

    private Typeface monoTypeface() {
        if (monoTypeface == null) {
            try {
                monoTypeface = Typeface.createFromAsset(getAssets(), "fonts/consola.ttf");
            } catch (Throwable t) {
                monoTypeface = Typeface.MONOSPACE;
            }
        }
        return monoTypeface;
    }

    // ------------------------------------------------------------ 请求

    private boolean testMode() {
        return prefs.getBoolean(KEY_TEST_MODE, false);
    }

    /** 测试模式下不依赖服务端配置，可直接在本地出图。 */
    private boolean configured() {
        return prefs.contains(KEY_URL) || testMode();
    }

    private void onFetchClicked() {
        if (!testMode()) {
            if (!isOnline()) {
                showOffline();
                return;
            }
            if (!prefs.contains(KEY_URL)) {
                toast(R.string.toast_need_url);
                selectTab(TAB_SETTINGS);
                return;
            }
        }
        fetchQr();
    }

    /** 只把「定时获取 / 有效期」两项写进偏好，立刻生效；不做地址校验。 */
    private void persistRefreshSettings() {
        int autoSeconds = 0;
        if (switchAutoRefresh.isChecked()) {
            autoSeconds = parseSeconds(inputAutoSeconds, 60);
            if (autoSeconds < 60) {
                autoSeconds = 60;
            }
            String text = inputAutoSeconds.getText().toString().trim();
            if (!String.valueOf(autoSeconds).equals(text)) {
                inputAutoSeconds.setText(String.valueOf(autoSeconds));
            }
        }
        int ttlSeconds = parseSeconds(inputTtlSeconds, 0);
        if (ttlSeconds < 0 || ttlSeconds > 300) {
            ttlSeconds = 0;
        }
        prefs.edit()
                .putInt(AutoRefresh.KEY_SECONDS, autoSeconds)
                .putInt(AutoRefresh.KEY_TTL, ttlSeconds)
                .apply();
    }

    private void saveSettings() {
        String url = inputUrl.getText().toString().trim();
        String token = inputToken.getText().toString().trim();
        // 测试模式不需要真实服务端，允许留空保存
        if (!switchTestMode.isChecked()) {
            if (url.isEmpty()) {
                toast(R.string.toast_url_empty);
                return;
            }
            if (token.isEmpty()) {
                toast(R.string.toast_token_empty);
                return;
            }
        }
        int autoSeconds = 0;
        if (switchAutoRefresh.isChecked()) {
            autoSeconds = parseSeconds(inputAutoSeconds, -1);
            if (autoSeconds < 60) {
                toast(R.string.toast_auto_min);
                inputAutoSeconds.requestFocus();
                return;
            }
        }
        int ttlSeconds = parseSeconds(inputTtlSeconds, 0);
        if (ttlSeconds < 0 || ttlSeconds > 300) {
            toast(R.string.toast_ttl_range);
            inputTtlSeconds.requestFocus();
            return;
        }

        boolean serverChanged = !url.equals(prefs.getString(KEY_URL, DEFAULT_URL))
                || !token.equals(prefs.getString(KEY_TOKEN, DEFAULT_TOKEN));

        prefs.edit()
                .putString(KEY_URL, url)
                .putString(KEY_TOKEN, token)
                .putInt(AutoRefresh.KEY_SECONDS, autoSeconds)
                .putInt(AutoRefresh.KEY_TTL, ttlSeconds)
                .apply();
        inputUrl.setText(url);
        inputToken.setText(token);
        inputAutoSeconds.setText(autoSeconds > 0 ? String.valueOf(autoSeconds) : "");
        inputTtlSeconds.setText(ttlSeconds > 0 ? String.valueOf(ttlSeconds) : "");

        restartAutoTimer(true);
        KeepAliveService.sync(this);

        if (serverChanged) {
            sLastBitmap = null;
            sLastQrText = null;
            showIdle();
            selectTab(TAB_HOME);
        } else {
            refreshStatusRow();
        }
        maybeAskNotification();
        toast(R.string.toast_saved);
    }

    /** 把输入框里的秒数转成整数；空或非法返回 fallback。 */
    private int parseSeconds(EditText field, int fallback) {
        String text = field.getText().toString().trim();
        if (text.isEmpty()) {
            return fallback;
        }
        try {
            long value = Long.parseLong(text);
            if (value < 0) {
                return -1;
            }
            // 上限给一年，避免超大值把闹钟时间算溢出
            return (int) Math.min(value, 365L * 24 * 3600);
        } catch (Throwable t) {
            return -1;
        }
    }

    private void fetchQr() {
        sessionStarted = true;
        fetchQr(false);
    }

    /** silent=true 时不清屏，用于定时刷新：新图到了直接换上去。 */
    private void fetchQr(final boolean silent) {
        if (testMode()) {
            final int my = ++seq;
            if (!silent) {
                showLoading();
            }
            net.execute(() -> {
                final Bitmap bmp = generateTestQr();
                ui.post(() -> {
                    if (my != seq) {
                        return;
                    }
                    if (bmp == null) {
                        if (!silent) {
                            showFailure(str(R.string.err_generic).replace("%1$s",
                                    testQrError == null ? "QR" : testQrError));
                        }
                        return;
                    }
                    sLastBitmap = bmp;
                    sLastQrText = null;
                    syncWidgets(bmp);
                    showBitmap(bmp, !silent);
                    syncSchedule();
                });
            });
            return;
        }
        final String base = prefs.getString(KEY_URL, DEFAULT_URL).trim();
        final String token = prefs.getString(KEY_TOKEN, DEFAULT_TOKEN).trim();
        final String url = base + "?token=" + token;
        final int my = ++seq;

        if (!silent) {
            showLoading();
        }

        net.execute(() -> {
            Bitmap bmp = null;
            String err = null;
            try {
                bmp = fetch(url);
            } catch (Throwable t) {
                err = describe(t);
            }
            final Bitmap result = bmp;
            final String detail = err;
            ui.post(() -> {
                if (my != seq) {
                    return;
                }
                if (result == null) {
                    if (!silent) {
                        showFailure(detail);
                    }
                    return;
                }
                sLastBitmap = result;
                sLastQrText = null;
                syncWidgets(result);
                showBitmap(result, !silent);
                syncSchedule();
            });
        });
    }

    // ------------------------------------------------------------ 定时获取 / 有效期

    /** 前台精确计时：应用可见时按间隔静默刷新，退到后台改由闹钟接管。 */
    private void restartAutoTimer() {
        restartAutoTimer(false);
    }

    /**
     * reset=false 时保留已有的「下一次刷新」时间，只把计时接回对应剩余时长，
     * 这样切前后台不会把倒计时清零；reset=true 用于首次取码/改设置后重新起算。
     */
    private void restartAutoTimer(boolean reset) {
        ui.removeCallbacks(autoTick);
        int seconds = AutoRefresh.seconds(this);
        if (!AutoRefresh.isArmed(this) || seconds <= 0) {
            AutoRefresh.setNextAt(this, 0);
            if (KeepAliveService.active(this)) {
                KeepAliveService.sync(this);
            }
            return;
        }
        long now = System.currentTimeMillis();
        long next = AutoRefresh.nextAt(this);
        if (reset || next <= now) {
            next = now + seconds * 1000L;
            AutoRefresh.setNextAt(this, next);
        }
        if (KeepAliveService.active(this)) {
            // 交给前台服务统一计时，界面只收广播，避免两条链路各取一次
            KeepAliveService.sync(this);
            return;
        }
        ui.postDelayed(autoTick, Math.max(200L, next - now));
    }

    private final Runnable autoTick = new Runnable() {
        @Override
        public void run() {
            int seconds = AutoRefresh.seconds(MainActivity.this);
            if (seconds <= 0) {
                return;
            }
            if (sessionStarted && AutoRefresh.isArmed(MainActivity.this)
                    && configured() && (testMode() || isOnline())) {
                fetchQr(true);
            }
            ui.postDelayed(this, seconds * 1000L);
            AutoRefresh.markNext(MainActivity.this, seconds);
        }
    };

    /** 取到新码后同时重排「有效期」与「下次刷新」，两个倒计时从同一刻起算。 */
    private void syncSchedule() {
        AutoRefresh.arm(this);
        sessionStarted = true;
        restartAutoTimer(true);
        KeepAliveService.sync(this);
        refreshStatusRow();
    }

    private void hideStatusRow() {
        if (statusRow != null) {
            statusRow.setVisibility(View.GONE);
        }
        if (ttlLabel != null) {
            ttlLabel.setVisibility(View.GONE);
        }
        if (nextLabel != null) {
            nextLabel.setVisibility(View.GONE);
        }
    }

    /**
     * 状态胶囊：左边有效期、右边下次刷新。
     * 二维码隐藏/失效后仍然保留「下次刷新」，让用户知道自动任务还在跑。
     */
    private void refreshStatusRow() {
        statusGen++;
        if (statusRow == null || pageHome == null) {
            return;
        }
        boolean home = pageHome.getVisibility() == View.VISIBLE;
        boolean any = AutoRefresh.ttl(this) > 0 || AutoRefresh.seconds(this) > 0;
        if (!home || !any) {
            hideStatusRow();
            return;
        }
        statusRow.setVisibility(View.VISIBLE);
        renderStatus(statusGen);
    }

    private void renderStatus(final int gen) {
        if (gen != statusGen) {
            return;
        }
        if (statusRow == null || pageHome == null
                || pageHome.getVisibility() != View.VISIBLE) {
            hideStatusRow();
            return;
        }
        int ttl = AutoRefresh.ttl(this);
        int auto = AutoRefresh.seconds(this);
        if (ttl <= 0 && auto <= 0) {
            hideStatusRow();
            return;
        }

        boolean cardVisible = card != null && card.getVisibility() == View.VISIBLE;
        boolean ttlShown = false;

        if (ttl > 0 && cardVisible) {
            long updated = WidgetStore.lastUpdatedMillis(this);
            long left = updated <= 0 ? 0
                    : ttl - (System.currentTimeMillis() - updated) / 1000L;
            if (left <= 0) {
                // 到期：隐藏旧码并作废；下面的「下次刷新」继续显示
                expireQr();
            } else {
                ttlLabel.setVisibility(View.VISIBLE);
                ttlLabel.setText(str(R.string.ttl_remaining).replace("%1$s", mmss(left)));
                ttlLabel.setTextColor(color(R.color.on_surface_variant));
                ttlShown = true;
            }
        }
        if (!ttlShown) {
            ttlLabel.setVisibility(View.GONE);
        }

        boolean nextShown = false;
        // 还没手动取过码时不显示「下次刷新」：这段时间定时任务不会往界面推图
        if (auto > 0 && sessionStarted && AutoRefresh.isArmed(this)) {
            long next = AutoRefresh.nextAt(this);
            long left = next <= 0 ? 0 : (next - System.currentTimeMillis()) / 1000L;
            nextLabel.setVisibility(View.VISIBLE);
            if (left <= 0) {
                nextLabel.setText(R.string.next_refresh_soon);
            } else {
                nextLabel.setText(str(R.string.next_refresh).replace("%1$s", mmss(left)));
            }
            nextShown = true;
        } else {
            nextLabel.setVisibility(View.GONE);
        }

        statusRow.setVisibility(ttlShown || nextShown ? View.VISIBLE : View.GONE);
        ui.postDelayed(() -> renderStatus(gen), 500L);
    }

    private String mmss(long seconds) {
        long s = Math.max(0, seconds);
        return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    /**
     * 倒计时归零：把旧码从界面、缓存和桌面组件上一起撤掉，
     * 再向服务器发一次「只请求、不接收」的请求，让服务端把这张码作废。
     */
    private void expireQr() {
        if (expired) {
            return;
        }
        expired = true;
        sLastBitmap = null;
        sLastQrText = null;
        QrExpiry.expire(this);
        showExpired();
    }

    private void showExpired() {
        stopPulse();
        expired = true;
        hideImageArea();
        stateBox.setVisibility(View.VISIBLE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_qr);
        stateIcon.setColorFilter(color(R.color.error));
        progress.setVisibility(View.GONE);
        stateTitle.setText(R.string.state_expired);
        stateDetail.setText(R.string.state_expired_detail);
        btnFetch.setText(R.string.action_refetch);
        showButton(true);
    }

    /** 应用内取到图后同步给桌面小组件，两处显示保持一致。 */
    private void syncWidgets(Bitmap bmp) {
        if (bmp == null) {
            return;
        }
        // 时间戳先写，倒计时不会因为落盘延迟而误判过期
        try {
            WidgetStore.markUpdated(this);
        } catch (Throwable ignored) {
        }
        try {
            // 压缩缓存 + 更新 RemoteViews 放后台，避免每分钟刷新时卡一下界面
            net.execute(() -> {
                try {
                    QrWidgetProvider.pushBitmap(this, bmp);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private Bitmap fetch(String spec) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(spec).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(20000);
        conn.setDoInput(true);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "MaimaiHelper-Android/" + versionName());
        // 取完即断，长期高频刷新时不会占着服务端端口
        conn.setRequestProperty("Connection", "close");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            conn.disconnect();
            throw new IllegalStateException("HTTP " + code);
        }
        InputStream in = conn.getInputStream();
        try {
            return BitmapFactory.decodeStream(in);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            conn.disconnect();
        }
    }

    private String describe(Throwable t) {
        if (t instanceof UnknownHostException) {
            return str(R.string.err_url);
        }
        if (t instanceof ConnectException) {
            return str(R.string.err_refused);
        }
        if (t instanceof SocketTimeoutException) {
            return str(R.string.err_timeout);
        }
        if (t instanceof IllegalStateException) {
            return str(R.string.err_http).replace("%1$s", String.valueOf(t.getMessage()));
        }
        if (t instanceof OutOfMemoryError) {
            return str(R.string.err_oom);
        }
        return str(R.string.err_generic).replace("%1$s", t.getClass().getSimpleName());
    }

    // ------------------------------------------------------------ 二维码解析

    private void parseQr() {
        final Bitmap bmp = sLastBitmap;
        if (bmp == null) {
            return;
        }
        if (sLastQrText != null) {
            showResult(sLastQrText, true);
            return;
        }
        btnParse.setEnabled(false);
        btnParse.setText(R.string.parsing);
        net.execute(() -> {
            String text = null;
            boolean onlineTried = false;
            try {
                text = decodeQrBySetting(bmp);
            } catch (Throwable ignored) {
                text = null;
            }
            onlineTried = !QR_LOCAL.equals(qrMode());
            final String result = text;
            final boolean triedOnline = onlineTried;
            ui.post(() -> {
                btnParse.setEnabled(true);
                btnParse.setText(R.string.action_parse);
                if (result == null || result.trim().isEmpty()) {
                    Toast.makeText(this,
                            triedOnline ? R.string.qr_failed_both : R.string.qr_failed,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                sLastQrText = result;
                showResult(result, true);
            });
        });
    }

    /**
     * 多轮尝试解码：原图 → 反色 → 逐级缩小 → 纯码模式 → 直方图二值化。
     * 服务端画面可能带底图、边框或深色主题，单一策略经常识别不到。
     */
    private String decodeQr(Bitmap src) {
        Bitmap source = src;
        int side = Math.max(src.getWidth(), src.getHeight());
        if (side > 2000) {
            // 超大图先降采样，控制内存并提高二值化效果
            float k = 1600f / side;
            source = Bitmap.createScaledBitmap(src,
                    Math.round(src.getWidth() * k), Math.round(src.getHeight() * k), true);
        }

        String text = tryDecode(source, false, false, false);
        if (text != null) {
            return text;
        }
        text = tryDecode(source, true, false, false);
        if (text != null) {
            return text;
        }

        int maxSide = Math.max(source.getWidth(), source.getHeight());
        for (int target : new int[]{1200, 900, 640, 480}) {
            if (maxSide <= target) {
                continue;
            }
            float scale = target / (float) maxSide;
            Bitmap scaled = Bitmap.createScaledBitmap(source,
                    Math.max(1, Math.round(source.getWidth() * scale)),
                    Math.max(1, Math.round(source.getHeight() * scale)), true);
            text = tryDecode(scaled, false, false, false);
            if (text == null) {
                text = tryDecode(scaled, true, false, false);
            }
            if (text == null) {
                text = tryDecode(scaled, false, true, false);
            }
            if (text == null) {
                text = tryDecode(scaled, false, false, true);
            }
            if (scaled != source) {
                scaled.recycle();
            }
            if (text != null) {
                return text;
            }
        }

        // 图太小时放大再试
        if (maxSide < 600) {
            float scale = 800f / maxSide;
            Bitmap up = Bitmap.createScaledBitmap(source,
                    Math.round(source.getWidth() * scale),
                    Math.round(source.getHeight() * scale), true);
            text = tryDecode(up, false, false, true);
            up.recycle();
            if (text != null) {
                return text;
            }
        }

        // 最后尝试中心区域裁剪：画面里二维码通常在中间
        int cw = Math.round(source.getWidth() * 0.72f);
        int ch = Math.round(source.getHeight() * 0.72f);
        if (cw > 0 && ch > 0) {
            Bitmap center = Bitmap.createBitmap(source,
                    (source.getWidth() - cw) / 2, (source.getHeight() - ch) / 2, cw, ch);
            text = tryDecode(center, false, false, false);
            if (text == null) {
                text = tryDecode(center, true, false, false);
            }
            center.recycle();
            if (text != null) {
                return text;
            }
        }

        if (source != src) {
            source.recycle();
        }
        return null;
    }

    private String tryDecode(Bitmap bmp, boolean invert, boolean pure, boolean histogram) {
        if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) {
            return null;
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] pixels = new int[w * h];
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);
        if (invert) {
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = pixels[i] ^ 0x00FFFFFF;
            }
        }
        try {
            RGBLuminanceSource source = new RGBLuminanceSource(w, h, pixels);
            BinaryBitmap bitmap = new BinaryBitmap(histogram
                    ? new GlobalHistogramBinarizer(source)
                    : new HybridBinarizer(source));
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.QR_CODE));
            if (pure) {
                hints.put(DecodeHintType.PURE_BARCODE, Boolean.TRUE);
            }
            Result result = new MultiFormatReader().decode(bitmap, hints);
            return result.getText();
        } catch (Throwable t) {
            return null;
        } finally {
            pixels = null;
        }
    }

    /** 按当前选择的解析方式执行识别。 */
    private String decodeQrBySetting(Bitmap bmp) {
        String mode = qrMode();
        String text;
        switch (mode) {
            case QR_LOCAL:
                return decodeQr(bmp);
            case QR_GOQR:
                text = decodeViaGoQr(bmp);
                return text != null ? text : decodeQr(bmp);
            case QR_ZXING:
                text = decodeViaZxing(bmp);
                return text != null ? text : decodeQr(bmp);
            case QR_AUTO:
            default:
                if (mode.startsWith(QR_CUSTOM_PREFIX)) {
                    text = decodeViaCustom(bmp);
                    return text != null ? text : decodeQr(bmp);
                }
                text = decodeQr(bmp);
                return text != null ? text : decodeViaGoQr(bmp);
        }
    }

    private String decodeViaGoQr(Bitmap bmp) {
        String body = postImage(GOQR_URL, "file", bmp);
        if (body == null) {
            return null;
        }
        try {
            JSONArray arr = new JSONArray(body);
            JSONObject first = arr.optJSONObject(0);
            if (first == null) {
                return null;
            }
            JSONArray symbols = first.optJSONArray("symbol");
            if (symbols == null || symbols.length() == 0) {
                return null;
            }
            JSONObject symbol = symbols.optJSONObject(0);
            String text = symbol == null ? null : symbol.optString("data", null);
            return (text == null || text.trim().isEmpty()) ? null : text;
        } catch (Throwable t) {
            return null;
        }
    }

    private String decodeViaZxing(Bitmap bmp) {
        String body = postImage(ZXING_URL, "f", bmp);
        if (body == null) {
            return null;
        }
        Matcher matcher = Pattern
                .compile("<pre[^>]*>(.*?)</pre>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE)
                .matcher(body);
        if (!matcher.find()) {
            return null;
        }
        String text = Html.fromHtml(matcher.group(1)).toString().trim();
        return text.isEmpty() ? null : text;
    }

    private String decodeViaCustom(Bitmap bmp) {
        String endpoint = qrModeTarget(qrMode());
        if (endpoint == null || endpoint.isEmpty()) {
            return null;
        }
        String body = postImage(endpoint, "file", bmp);
        if (body == null) {
            return null;
        }
        return parseLoose(body);
    }

    /** 自定义接口的返回可能是 JSON 或纯文本，尽量宽松地取内容。 */
    private String parseLoose(String body) {
        String text = body.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (text.startsWith("{")) {
            try {
                JSONObject object = new JSONObject(text);
                for (String key : new String[]{"data", "text", "result", "content", "qrcode"}) {
                    String value = object.optString(key, null);
                    if (value != null && !value.trim().isEmpty()) {
                        return value;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (text.startsWith("[")) {
            try {
                JSONArray array = new JSONArray(text);
                for (int i = 0; i < array.length(); i++) {
                    String value = array.optString(i, null);
                    if (value != null && !value.trim().isEmpty()) {
                        return value;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (text.startsWith("<")) {
            Matcher matcher = Pattern
                    .compile("<pre[^>]*>(.*?)</pre>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE)
                    .matcher(text);
            if (matcher.find()) {
                String inner = Html.fromHtml(matcher.group(1)).toString().trim();
                return inner.isEmpty() ? null : inner;
            }
            return null;
        }
        return text.length() <= 4096 ? text : null;
    }

    /** 把画面压成 JPEG 以 multipart 上传，返回响应正文。 */
    private String postImage(String endpoint, String field, Bitmap bmp) {
        HttpURLConnection conn = null;
        try {
            Bitmap src = bmp;
            int side = Math.max(bmp.getWidth(), bmp.getHeight());
            if (side > 1600) {
                float k = 1600f / side;
                src = Bitmap.createScaledBitmap(bmp,
                        Math.round(bmp.getWidth() * k), Math.round(bmp.getHeight() * k), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            src.compress(Bitmap.CompressFormat.JPEG, 92, bos);
            if (src != bmp) {
                src.recycle();
            }
            byte[] image = bos.toByteArray();

            String boundary = "----MaimaiHelper" + System.currentTimeMillis();
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setRequestProperty("User-Agent", "MaimaiHelper-Android/" + versionName());
        // 取完即断，长期高频刷新时不会占着服务端端口
        conn.setRequestProperty("Connection", "close");

            DataOutputStream out = new DataOutputStream(conn.getOutputStream());
            out.writeBytes("--" + boundary + "\r\n");
            out.writeBytes("Content-Disposition: form-data; name=\"" + field
                    + "\"; filename=\"qr.jpg\"\r\n");
            out.writeBytes("Content-Type: image/jpeg\r\n\r\n");
            out.write(image);
            out.writeBytes("\r\n--" + boundary + "--\r\n");
            out.flush();
            out.close();

            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream resp = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {
                resp.write(buffer, 0, n);
            }
            in.close();
            return resp.toString("UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** 把解析结果放在两个按钮下方，可选中复制。 */
    private void showResult(String text, boolean animate) {
        if (resultText == null) {
            return;
        }
        resultText.setText(text);
        resultText.setTypeface(isAsciiOnly(text) ? monoTypeface() : Typeface.SANS_SERIF);
        if (resultBox.getVisibility() != View.VISIBLE) {
            resultBox.setVisibility(View.VISIBLE);
            if (animate) {
                resultBox.setAlpha(0f);
                resultBox.setTranslationY(dp(10));
                resultBox.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(240)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        }
        if (animate) {
            homeScroll.post(() -> homeScroll.smoothScrollTo(
                    0, homeScroll.getChildAt(0).getMeasuredHeight()));
        }
    }

    /** Consolas 只含西文字形，内容里有中文时换回系统字体，避免出现方块。 */
    private boolean isAsciiOnly(String text) {
        if (text == null) {
            return true;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 0x7E || (c < 0x20 && c != '\n' && c != '\r' && c != '\t')) {
                return false;
            }
        }
        return true;
    }

    private void copyResult() {
        String text = sLastQrText;
        if (text == null) {
            text = resultText == null ? null : resultText.getText().toString();
        }
        if (text == null || text.isEmpty()) {
            return;
        }
        copyToClipboard(text);
        btnCopy.animate().scaleX(0.85f).scaleY(0.85f).setDuration(90)
                .withEndAction(() -> btnCopy.animate()
                        .scaleX(1f).scaleY(1f).setDuration(140).start())
                .start();
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("maimaihelper", text));
            toast(R.string.qr_copied);
        }
    }

    // ------------------------------------------------------------ 状态

    private void showIdle() {
        stopPulse();
        expired = false;
        WidgetStore.setExpired(this, false);
        hideImageArea();
        sLastBitmap = null;
        sLastQrText = null;
        stateBox.setVisibility(View.VISIBLE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_qr);
        stateIcon.setColorFilter(color(R.color.on_surface_variant));
        progress.setVisibility(View.GONE);
        stateTitle.setText(R.string.state_empty);
        stateDetail.setText(R.string.state_empty_detail);
        btnFetch.setText(R.string.action_fetch);
        showButton(true);
    }

    private void showNotConfigured() {
        stopPulse();
        hideImageArea();
        stateBox.setVisibility(View.VISIBLE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_qr);
        stateIcon.setColorFilter(color(R.color.on_surface_variant));
        progress.setVisibility(View.GONE);
        stateTitle.setText(R.string.state_not_configured);
        stateDetail.setText(R.string.state_not_configured_detail);
        btnFetch.setText(R.string.action_fetch);
        showButton(true);
    }

    private void showLoading() {
        hideImageArea();
        sLastBitmap = null;
        sLastQrText = null;
        stateBox.setVisibility(View.VISIBLE);
        stateBox.setAlpha(1f);
        stateIcon.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        stateTitle.setText(R.string.state_qr_loading);
        stateDetail.setText(R.string.state_qr_loading_detail);
        showButton(false);
        startPulse();
    }

    private void showOffline() {
        stopPulse();
        hideImageArea();
        offlineShown = true;
        stateBox.setVisibility(View.VISIBLE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_globe_off);
        stateIcon.setColorFilter(color(R.color.on_surface_variant));
        progress.setVisibility(View.GONE);
        stateTitle.setText(R.string.state_offline);
        stateDetail.setText(R.string.state_offline_detail);
        showButton(false);
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) {
            return true;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network network = cm.getActiveNetwork();
                if (network == null) {
                    return false;
                }
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                return caps != null
                        && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Throwable t) {
            return true;
        }
    }

    private void registerNetworkMonitor() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }
        try {
            cm.unregisterNetworkCallback(networkCallback);
        } catch (Throwable ignored) {
        }
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            cm.registerNetworkCallback(request, networkCallback);
        } catch (Throwable ignored) {
        }
    }

    private void unregisterNetworkMonitor() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) {
            return;
        }
        try {
            cm.unregisterNetworkCallback(networkCallback);
        } catch (Throwable ignored) {
        }
    }

    /** 网络恢复/断开时刷新主界面状态，恢复后不弹任何提示。 */
    private void refreshNetworkState() {
        if (rebuilding) {
            return;
        }
        if (!isOnline()) {
            if (!offlineShown) {
                showOffline();
            }
            return;
        }
        if (!offlineShown) {
            return;
        }
        offlineShown = false;
        if (!configured()) {
            showNotConfigured();
        } else if (sLastBitmap != null) {
            showBitmap(sLastBitmap, false);
            if (sLastQrText != null) {
                showResult(sLastQrText, false);
            }
        } else {
            showIdle();
        }
    }

    private void showFailure(String detail) {
        stopPulse();
        hideImageArea();
        sLastBitmap = null;
        sLastQrText = null;
        stateBox.setVisibility(View.VISIBLE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_qr);
        stateIcon.setColorFilter(color(R.color.error));
        progress.setVisibility(View.GONE);
        stateTitle.setText(R.string.state_failed);
        String d = (detail == null || detail.isEmpty())
                ? str(R.string.err_not_image) : detail;
        stateDetail.setText(d + "\n" + str(R.string.state_failed_detail));
        btnFetch.setText(R.string.action_retry);
        showButton(true);
    }

    private void showBitmap(Bitmap bmp, boolean animate) {
        stopPulse();
        expired = false;
        WidgetStore.setExpired(this, false);
        stateBox.setVisibility(View.GONE);
        card.setVisibility(View.VISIBLE);
        actionRow.setVisibility(View.VISIBLE);
        resultBox.setVisibility(View.GONE);
        image.setAlpha(0f);
        image.setBackgroundResource(drawable(R.drawable.bg_image_round));
        image.setImageBitmap(bmp);
        btnParse.setEnabled(true);
        btnParse.setText(R.string.action_parse);
        applyBitmapSize(bmp, animate);
        refreshStatusRow();
    }

    private void applyBitmapSize(final Bitmap bmp, final boolean animate) {
        if (pageHome.getWidth() > 0) {
            fitCardToBitmap(bmp);
            revealBitmap(animate);
            return;
        }
        if (lastImageSize != null) {
            // 换肤重建时窗口尺寸没变，直接套用上次结果，首帧即最终布局
            image.setLayoutParams(new FrameLayout.LayoutParams(
                    lastImageSize[0], lastImageSize[1]));
            revealBitmap(animate);
            return;
        }
        fitWhenLaidOut(bmp, () -> revealBitmap(animate));
    }

    private void revealBitmap(boolean animate) {
        if (animate && hyper) {
            // HyperOS：略微放大后回落，画面像“浮现”出来
            image.setAlpha(0f);
            image.setScaleX(1.04f);
            image.setScaleY(1.04f);
            image.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(360)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        } else if (animate) {
            image.setAlpha(0f);
            image.setScaleX(0.96f);
            image.setScaleY(0.96f);
            image.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(280)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else {
            image.setAlpha(1f);
            image.setScaleX(1f);
            image.setScaleY(1f);
        }
    }

    private void showButton(boolean show) {
        if (show) {
            btnFetch.setVisibility(View.VISIBLE);
            btnFetch.setAlpha(0f);
            btnFetch.setScaleX(0.92f);
            btnFetch.setScaleY(0.92f);
            btnFetch.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(200)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else {
            btnFetch.setVisibility(View.GONE);
        }
    }

    private void startPulse() {
        if (pulse == null) {
            if (hyper) {
                // HyperOS：整块内容轻微呼吸（透明度 + 尺寸一起走），比单纯闪透明度柔和
                ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
                anim.setDuration(900);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setRepeatMode(ValueAnimator.REVERSE);
                anim.setInterpolator(new DecelerateInterpolator());
                anim.addUpdateListener(a -> {
                    float t = (float) a.getAnimatedValue();
                    stateBox.setAlpha(0.72f + 0.28f * t);
                    float scale = 0.985f + 0.015f * t;
                    stateBox.setScaleX(scale);
                    stateBox.setScaleY(scale);
                });
                pulse = anim;
            } else {
                ObjectAnimator alpha = ObjectAnimator.ofFloat(stateBox, "alpha", 0.55f, 1f);
                alpha.setRepeatCount(ValueAnimator.INFINITE);
                alpha.setRepeatMode(ValueAnimator.REVERSE);
                alpha.setDuration(820);
                pulse = alpha;
            }
        }
        pulse.cancel();
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) {
            pulse.cancel();
        }
        if (stateBox != null) {
            stateBox.setAlpha(1f);
            stateBox.setScaleX(1f);
            stateBox.setScaleY(1f);
        }
    }

    private void animateImageTap() {
        image.animate().scaleX(0.99f).scaleY(0.99f).setDuration(90)
                .withEndAction(() -> image.animate().scaleX(1f).scaleY(1f).setDuration(160).start())
                .start();
    }

    // ------------------------------------------------------------ 尺寸

    /** 图片按宽度适配，纵向按比例，超出后可滚动查看。 */
    private void fitCardToBitmap(final Bitmap bmp) {
        if (bmp == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) {
            return;
        }
        int availW = homeScroll.getWidth() - homeScroll.getPaddingLeft() - homeScroll.getPaddingRight();
        if (availW <= 0) {
            fitWhenLaidOut(bmp, null);
            return;
        }
        int pad = (int) dp(16);
        float scale = (availW - 2 * pad) / (float) bmp.getWidth();
        scale = Math.max(0.05f, Math.min(scale, 3f));
        int w = Math.max(1, Math.round(bmp.getWidth() * scale) + 2 * pad);
        int h = Math.max(1, Math.round(bmp.getHeight() * scale) + 2 * pad);
        lastImageSize = new int[]{w, h};
        image.setLayoutParams(new FrameLayout.LayoutParams(w, h));
    }

    private void fitWhenLaidOut(final Bitmap bmp, final Runnable after) {
        if (pendingFit != null && pageHome != null) {
            pageHome.removeOnLayoutChangeListener(pendingFit);
            pendingFit = null;
        }
        pendingFit = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (pageHome.getWidth() > 0 && pageHome.getHeight() > 0) {
                pageHome.removeOnLayoutChangeListener(pendingFit);
                pendingFit = null;
                fitCardToBitmap(bmp);
                if (after != null) {
                    after.run();
                }
            }
        };
        pageHome.addOnLayoutChangeListener(pendingFit);
    }

    /** 空态/加载/失败时收起图片、按钮与结果卡片。 */
    private void hideImageArea() {
        if (image != null) {
            image.setAlpha(1f);
        }
        if (card != null) {
            card.setVisibility(View.GONE);
        }
        if (actionRow != null) {
            actionRow.setVisibility(View.GONE);
        }
        if (resultBox != null) {
            resultBox.setVisibility(View.GONE);
        }
        if (image != null) {
            image.setBackground(null);
            image.setImageDrawable(null);
            image.setAlpha(0f);
        }
    }

    // ------------------------------------------------------------ 其它

    private View.OnTouchListener pressScale() {
        return (v, e) -> {
            float down = hyper ? 0.94f : 0.96f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(down).scaleY(down)
                            .setDuration(hyper ? 80 : 90)
                            .setInterpolator(hyper
                                    ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                                    : new DecelerateInterpolator())
                            .start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(hyper ? 260 : 150)
                            .setInterpolator(hyper
                                    ? new android.view.animation.OvershootInterpolator(2.2f)
                                    : new DecelerateInterpolator())
                            .start();
                    break;
                default:
                    break;
            }
            return false;
        };
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.5";
        }
    }

    /** 首次安装后引导用户去配置连接，只弹一次。 */
    private void maybeShowSetupHint() {
        if (uiPrefs.getBoolean(KEY_SETUP_HINT, false)) {
            return;
        }
        uiPrefs.edit().putBoolean(KEY_SETUP_HINT, true).apply();
        ui.postDelayed(this::showSetupHint, 420);
    }

    private void showSetupHint() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(themeCtx)
                .setTitle(R.string.hint_setup_title)
                .setMessage(R.string.hint_setup_body)
                .setPositiveButton(R.string.action_open_settings, (d, w) -> {
                    selectTab(TAB_SETTINGS);
                    openDetail(DETAIL_QR);
                })
                .setNegativeButton(R.string.action_later, null)
                .create();
        dialog.show();
        styleDialog(dialog);
    }

    private void showLicense() {
        AlertDialog dialog = new AlertDialog.Builder(themeCtx)
                .setTitle(R.string.license_title)
                .setMessage(R.string.license_body)
                .setPositiveButton(R.string.action_close, null)
                .create();
        dialog.show();
        styleDialog(dialog);
    }

    private long currentVersionCode() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 请求仓库 VERSION 文件检查是否有新版本。 */
    private void checkForUpdates() {
        if (updateChecking) {
            return;
        }
        updateChecking = true;
        toast(R.string.update_checking);
        updateNet.execute(() -> {
            try {
                UpdateChecker.Info info = UpdateChecker.fetch();
                ui.post(() -> {
                    updateChecking = false;
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    showUpdateResult(info);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    updateChecking = false;
                    if (!isFinishing() && !isDestroyed()) {
                        toast(R.string.update_failed);
                    }
                });
            }
        });
    }

    private void showUpdateResult(UpdateChecker.Info info) {
        long currentCode = currentVersionCode();
        if (info.versionCode > currentCode) {
            String notes = info.notes == null || info.notes.isEmpty()
                    ? str(R.string.update_no_notes) : info.notes;
            String body = String.format(Locale.getDefault(), str(R.string.update_dialog_body),
                    versionName(), currentCode, info.versionName, info.versionCode, notes);
            String title = String.format(Locale.getDefault(),
                    str(R.string.update_available_title), info.versionName);
            AlertDialog dialog = new AlertDialog.Builder(themeCtx)
                    .setTitle(title)
                    .setMessage(body)
                    .setPositiveButton(R.string.update_open_repo, (d, w) -> openRepository())
                    .setNegativeButton(R.string.action_close, null)
                    .create();
            dialog.show();
            styleDialog(dialog);
        } else {
            toast(R.string.update_latest, versionName());
        }
    }

    private void openRepository() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(UpdateChecker.REPO_URL)));
        } catch (Exception e) {
            toast(R.string.update_failed);
        }
    }

    private void styleDialog(AlertDialog dialog) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    themeCtx.getResources().getDrawable(drawable(R.drawable.bg_dialog), themeCtx.getTheme()));
        }
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextColor(color(R.color.on_surface_variant));
        }
        TextView title = dialog.findViewById(
                getResources().getIdentifier("alertTitle", "id", "android"));
        if (title != null) {
            title.setTextColor(color(R.color.on_surface));
        }
        if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(accent());
        }
        if (dialog.getButton(AlertDialog.BUTTON_NEGATIVE) != null) {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(accent());
        }
    }

    /**
     * 系统日夜、字号、横竖屏变化不再交给系统销毁重建 Activity。
     * 系统重建会先画一帧旧主题的 windowBackground，深色切换就表现为「闪一下再变黑」；
     * 这里统一走自己的幕布 + 溶解，过渡和手动切换完全一致。
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerNetworkMonitor();
        refreshNetworkState();
        AutoRefresh.cancel(this);
        restartAutoTimer();
        registerQrReceiver();
        refreshStatusRow();
        updateShizukuStatus();
        KeepAliveService.sync(this);
        maybeAskNotification();
        if (ShizukuKeepAlive.enabled(this) && ShizukuKeepAlive.isWhitelisted(this)) {
            // 系统「忽略电池优化」授权回来：补一次分组 / appops，并让服务常驻
            shizukuAppliedOnce = true;
            KeepAliveService.sync(this);
        } else if (!shizukuAppliedOnce && ShizukuKeepAlive.enabled(this)
                && ShizukuKeepAlive.available() && ShizukuKeepAlive.granted()) {
            applyShizuku(true);
        }
        if (tab == TAB_STATUS
                && System.currentTimeMillis() - statusFetchedAt > 60000L) {
            loadStatus(false);
        }
        if (tab == TAB_SEARCH && searchLibrary == null && !searchLibraryLoading) {
            loadSearchLibrary(false);
        }
    }

    @Override
    protected void onPause() {
        unregisterNetworkMonitor();
        ui.removeCallbacks(autoTick);
        ui.removeCallbacks(statusTick);
        statusGen++;
        if (KeepAliveService.active(this)) {
            AutoRefresh.cancel(this);
            KeepAliveService.sync(this);
        } else {
            AutoRefresh.apply(this);
        }
        unregisterQrReceiver();
        super.onPause();
    }

    // ------------------------------------------------------------ 通知权限

    /** 后台保活开启但还没授权通知时，主动说明一次。 */
    private void maybeAskNotification() {
        if (rationaleShown) {
            return;
        }
        if (!KeepAliveService.enabled(this) && !ShizukuKeepAlive.enabled(this)) {
            return;
        }
        if (!needsNotificationPermission()) {
            return;
        }
        rationaleShown = true;
        showNotificationRationale(!KeepAliveService.enabled(this) && ShizukuKeepAlive.enabled(this));
    }

    private boolean needsNotificationPermission() {
        return Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED;
    }

    /** 先解释用途，再弹系统授权框。 */
    private void showNotificationRationale() {
        showNotificationRationale(false);
    }

    private void showNotificationRationale(boolean forShizuku) {
        pendingShizukuAfterNotify = forShizuku;
        AlertDialog dialog = new AlertDialog.Builder(themeCtx)
                .setTitle(R.string.notify_rationale_title)
                .setMessage(R.string.notify_rationale_body)
                .setPositiveButton(R.string.notify_rationale_ok,
                        (d, w) -> requestNotificationPermission())
                .setNegativeButton(R.string.notify_rationale_later,
                        (d, w) -> declineNotificationRationale())
                .create();
        dialog.setOnCancelListener(d -> declineNotificationRationale());
        dialog.show();
        styleDialog(dialog);
    }

    private void declineNotificationRationale() {
        if (pendingShizukuAfterNotify) {
            pendingShizukuAfterNotify = false;
            if (switchShizuku.isChecked()) {
                disableShizuku();
            }
            return;
        }
        switchKeepAlive.setChecked(false);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9001);
        } else {
            KeepAliveService.setEnabled(this, true);
            KeepAliveService.sync(this);
            restartAutoTimer();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 9001) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        boolean forShizuku = pendingShizukuAfterNotify;
        pendingShizukuAfterNotify = false;
        if (granted) {
            if (forShizuku) {
                ShizukuKeepAlive.setEnabled(this, true);
                enableShizuku(false);
                KeepAliveService.sync(this);
                restartAutoTimer();
            } else {
                KeepAliveService.setEnabled(this, true);
                KeepAliveService.sync(this);
                restartAutoTimer();
            }
        } else {
            if (forShizuku) {
                if (switchShizuku.isChecked()) {
                    disableShizuku();
                } else {
                    ShizukuKeepAlive.setEnabled(this, false);
                    KeepAliveService.sync(this);
                }
            } else if (switchKeepAlive.isChecked()) {
                switchKeepAlive.setChecked(false);
            } else {
                KeepAliveService.setEnabled(this, false);
                KeepAliveService.sync(this);
            }
            toast(R.string.notify_denied);
        }
    }

    // ------------------------------------------------------------ 后台取图回传

    private void registerQrReceiver() {
        if (qrUpdatedReceiver != null) {
            return;
        }
        qrUpdatedReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent == null ? null : intent.getAction();
                if (QrExpiry.ACTION_EXPIRED.equals(action)) {
                    expired = true;
                    sLastBitmap = null;
                    sLastQrText = null;
                    showExpired();
                } else {
                    onQrPushed();
                }
            }
        };
        IntentFilter filter = new IntentFilter(QrWidgetProvider.ACTION_QR_UPDATED);
        filter.addAction(QrExpiry.ACTION_EXPIRED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(qrUpdatedReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(qrUpdatedReceiver, filter);
            }
        } catch (Throwable t) {
            qrUpdatedReceiver = null;
        }
    }

    private void unregisterQrReceiver() {
        if (qrUpdatedReceiver == null) {
            return;
        }
        try {
            unregisterReceiver(qrUpdatedReceiver);
        } catch (Throwable ignored) {
        }
        qrUpdatedReceiver = null;
    }

    /** 后台定时或小组件取到新图：界面直接换成同一张，不再重复请求。 */
    private void onQrPushed() {
        if (rebuilding || !configured() || !sessionStarted) {
            return;
        }
        // 手动获取进行中时让手动那条链路先走完
        if (progress != null && progress.getVisibility() == View.VISIBLE) {
            return;
        }
        Bitmap bmp = WidgetStore.loadLast(this, 1600);
        if (bmp == null) {
            return;
        }
        sLastBitmap = bmp;
        sLastQrText = null;
        showBitmap(bmp, false);
    }

    // ------------------------------------------------------------ 查歌 / 谱面识别

    private void loadSearchLibrary(boolean force) {
        if (searchLibraryLoading) {
            return;
        }
        if (!force && searchLibrary != null) {
            if (searchMatches != null) {
                renderSearchResults(searchMatches, false);
                setSearchCount(searchMatches.size(),
                        Math.min(searchMatches.size(), SearchClient.MAX_RESULTS));
            } else if (lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
                runSearch(lastSearchQuery);
            } else {
                searchStatus.setText(themeCtx.getString(
                        R.string.search_ready, searchLibrary.songs.size()));
            }
            return;
        }
        searchLibraryLoading = true;
        final int gen = ++libraryGen;
        showSearchBusy(R.string.search_loading_lib);
        searchNet.execute(() -> {
            try {
                final SearchClient.Library lib = SearchClient.loadLibrary(this, force);
                ui.post(() -> {
                    if (gen != libraryGen || isFinishing()) {
                        return;
                    }
                    searchLibraryLoading = false;
                    searchLibrary = lib;
                    if (searchBusyRes != R.string.search_uploading) {
                        hideSearchBusy();
                        if (lastSearchQuery != null && !lastSearchQuery.isEmpty()) {
                            runSearch(lastSearchQuery);
                        } else {
                            searchStatus.setText(themeCtx.getString(
                                    R.string.search_ready, lib.songs.size()));
                        }
                    }
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (gen != libraryGen || isFinishing()) {
                        return;
                    }
                    searchLibraryLoading = false;
                    hideSearchBusy();
                    searchStatus.setText(themeCtx.getString(
                            R.string.search_error, networkMessage(e)));
                });
            }
        });
    }

    private void doSearch() {
        String q = inputSearch.getText().toString().trim();
        if (q.isEmpty()) {
            searchStatus.setText(R.string.search_hint);
            return;
        }
        lastSearchQuery = q;
        hideSearchKeyboard();
        if (searchLibrary == null) {
            loadSearchLibrary(false);
            return;
        }
        runSearch(q);
    }

    private void runSearch(final String query) {
        final SearchClient.Library lib = searchLibrary;
        if (lib == null) {
            return;
        }
        final int gen = ++searchGen;
        searchResults.removeAllViews();
        showSearchBusy(R.string.search_loading);
        searchNet.execute(() -> {
            final List<SearchClient.Match> matches = SearchClient.search(lib, query);
            ui.post(() -> {
                if (gen != searchGen || isFinishing()) {
                    return;
                }
                hideSearchBusy();
                renderSearchResults(matches, true);
            });
        });
    }

    private void showSearchBusy(int msgRes) {
        searchBusyRes = msgRes;
        if (searchProgress != null) {
            searchProgress.setVisibility(View.VISIBLE);
        }
        if (searchStatus != null) {
            searchStatus.setText(msgRes);
        }
    }

    private void hideSearchBusy() {
        searchBusyRes = 0;
        if (searchProgress != null) {
            searchProgress.setVisibility(View.GONE);
        }
    }

    private void setSearchCount(int total, int shown) {
        if (total > shown) {
            searchStatus.setText(themeCtx.getString(
                    R.string.search_count_capped, total, shown));
        } else {
            searchStatus.setText(themeCtx.getString(R.string.search_count, total));
        }
    }

    private void renderSearchResults(List<SearchClient.Match> matches, boolean updateStatus) {
        if (searchResults == null) {
            return;
        }
        searchMatches = matches;
        searchResults.removeAllViews();
        if (updateStatus) {
            if (matches == null || matches.isEmpty()) {
                searchStatus.setText(R.string.search_empty);
            } else {
                setSearchCount(matches.size(),
                        Math.min(matches.size(), SearchClient.MAX_RESULTS));
            }
        }
        if (matches == null || matches.isEmpty()) {
            return;
        }
        int limit = Math.min(matches.size(), SearchClient.MAX_RESULTS);
        for (int i = 0; i < limit; i++) {
            searchResults.addView(buildResultCard(matches.get(i)));
        }
    }

    private View buildResultCard(final SearchClient.Match match) {
        final SearchClient.Song song = match.song;
        LinearLayout box = new LinearLayout(themeCtx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackgroundResource(drawable(R.drawable.bg_item));
        box.setClickable(true);
        box.setFocusable(true);
        box.setPadding((int) dp(12), (int) dp(12), (int) dp(8), (int) dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) dp(8);
        box.setLayoutParams(lp);

        ImageView cover = new ImageView(themeCtx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable coverBg = new GradientDrawable();
        coverBg.setShape(GradientDrawable.RECTANGLE);
        coverBg.setCornerRadius(dp(12));
        coverBg.setColor(color(R.color.surface_container_high));
        cover.setBackground(coverBg);
        cover.setClipToOutline(true);
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                (int) dp(64), (int) dp(64));
        box.addView(cover, coverLp);
        loadCover(cover, song);

        LinearLayout column = new LinearLayout(themeCtx);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = (int) dp(12);
        box.addView(column, colLp);

        TextView title = new TextView(themeCtx);
        title.setText(song.title);
        title.setTextSize(16);
        title.setTextColor(color(R.color.on_surface));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(title);

        TextView artist = new TextView(themeCtx);
        artist.setText(song.artist == null ? "" : song.artist);
        artist.setTextSize(12);
        artist.setTextColor(color(R.color.on_surface_variant));
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        artistLp.topMargin = (int) dp(3);
        column.addView(artist, artistLp);

        if (song.charts != null && !song.charts.isEmpty()) {
            LinearLayout rowsBox = new LinearLayout(themeCtx);
            rowsBox.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rowsLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rowsLp.topMargin = (int) dp(5);
            List<String> types = new ArrayList<>();
            for (String t : new String[]{"standard", "dx", "utage"}) {
                if (hasChartType(song, t)) {
                    types.add(t);
                }
            }
            boolean multi = types.size() > 1;
            for (int ti = 0; ti < types.size(); ti++) {
                String type = types.get(ti);
                LinearLayout row = new LinearLayout(themeCtx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                if (ti > 0) {
                    rowLp.topMargin = (int) dp(4);
                }
                row.setLayoutParams(rowLp);
                if (multi || "utage".equals(type)) {
                    TextView label = new TextView(themeCtx);
                    label.setText(typeLabel(type));
                    label.setTextSize(10);
                    label.setTextColor(color(R.color.on_surface_variant));
                    label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                    label.setSingleLine(true);
                    LinearLayout.LayoutParams labelLp = multi
                            ? new LinearLayout.LayoutParams((int) dp(32),
                                    LinearLayout.LayoutParams.WRAP_CONTENT)
                            : new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                    labelLp.rightMargin = (int) dp(2);
                    row.addView(label, labelLp);
                }
                List<SearchClient.Chart> charts = new ArrayList<>();
                for (SearchClient.Chart c : song.charts) {
                    if (type.equals(chartType(c))) {
                        charts.add(c);
                    }
                }
                java.util.Collections.sort(charts,
                        (a, b) -> Integer.compare(a.difficulty, b.difficulty));
                if (multi && !"utage".equals(type)) {
                    for (int d = 0; d < 5; d++) {
                        SearchClient.Chart chartForLevel = null;
                        for (SearchClient.Chart c : charts) {
                            if (c.difficulty == d) {
                                chartForLevel = c;
                                break;
                            }
                        }
                        LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(
                                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                        if (d > 0) {
                            slotLp.leftMargin = (int) dp(2);
                        }
                        if (chartForLevel != null) {
                            row.addView(difficultyConstantPill(chartForLevel), slotLp);
                        } else {
                            row.addView(new View(themeCtx), slotLp);
                        }
                    }
                } else {
                    for (int i = 0; i < charts.size(); i++) {
                        TextView pill = difficultyConstantPill(charts.get(i));
                        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                        if (i > 0) {
                            pillLp.leftMargin = (int) dp(3);
                        }
                        row.addView(pill, pillLp);
                    }
                }
                rowsBox.addView(row);
            }
            column.addView(rowsBox, rowsLp);
        }

        ImageView chevron = new ImageView(themeCtx);
        chevron.setImageResource(drawable(R.drawable.ic_chevron_right));
        chevron.setImageTintList(ColorStateList.valueOf(color(R.color.on_surface_variant)));
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(
                (int) dp(20), (int) dp(20));
        chevLp.leftMargin = (int) dp(4);
        box.addView(chevron, chevLp);

        box.setOnClickListener(v -> openSongDetail(match, true));
        return box;
    }

    private void loadCover(final ImageView view, final SearchClient.Song song) {
        if (view == null || song == null) {
            return;
        }
        final String key = song.id > 0 ? ("id:" + song.id) : SearchClient.coverUrl(song);
        if (key == null || key.isEmpty()) {
            return;
        }
        final Bitmap cached = coverCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
            return;
        }
        view.setTag(key);
        final Context app = getApplicationContext();
        coverNet.execute(() -> {
            final Bitmap bmp = SearchClient.loadCoverBitmap(app, song);
            if (bmp == null) {
                return;
            }
            ui.post(() -> {
                if (isFinishing()) {
                    return;
                }
                coverCache.put(key, bmp);
                if (key.equals(view.getTag())) {
                    view.setImageBitmap(bmp);
                }
            });
        });
    }

    private static boolean hasChartType(SearchClient.Song song, String type) {
        if (song == null || song.charts == null) {
            return false;
        }
        for (SearchClient.Chart c : song.charts) {
            if (type.equals(chartType(c))) {
                return true;
            }
        }
        return false;
    }

    /** 同一首歌既有经典谱面又有 DX 谱面。 */
    private static boolean hasBothTypes(SearchClient.Song song) {
        return hasChartType(song, "standard") && hasChartType(song, "dx");
    }

    private static String chartType(SearchClient.Chart c) {
        if (c == null || c.type == null || c.type.isEmpty()) {
            return "standard";
        }
        return c.type.toLowerCase(java.util.Locale.ROOT);
    }

    private String utageTag(SearchClient.Chart c) {
        StringBuilder sb = new StringBuilder();
        if (c.kanji != null && !c.kanji.isEmpty()) {
            sb.append(c.kanji);
        }
        if (c.description != null && !c.description.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(c.description);
        }
        if (c.buddy) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append("BUDDY");
        }
        return sb.length() == 0 ? str(R.string.chart_type_utage) : sb.toString();
    }

    private TextView difficultyBadge(SearchClient.Chart c) {
        boolean utage = "utage".equals(chartType(c));
        TextView badge = new TextView(themeCtx);
        badge.setText(utage ? str(R.string.chart_type_utage) : difficultyName(c.difficulty));
        badge.setTextSize(9);
        badge.setTextColor(utage ? 0xFF1D1B20
                : (c.difficulty == 3 ? Color.WHITE : 0xFF1D1B20));
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setSingleLine(true);
        badge.setGravity(Gravity.CENTER);
        int padH = (int) dp(6);
        int padV = (int) dp(2);
        badge.setPadding(padH, padV, padH, padV);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(4));
        bg.setColor(utage ? 0xFFF75BA8 : difficultyColor(c.difficulty));
        badge.setBackground(bg);
        return badge;
    }

    /** 搜索结果卡片中的定数色块：难度代表色 + 该难度定数。 */
    private TextView difficultyConstantPill(SearchClient.Chart c) {
        boolean utage = "utage".equals(chartType(c));
        String constant = SearchClient.formatConstant(c.levelValue);
        if (constant.isEmpty()) {
            constant = (c.level == null || c.level.trim().isEmpty()) ? "-" : c.level.trim();
        }
        TextView pill = new TextView(themeCtx);
        pill.setText(constant);
        pill.setTextSize(11);
        pill.setTextColor(utage || c.difficulty != 3 ? 0xFF1D1B20 : Color.WHITE);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setSingleLine(true);
        pill.setGravity(Gravity.CENTER);
        int padH = (int) dp(4);
        int padV = (int) dp(3);
        pill.setPadding(padH, padV, padH, padV);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(6));
        bg.setColor(utage ? 0xFFF75BA8 : difficultyColor(c.difficulty));
        pill.setBackground(bg);
        return pill;
    }

    private static int difficultyColor(int difficulty) {
        switch (difficulty) {
            case 0:
                return 0xFF6FD43D;
            case 1:
                return 0xFFF8B709;
            case 2:
                return 0xFFFF818D;
            case 3:
                return 0xFF9F51DC;
            case 4:
                return 0xFFDDABFF;
            default:
                return 0xFFDDABFF;
        }
    }

    private String levelWithConstant(SearchClient.Chart c) {
        StringBuilder sb = new StringBuilder();
        if (c.level != null) {
            sb.append(c.level);
        }
        String constant = SearchClient.formatConstant(c.levelValue);
        if (!constant.isEmpty()) {
            sb.append(" (").append(constant).append(')');
        }
        return sb.toString();
    }

    private void openSongDetail(SearchClient.Match match, boolean animate) {
        if (searchDetail == null || match == null || match.song == null) {
            return;
        }
        songDetailMatch = match;
        songDetailShowing = true;
        hideSearchKeyboard();
        songDetailTitle.setText(match.song.title == null ? "" : match.song.title);
        buildSongDetail(match);
        songDetailScroll.scrollTo(0, 0);
        searchDetail.setVisibility(View.VISIBLE);
        if (!animate) {
            searchDetail.setAlpha(1f);
            searchDetail.setTranslationX(0f);
            searchScroll.setAlpha(0f);
            searchScroll.setTranslationX(0f);
            searchScroll.setVisibility(View.GONE);
            return;
        }
        if (hyper) {
            float width = getResources().getDisplayMetrics().widthPixels;
            searchDetail.setAlpha(0.35f);
            searchDetail.setTranslationX(width * 0.28f);
            searchDetail.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
            searchScroll.animate()
                    .alpha(0f)
                    .translationX(-dp(28))
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .withEndAction(() -> {
                        searchScroll.setVisibility(View.GONE);
                        searchScroll.setTranslationX(0f);
                    })
                    .start();
            return;
        }
        searchDetail.setAlpha(0f);
        searchDetail.setTranslationX(dp(24));
        searchDetail.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        searchScroll.animate()
                .alpha(0f)
                .setDuration(140)
                .withEndAction(() -> searchScroll.setVisibility(View.GONE))
                .start();
    }

    private void closeSongDetail(boolean animate) {
        if (!songDetailShowing) {
            return;
        }
        songDetailShowing = false;
        hideSearchKeyboard();
        searchScroll.setVisibility(View.VISIBLE);
        if (!animate) {
            searchScroll.setAlpha(1f);
            searchScroll.setTranslationX(0f);
            searchDetail.setVisibility(View.GONE);
            return;
        }
        if (hyper) {
            float width = getResources().getDisplayMetrics().widthPixels;
            searchScroll.setAlpha(0f);
            searchScroll.setTranslationX(-dp(28));
            searchScroll.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
            searchDetail.animate()
                    .alpha(0f)
                    .translationX(width * 0.28f)
                    .setDuration(260)
                    .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                    .withEndAction(() -> searchDetail.setVisibility(View.GONE))
                    .start();
            return;
        }
        searchScroll.setAlpha(0f);
        searchScroll.setTranslationX(-dp(16));
        searchScroll.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(200)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        searchDetail.animate()
                .alpha(0f)
                .translationX(dp(24))
                .setDuration(160)
                .withEndAction(() -> searchDetail.setVisibility(View.GONE))
                .start();
    }

    private void buildSongDetail(SearchClient.Match match) {
        if (songDetailBody == null) {
            return;
        }
        songDetailBody.removeAllViews();
        final SearchClient.Song song = match.song;

        LinearLayout header = new LinearLayout(themeCtx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView cover = new ImageView(themeCtx);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable coverBg = new GradientDrawable();
        coverBg.setShape(GradientDrawable.RECTANGLE);
        coverBg.setCornerRadius(dp(16));
        coverBg.setColor(color(R.color.surface_container_high));
        cover.setBackground(coverBg);
        cover.setClipToOutline(true);
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                (int) dp(120), (int) dp(120));
        header.addView(cover, coverLp);
        loadCover(cover, song);

        LinearLayout headCol = new LinearLayout(themeCtx);
        headCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams headColLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        headColLp.leftMargin = (int) dp(14);
        header.addView(headCol, headColLp);

        TextView artist = new TextView(themeCtx);
        artist.setText(song.artist == null ? "" : song.artist);
        artist.setTextSize(14);
        artist.setTextColor(color(R.color.on_surface_variant));
        artist.setMaxLines(2);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        headCol.addView(artist);

        StringBuilder sub = new StringBuilder();
        sub.append("ID ").append(song.id);
        if (song.bpm > 0) {
            sub.append(" · BPM ").append(song.bpm);
        }
        TextView subView = new TextView(themeCtx);
        subView.setText(sub.toString());
        subView.setTextSize(12);
        subView.setTextColor(color(R.color.on_surface_variant));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = (int) dp(6);
        headCol.addView(subView, subLp);

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        headerLp.bottomMargin = (int) dp(14);
        songDetailBody.addView(header, headerLp);

        LinearLayout infoCard = new LinearLayout(themeCtx);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackgroundResource(drawable(R.drawable.bg_card));
        infoCard.setPadding((int) dp(16), (int) dp(14), (int) dp(16), (int) dp(14));
        addInfoRow(infoCard, str(R.string.search_artist), song.artist);
        addInfoRow(infoCard, str(R.string.song_label_genre), song.genre);
        addInfoRow(infoCard, str(R.string.song_label_version), song.version);
        addInfoRow(infoCard, "BPM", song.bpm > 0 ? String.valueOf(song.bpm) : "");
        addInfoRow(infoCard, str(R.string.song_label_id), String.valueOf(song.id));
        if (song.aliases != null && !song.aliases.isEmpty()) {
            addInfoRow(infoCard, str(R.string.song_label_aliases),
                    TextUtils.join(" / ", song.aliases));
        }
        if (hasBothTypes(song)) {
            addInfoRow(infoCard, str(R.string.song_section_charts),
                    str(R.string.chart_both_types));
        }
        songDetailBody.addView(infoCard);

        TextView chartHeader = new TextView(themeCtx);
        chartHeader.setText(R.string.song_section_charts);
        chartHeader.setTextSize(14);
        chartHeader.setTextColor(color(R.color.on_surface_variant));
        chartHeader.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams chartHeaderLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        chartHeaderLp.topMargin = (int) dp(18);
        chartHeaderLp.bottomMargin = (int) dp(6);
        songDetailBody.addView(chartHeader, chartHeaderLp);

        List<SearchClient.Chart> charts = song.charts;
        if (charts == null || charts.isEmpty()) {
            charts = match.charts;
        }
        if (charts == null || charts.isEmpty()) {
            TextView empty = new TextView(themeCtx);
            empty.setText(R.string.song_no_charts);
            empty.setTextSize(13);
            empty.setTextColor(color(R.color.on_surface_variant));
            songDetailBody.addView(empty);
            return;
        }

        List<String> types = new ArrayList<>();
        for (String t : new String[]{"standard", "dx", "utage"}) {
            for (SearchClient.Chart c : charts) {
                if (t.equals(chartType(c))) {
                    types.add(t);
                    break;
                }
            }
        }
        for (String t : types) {
            if (types.size() > 1) {
                TextView section = new TextView(themeCtx);
                section.setText(typeSectionLabel(t));
                section.setTextSize(13);
                section.setTextColor(color(R.color.on_surface_variant));
                section.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                LinearLayout.LayoutParams sectionLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                sectionLp.topMargin = (int) dp(12);
                songDetailBody.addView(section, sectionLp);
            }
            for (SearchClient.Chart c : charts) {
                if (t.equals(chartType(c))) {
                    songDetailBody.addView(buildChartCard(c));
                }
            }
        }
    }

    private void addInfoRow(LinearLayout card, String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            return;
        }
        LinearLayout row = new LinearLayout(themeCtx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) dp(4), 0, (int) dp(4));
        TextView name = new TextView(themeCtx);
        name.setText(label);
        name.setTextSize(13);
        name.setTextColor(color(R.color.on_surface_variant));
        name.setMinWidth((int) dp(64));
        row.addView(name);
        TextView val = new TextView(themeCtx);
        val.setText(value.trim());
        val.setTextSize(13);
        val.setTextColor(color(R.color.on_surface));
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        valLp.leftMargin = (int) dp(8);
        row.addView(val, valLp);
        card.addView(row);
    }

    private View buildChartCard(SearchClient.Chart c) {
        LinearLayout box = new LinearLayout(themeCtx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(drawable(R.drawable.bg_item));
        box.setPadding((int) dp(14), (int) dp(12), (int) dp(14), (int) dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) dp(8);
        box.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(themeCtx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(difficultyBadge(c));
        TextView lv = new TextView(themeCtx);
        lv.setText(levelWithConstant(c));
        lv.setTextSize(16);
        lv.setTextColor(color(R.color.on_surface));
        lv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lvLp.leftMargin = (int) dp(8);
        head.addView(lv, lvLp);
        TextView type = new TextView(themeCtx);
        type.setText("utage".equals(chartType(c)) ? utageTag(c) : typeLabel(c.type));
        type.setTextSize(11);
        type.setTextColor(color(R.color.on_surface_variant));
        LinearLayout.LayoutParams typeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        typeLp.leftMargin = (int) dp(6);
        head.addView(type, typeLp);
        box.addView(head);

        if (c.designer != null && !c.designer.isEmpty() && !"-".equals(c.designer)) {
            TextView designer = new TextView(themeCtx);
            designer.setText(str(R.string.song_label_charter) + " " + c.designer);
            designer.setTextSize(13);
            designer.setTextColor(color(R.color.on_surface_variant));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = (int) dp(6);
            box.addView(designer, dlp);
        }

        int breakdown = c.tap + c.hold + c.slide + c.touch + c.breakCount;
        String notes = "";
        if (breakdown > 0) {
            notes = themeCtx.getString(R.string.song_notes_breakdown,
                    c.noteCount > 0 ? c.noteCount : breakdown,
                    c.tap, c.hold, c.slide, c.touch, c.breakCount);
        } else if (c.noteCount > 0) {
            notes = themeCtx.getString(R.string.search_notes, c.noteCount);
        }
        if (!notes.isEmpty()) {
            TextView notesView = new TextView(themeCtx);
            notesView.setText(notes);
            notesView.setTextSize(12);
            notesView.setTextColor(color(R.color.on_surface_variant));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = (int) dp(6);
            box.addView(notesView, nlp);
        }
        return box;
    }

    private void copySongDetail() {
        SearchClient.Match match = songDetailMatch;
        if (match == null || match.song == null) {
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(match.song.title, detailText(match)));
            }
            toast(R.string.search_copied);
        } catch (Throwable ignored) {
        }
    }

    private String detailText(SearchClient.Match m) {
        SearchClient.Song s = m.song;
        StringBuilder sb = new StringBuilder();
        sb.append(s.title == null ? "" : s.title);
        if (s.artist != null && !s.artist.isEmpty()) {
            sb.append('\n').append(str(R.string.search_artist)).append(' ').append(s.artist);
        }
        if (s.id > 0) {
            sb.append("\nID ").append(s.id);
        }
        if (s.genre != null && !s.genre.isEmpty()) {
            sb.append('\n').append(str(R.string.song_label_genre)).append(' ').append(s.genre);
        }
        if (s.version != null && !s.version.isEmpty()) {
            sb.append('\n').append(str(R.string.song_label_version)).append(' ').append(s.version);
        }
        if (s.bpm > 0) {
            sb.append("\nBPM ").append(s.bpm);
        }
        if (s.aliases != null && !s.aliases.isEmpty()) {
            sb.append('\n').append(str(R.string.song_label_aliases)).append(' ')
                    .append(TextUtils.join(" / ", s.aliases));
        }
        List<SearchClient.Chart> charts = s.charts;
        if (charts == null || charts.isEmpty()) {
            charts = m.charts;
        }
        if (charts != null) {
            for (SearchClient.Chart c : charts) {
                sb.append('\n').append(chartLine(c));
            }
        }
        return sb.toString();
    }

    private String metaLine(SearchClient.Song s) {
        StringBuilder sb = new StringBuilder();
        sb.append("ID ").append(s.id);
        if (s.artist != null && !s.artist.isEmpty()) {
            sb.append(" · ").append(str(R.string.search_artist)).append(' ').append(s.artist);
        }
        if (s.bpm > 0) {
            sb.append(" · BPM ").append(s.bpm);
        }
        if (s.version != null && !s.version.isEmpty()) {
            sb.append(" · ").append(s.version);
        }
        return sb.toString();
    }

    private String chartLine(SearchClient.Chart c) {
        StringBuilder sb = new StringBuilder();
        if ("utage".equals(chartType(c))) {
            sb.append(typeLabel(c.type));
        } else {
            sb.append(typeLabel(c.type)).append(' ').append(difficultyName(c.difficulty));
        }
        if (c.level != null && !c.level.isEmpty()) {
            sb.append(' ').append(c.level);
        }
        String constant = SearchClient.formatConstant(c.levelValue);
        if (!constant.isEmpty()) {
            sb.append(" (").append(constant).append(')');
        }
        if (c.designer != null && !c.designer.isEmpty() && !"-".equals(c.designer)) {
            sb.append(" · ").append(c.designer);
        }
        if (c.noteCount > 0) {
            sb.append(" · ").append(themeCtx.getString(R.string.search_notes, c.noteCount));
        }
        return sb.toString();
    }

    private String typeLabel(String type) {
        if ("dx".equals(type)) {
            return str(R.string.chart_type_dx);
        }
        if ("utage".equals(type)) {
            return str(R.string.chart_type_utage);
        }
        return str(R.string.chart_type_standard);
    }

    private String typeSectionLabel(String type) {
        if ("dx".equals(type)) {
            return str(R.string.chart_section_dx);
        }
        if ("utage".equals(type)) {
            return str(R.string.chart_section_utage);
        }
        return str(R.string.chart_section_standard);
    }

    private static String difficultyName(int difficulty) {
        switch (difficulty) {
            case 0:
                return "BASIC";
            case 1:
                return "ADVANCED";
            case 2:
                return "EXPERT";
            case 3:
                return "MASTER";
            default:
                return "Re:MASTER";
        }
    }

    private String cardText(SearchClient.Match m) {
        StringBuilder sb = new StringBuilder();
        sb.append(m.song.title).append('\n').append(metaLine(m.song));
        for (SearchClient.Chart c : m.charts) {
            sb.append('\n').append(chartLine(c));
        }
        return sb.toString();
    }

    private void pickSearchImage() {
        hideSearchKeyboard();
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, str(R.string.search_image)),
                    REQ_PICK_SEARCH_IMAGE);
        } catch (Throwable t) {
            searchStatus.setText(themeCtx.getString(
                    R.string.search_image_error, networkMessage(t)));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_SEARCH_IMAGE) {
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        final int gen = ++searchGen;
        searchResults.removeAllViews();
        showSearchBusy(R.string.search_uploading);
        searchNet.execute(() -> {
            try {
                byte[] jpeg = readImageForUpload(uri);
                final List<SearchClient.Song> songs =
                        SearchClient.recognizeImage(MainActivity.this, jpeg, searchLibrary);
                ui.post(() -> {
                    if (gen != searchGen || isFinishing()) {
                        return;
                    }
                    hideSearchBusy();
                    renderRecognized(songs);
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    if (gen != searchGen || isFinishing()) {
                        return;
                    }
                    hideSearchBusy();
                    searchStatus.setText(themeCtx.getString(
                            R.string.search_image_error, networkMessage(e)));
                });
            }
        });
    }

    private void renderRecognized(List<SearchClient.Song> songs) {
        List<SearchClient.Match> matches = new ArrayList<>();
        if (songs != null) {
            for (SearchClient.Song s : songs) {
                SearchClient.Match m = new SearchClient.Match();
                m.song = s;
                m.charts = s.charts;
                m.score = 0;
                matches.add(m);
            }
        }
        lastSearchQuery = null;
        searchMatches = matches;
        searchResults.removeAllViews();
        if (matches.isEmpty()) {
            searchStatus.setText(R.string.search_image_empty);
            return;
        }
        searchStatus.setText(themeCtx.getString(R.string.search_image_ok, matches.size()));
        int limit = Math.min(matches.size(), SearchClient.MAX_RESULTS);
        for (int i = 0; i < limit; i++) {
            searchResults.addView(buildResultCard(matches.get(i)));
        }
    }

    private byte[] readImageForUpload(Uri uri) throws Exception {
        byte[] raw;
        InputStream is = getContentResolver().openInputStream(uri);
        if (is == null) {
            throw new Exception("empty image");
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > 24 * 1024 * 1024) {
                    throw new Exception("image too large");
                }
                bos.write(buf, 0, n);
            }
            raw = bos.toByteArray();
        } finally {
            is.close();
        }
        if (raw.length == 0) {
            throw new Exception("empty image");
        }
        // 交给 SearchClient 解码：限制尺寸并按 EXIF 方向摆正，避免重复压缩损失清晰度。
        return raw;
    }

    private String networkMessage(Throwable t) {
        if (t == null) {
            return "";
        }
        String m = t.getMessage();
        if (m == null || m.trim().isEmpty()) {
            return t.getClass().getSimpleName();
        }
        return m.trim();
    }

    private void hideSearchKeyboard() {
        if (inputSearch == null) {
            return;
        }
        try {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(inputSearch.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("tab", tab);
        outState.putString("search_query", textOf(inputSearch));
    }

    @Override
    public void onBackPressed() {
        if (tab == TAB_SETTINGS) {
            if (detailOpen) {
                closeDetail(true);
                return;
            }
            selectTab(TAB_HOME);
            return;
        }
        if (tab == TAB_STATUS) {
            selectTab(TAB_HOME);
            return;
        }
        if (tab == TAB_SEARCH) {
            if (songDetailShowing) {
                closeSongDetail(true);
                return;
            }
            hideSearchKeyboard();
            selectTab(TAB_HOME);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        seq++;
        ui.removeCallbacks(autoTick);
        statusGen++;
        searchGen++;
        stopPulse();
        net.shutdownNow();
        updateNet.shutdownNow();
        statusNet.shutdownNow();
        searchNet.shutdownNow();
        coverNet.shutdownNow();
        coverCache.evictAll();
        try {
            if (shizukuPermissionListener != null) {
                Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener);
            }
            if (shizukuBinderListener != null) {
                Shizuku.removeBinderReceivedListener(shizukuBinderListener);
            }
            if (shizukuDeadListener != null) {
                Shizuku.removeBinderDeadListener(shizukuDeadListener);
            }
        } catch (Throwable ignored) {
        }
        if (isFinishing()) {
            // 关闭应用后不再保留这次取到的图，定时也停掉；下次进入重新手动获取
            sLastBitmap = null;
            sLastQrText = null;
            sessionStarted = false;
            AutoRefresh.disarm(this);
            AutoRefresh.cancel(this);
            KeepAliveService.sync(this);
        }
        super.onDestroy();
    }
}
