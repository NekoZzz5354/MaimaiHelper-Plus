# 鸿蒙更新日志

MaimaiHelper 鸿蒙原生版（HarmonyOS，ArkTS + ArkUI，API 26）。

| 项目  | 值                                                                                                         |
| --- | --------------------------------------------------------------------------------------------------------- |
| 产物  | `maimaihelper-harmony-<版本>.hap`（工程内自签；装真机需用本人证书重签或先装自签根证书）                                                |
| 源码包 | `source-maimaihelper-harmony-<版本>.zip`                                                                    |
| 归档  | WebDAV `harmony/archive/<版本>/`，当前版本在 `harmony/latest/`                                                    |
| 构建  | DevEco Studio 26 自带 hvigor（`assembleHap -p buildMode=release`）+ `hap-sign-tool.jar` 自签，产物 `verify-app` 自检 |
| 版本线 | 与安卓解耦，带 `H` 后缀独立排号；versionCode 按 `1-主-次-构建` 编码（1.2.1H-Fix2 = `1020102`）                                    |

安卓见 [CHANGELOG-Android.md](CHANGELOG-Android.md)，服务端见 [CHANGELOG-Server.md](CHANGELOG-Server.md)。

## 版本总览

| 版本         | versionCode | 主题                             |
| ---------- | ----------- | ------------------------------ |
| 1.2.1H-Fix2 | 1020102     | 沉浸光感接入 barOverlap、修材质与毛玻璃冲突   |
| 1.2.1H-Fix | 1020101     | 修正沉浸光感生效范围、设置页材质选项、基线锁定 API 26 |
| 1.2.0H     | 1020000     | 底部页签改用官方 Tabs + 系统光感材质         |
| 1.1.0H     | 1010000     | 版本线独立、沉浸式修复、HDS 悬浮胶囊页签         |
| 2.3.0R     | 38          | 首个 HAP：工程落地、签名脚本、扫码与网络配置       |

---

## 1.2.1H-Fix2（versionCode 1020102）

**修复：沉浸光感一直「设了但看不见」**

上一版把 `systemMaterial` 的作用范围改对了，但页签栏上依然看不出任何效果。查官方文档后
定位到两处硬伤，都会让材质静默失效：

1. **缺 `barOverlap(true)`**。官方说明是「页签栏与 `TabContent` 重叠，重叠后才有可透的背景」。
   不设置时内容不会滑到栏下方，栏背后是纯色页面底，材料层叠上去与背景同色，肉眼等于没变化。
2. **`barBackgroundBlurStyle(BlurStyle.COMPONENT_THICK)` 与材质同时设置**。
   `ImmersiveMaterial` 会接管背景色、描边与阴影，官方明确不建议再叠加 backgroundColor / blur / shadow；
   两者共存时毛玻璃把材料层盖住了。

修复内容：

- 显式声明 `.barPosition(BarPosition.End)`——沉浸光感只在这个位置生效，避免后续属性覆盖后静默失效。
- 加 `.barOverlap(材质是否生效)`：材质生效时开启重叠，材质关闭时保持原来的不重叠布局。
- 毛玻璃改为条件值：材质生效时 `BlurStyle.NONE`，关闭时才用 `COMPONENT_THICK`。
- 材质生效时去掉页签栏上方的分割线（悬浮玻璃栏压一条线很脏）。
- 悬浮栏与内容重叠后，`TabContent` 外层容器按栏高（含手势条）留出底部内边距，
  否则列表最后一行会被玻璃压住。

**关于「为什么只有页签栏有材质」**

不是漏做，是官方限制：除弹窗类与 `Slider` / `Toggle` / `Select` 外，其余组件只在
`Navigation` / `NavDestination` 标题栏与 `BarPosition.End` 的底部 TabBar 生效。
卡片、按钮上设 `systemMaterial` 不会有任何视觉变化，所以那些位置保持纯色。
应用级 `ohos.arkui.UIMaterial.state = enable` 会让 Toggle 等受支持组件自动带上材质，
设置页里的开关本身就会呈现沉浸光感。

## 1.2.1H-Fix（versionCode 1020101）

**修正：沉浸光感只用在该用的地方（本版核心）**

> 1.2.1H 把 `systemMaterial` 挂在了卡片、按钮、胶囊上——代码能编过，但按官方限制那些位置  
> **不会显示任何效果**。本版把无效用法全部撤掉，材质只保留在底部页签栏。

**材质：底部页签换成官方沉浸光感**

- 新增 `common/Material.ets` 统一封装 `uiMaterial.ImmersiveMaterial`。
- **材质只用在底部页签栏一处**。官方对 `systemMaterial` 的生效范围有限制：除弹窗类 / `Slider` /  
  `Toggle` / `Select` 等少数组件可在整页生效外，其余组件只在 `Navigation` / `NavDestination`  
  标题栏，以及 `barPosition` 为 `BarPosition.End` 的底部 TabBar 中生效。卡片、按钮、胶囊  
  设了也不会显示，所以那些位置保持纯色配色——要近似效果得用「半透明底 + blur + 圆角」自己模拟。
- 页签栏走官方悬浮样式 `barFloatingStyle` + `ImmersiveMaterial`：栏体浮起成一条玻璃，  
  两侧留 12vp、离底 6vp，切换时与内容分离。
- 设备不支持（`isImmersiveMaterialSupported()` 为 false）或应用级被禁用时，  
  `Materials.tabBar()` 返回 `undefined`，页签栏退回 `barBackgroundBlurStyle` 全宽毛玻璃，  
  不会出现「没有底色」的白板。

**设置页新增「沉浸光感」区块**

- **组件级开关**：控制底部页签是否使用沉浸材质，即时生效并持久化。
- **设备等级**：只读展示 `getGlobalMaterialLevel()` 的结果  
  （`EXQUISITE` / `GENTLE` / `SMOOTH` → 高 / 中 / 低）。这是设备算力档位，由硬件决定，  
  应用改不了，所以**不做**滑杆或选项。
- **材质厚度**：五档（`ULTRA_THIN` → `ULTRA_THICK`）可调，映射 `ImmersiveStyle`。  
  UI 文案写「材质厚度」，不写「沉浸光感等级」，避免与设备等级混淆。
- **应用级状态**：运行时用 `getMaterialInfo()` 回读 `module.json5` 里的  
  `ohos.arkui.UIMaterial.state`，显示「已启用 / 已禁用 / 跟随默认」；若为 `disable`，  
  开关置灰并提示「组件级设置不会生效」。

**动效：四项全部走官方 API**

- 二维码取码过渡：取码状态一变，卡片从 0.94 缩放 + 透明淡入回原状（`animateTo` +  
  `Curve.FastOutSlowIn`，260ms）。用显式属性动画而不是 if/else 的 `transition`，  
  是因为分支切换时新旧节点的生命周期由框架决定，起点不好控。
- 页签切换：内容整体淡入 + 上移 12vp（`animateTo`，220ms），与 Tabs 自身的指示器位移叠加。
- 倒计时数值滚动：`NumericTextTransition` 数字翻牌，分、秒各一位独立翻，带模糊。  
  **注意**：该 API 只认正整数，`"05"` 这类带前导零的字符串不触发动画，所以前导 0  
  用静态 `Text('0')` 占位。超过一小时（`mm:ss` 变 `hh:mm:ss`）退回普通字符串，不翻牌。
- 符号出现动效：`AppearSymbolEffect`，中心图标每次出现时自带淡入。

**图标：中心二维码改用系统内置符号**

- `Image($r('app.media.ic_qr'))` → `SymbolGlyph($r('sys.symbol.qrcode'))`。  
  系统符号跟着系统字体与渲染策略走、深浅色自动适配，工程里也不用再维护一份矢量图。
- 解析结果卡片右上角的锁图标同样换成 `sys.symbol.ohos_lock`。

**兼容性（重要）**

- `compatibleSdkVersion` / `targetSdkVersion` 从 `5.0.0(12)` 提到 `26.0.0`：  
  沉浸光感（`@ohos.arkui.uiMaterial`）是 API 26 引入的能力，低于 26 的系统没有这个模块，  
  导入即崩，无法做运行时降级。
- 写法必须是纯版本号（`26.0.0`），带括号的 `26.0.0(26)` 会被 hvigor 判为  
  `api version parameter is illegal`。
- 版本号带 `-Fix` 后缀：这是替换 1.2.1H 的修复包，`versionCode` 从 `1020100` 加到  
  `1020101`，保证能覆盖安装。

**其它**

- `sign_local.sh` 去掉了硬编码的 `/opt/hos/...` 模板路径，改为读 `DEVECO_SDK_HOME`；  
  profile 里的 `version-name` / `version-code` 改为从 `AppScope/app.json5` 读取，  
  不再手写（原来固定写 `2.3.0R` / `3000038`，与清单不一致会导致装不上）。
- `build_hap.bat` 改为调用 DevEco 自带 hvigor 与 node，不再依赖工程里不存在的 `hvigorw.bat`。
- 新增 `build_hap_win.sh`：Windows 一站式「编译 → 自签 → 发布」，构建完自动调  
  `release.sh` 上传，不想发布就 `SKIP_PUBLISH=1`。  
  |  |  |  |  
  | --- | --- | --- |
- `release.sh` 支持 `PLATFORM=harmony|android|all` 平台过滤，并在 Windows 上可跑：  
  安卓编译改调 `build-win.sh`、修掉 Python 输出 CRLF 导致的 WebDAV 删除失败与  
  sha256 比对误判、`/workspace` 硬编码改为工程上级目录。
- `release.sh` 发版前自动把三份日志从工作区根目录同步到工程内副本——上传读的是工程内那份，  
  两份容易漂移，之前差点把旧日志传上去。

## 1.2.0H（versionCode 1020000）

**底部页签改用官方组件**

- 删掉自绘的 HDS 胶囊页签（`tabItem` / `tabBar` 两个 `@Builder` 与那块 `brand_tonal` 高亮块），  
  改成 ArkUI 官方 `Tabs` + `TabContent` + `BottomTabBarStyle`：选中态、图标着色、  
  切换动画全部由系统绘制，不再需要自己算位移、也不会再出现「高亮块跑出栏外」。
- 图标仍用鸿蒙系统符号：`TabBarSymbol` 里放 `SymbolGlyphModifier($r('sys.symbol.…'))`，  
  三个页签分别是 `house_fill` / `dot_radiowaves_left_and_right` / `gearshape_fill`。
- 材质走官方接口 `barBackgroundBlurStyle(BlurStyle.COMPONENT_THICK)`（系统组件级光感毛玻璃），  
  底色设为透明，栏高把手势条高度一起算进去，一直铺到屏幕底。
- `scrollable(false)`：纵向滑动留给页面里的列表，不会上下滑着就把页签切走。
- 程序内跳页（未配置时跳设置、保存后回首页）改走 `TabsController.changeIndex`，  
  标题与页签状态同步。

## 1.1.0H（独立版本线，versionCode 1010000）

**单独立项**

- 鸿蒙版本号与 Android 解耦：`1.1.0H`，`H` 后缀标识 HAP 通道；versionCode 改为  
  1-01-00-00 = `1010000`，不再沿用 Android 的 `3000038` 编码。
- 产物改名为 `maimaihelper-harmony-<版本>.hap`，源码包同步为  
  `source-maimaihelper-harmony-<版本>.zip`，归档目录里两端各放各的包。

**状态栏 / 导航条沉浸修复**

- 之前只加载内容不铺满窗口，系统栏一显示，内容就被顶到栏下面，等于「假沉浸」。
- 现在 `setWindowLayoutFullScreen(true)` 先把窗口铺满，系统栏底色设成 `#00000000`，  
  页面再用 `getWindowAvoidArea` 的 `topRect` / `bottomRect` 做内边距避让；  
  `avoidAreaChange` 回调里重算，旋转、折叠、手势/三键导航切换都跟着变。
- 系统栏图标颜色随深浅色反转（`syncSystemBars`），深色下不再出现黑图标压黑底。
- 铺满动作放在 `loadContent` 之前完成，首帧就直接是沉浸态，不会先跳一下。

**UI 更新**

- 底部导航从「贴底通栏 + 自绘 SVG」改成 **HDS 风格悬浮胶囊**：左右各留 16 dp、  
  离底 10 dp，圆角 29 dp，选中项垫一块 `brand_tonal` 色块，切换有 180 ms 摩擦曲线过渡。
- Tab 材质改用**系统材质**：`backgroundBlurStyle(BlurStyle.COMPONENT_THICK, { colorMode: SYSTEM })`，  
  半透明毛玻璃能透出下面滚动的二维码卡片与状态卡，深浅色自动适配。
- Tab 图标换成**鸿蒙系统符号**：`sys.symbol.house_fill` / `sys.symbol.dot_radiowaves_left_and_right` /  
  `sys.symbol.gearshape_fill`，用 `SymbolGlyph` 渲染，不再打包 ic_home / ic_server / ic_settings 三张 SVG。

## 2.3.0R（versionCode 38 · 首个 HAP）

**工程落地与首次真实编译**

- 用 HarmonyOS 命令行工具 5.0.3（`commandline-tools-linux-x64-5.0.3.906.zip`，自带 SDK 5.0.0(12) + hvigor 5.8.9 + Node 18）在 Linux 上完成首次真实编译：`hvigorw assembleHap` → `ets/modules.abc` 122 KB、`resources.index` 13.6 KB、16 个资源文件，release 模式（无 sourceMaps、`debug` 标记为否）。
- 补 `sign_local.sh`：现场生成 Root CA → Sub CA → 应用/Profile 证书，按 `bundle-name` 生成 profile，`sign-app` 后自动 `verify-app` 自检；`build_hap.sh` 一条命令跑完编译 + 自签。
- 本地识别从 `Core Vision Kit barcode.recognize` 改为 **Scan Kit `detectBarcode.decode`**（前者在 API 12 里不导出 `barcode`，编译不过）；图片落应用缓存目录，识别完 `unlink`，票据不留盘。
- `module.json5` 增加 `ohos.net.network_security_config`（放行明文 HTTP），否则自建服务端的 `http://` 地址会被系统拦掉。
- 服务器状态色兼容服务端实际下发的 `ok / degraded / down` 取值，之前只认 `normal / anomaly`，正常状态会显示成灰色。
