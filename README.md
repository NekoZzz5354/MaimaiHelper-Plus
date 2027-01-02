# MaimaiHelper Plus

MaimaiHelper 安卓客户端的社区修改版：在保留原有二维码获取与解析逻辑的基础上，用 Material 3 / Miuix 重做了界面，并加入了服务器状态、查歌与离线识曲、后台保活等能力。

> 当前版本：**3.0.1**（versionCode **49**），单包 APK，内置 Material 3 / Miuix 两套界面，可在应用内切换。

## 功能

- **二维码获取**：填写服务端地址与令牌后向服务端请求登录二维码；支持点击获取、重新获取、测试连接与连接测试。
- **二维码解析**：使用 ZXing 在本机多轮解码（原图 → 反色 → 降采样 → 纯码模式 → 二值化 → 裁剪等），也支持在线解析服务（GoQR / ZXing 在线）与自定义接口。
- **服务器状态**：底部第二个页签，显示舞萌 DX 探针状态（isMaiDown），60 秒自动刷新。
- **查歌**：底部第三个页签，按歌名 / 别名 / 曲师 / 谱师检索 LXNS 曲库，本地缓存 3 天；结果卡片展示曲绘、曲名、曲师及各难度定数色块（经典 / DX / 宴会场），点击进入歌曲详情二级页，查看谱面定数、谱师与物量明细。
- **截图识曲**：本地选图后用 ML Kit 中文离线 OCR 识别截图文案，再按曲名 / 别名模糊匹配曲库，不依赖外部识图接口。
- **曲绘加载**：常规曲目从 LXNS 资源站取图，宴会場曲目走 diving-fish 并互为兜底；图片压缩后缓存，失败时保留占位。
- **外观与语言**：Material 3 / Miuix 双风格、跟随系统 / 浅色 / 深色三档外观；简体中文、繁體中文、English 三语言。
- **后台保活**：前台服务（`specialUse`）+ 部分唤醒锁；可选 Shizuku / Root 方式写入系统省电白名单，并定期重放。Android 13+ 未授予通知权限时不会空转；「后台保活通知」开关本身即可让服务常驻。
- **检查更新**：设置页点击「检查更新」会读取仓库根目录的 `VERSION` 文件（附带时间戳参数破坏缓存），对比 versionCode 后在应用内展示新版本号与更新摘要，并可一键前往仓库。
- **定时获取与有效期**：设置内可开启定时获取（≥60 秒）与二维码有效期（0–300 秒），支持通知、到期提醒与作废旧码。
- **桌面小组件与控制中心磁贴**：2×2 / 3×3 小组件原地刷新二维码，磁贴一键取码。
- **测试模式**：不访问服务器，使用 ZXing 本地生成示例二维码，便于离线验证界面与流程。

## 构建

工程不依赖 Gradle，直接使用 Android 构建工具链编译。

### 依赖

- JDK 21
- Android SDK Build-Tools 34.0.0（`aapt2`、`d8`/`R8`、`apksigner`、`zipalign`）
- Android API 34 平台（脚本默认使用 `platforms/android-34-ext12/android.jar`）
- Python 3（生成资源与打包 APK 时使用）

### Windows

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-win.ps1
```

脚本默认读取以下环境变量（未设置时使用脚本内默认路径，可按本机环境修改）：

- `BT`：Build-Tools 目录
- `AJ`：`android.jar` 路径
- `JAVA_HOME`：JDK 目录
- `KS` / `KSPASS`：签名密钥文件路径与口令

### Linux / macOS

```bash
./build.sh
```

可用环境变量：`BT`、`AJ`、`JAVA_HOME`、`ZX`、`KS`、`KSPASS`、`FLAVOR`（当前仅支持 `md3`）。

### 签名密钥

签名密钥不随仓库分发。构建前请将你的 `maimaihelper-ui.keystore` 放到工程根目录，或通过环境变量 `KS`（路径）与 `KSPASS`（口令）指定；否则构建脚本会提示缺少密钥。

### 产物

```
out/maimaihelper-plus-<VERSION>-md3.apk
```

`VERSION` 文件第一行为 `版本号 versionCode`（当前为 `3.0.1 49`），之后每行是更新摘要；应用内「检查更新」会读取该文件并展示更新内容。

### 离线 OCR 依赖

ML Kit 所需的依赖类、模型与 native 库已打包在仓库中：

- `libs/mlkit-all.jar`
- `app/assets/mlkit-google-ocr-models/`
- `app/jniLibs/{arm64-v8a,armeabi-v7a}/`

一般构建无需重新生成。更换 ML Kit 版本时，先准备 AAR 缓存，再运行：

```bash
python tools/pack_mlkit.py
```

## 仓库结构

```text
maimaihelper-android/
├─ app/
│  ├─ src/vip/cdms/maimaihelper/   Java 源码（MainActivity、SearchClient、KeepAliveService 等）
│  ├─ res/                         默认 Material 3 资源
│  ├─ res-miuix/                   Miuix 资源覆盖层
│  ├─ res-miuix-embed/             生成的 Miuix 资源（由 gen_miuix_embed.py 生成）
│  ├─ assets/                      字体与 ML Kit OCR 模型
│  ├─ jniLibs/                     OCR native 库
│  └─ AndroidManifest.xml
├─ libs/                           ZXing、Shizuku、ML Kit 等依赖 jar
├─ tools/                          pack_mlkit.py、zipadd.py、字体与许可
├─ build-win.ps1 / build-win.sh
├─ build.sh
├─ gen_miuix_embed.py              从 res-miuix 生成可打包的 Miuix 资源
├─ merge_res.py
├─ VERSION / CHANNEL
├─ CHANGELOG-Android.md            完整更新日志
├─ CHANGELOG.md                    更新日志索引
├─ GPL-3.0.txt
└─ THIRD-PARTY-NOTICES.txt
```

> `out/`、`*.keystore`、`.tmp*` 已在 `.gitignore` 中排除，不纳入版本管理。

## 说明

- 应用安装包发布在 [GitHub Releases](https://github.com/NekoZzz5354/MaimaiHelper-Plus/releases)；也可以按上面的步骤自行构建。
- 应用内「检查更新」只提示新版本并跳转仓库，不会自动下载安装 APK。
- 版本号以根目录 `VERSION` 文件为准；更新内容记录在 [CHANGELOG-Android.md](CHANGELOG-Android.md)。
- 原生项目：[SomeUtils/MaimaiHelper](https://github.com/SomeUtils/MaimaiHelper)。

## 许可

本程序是 MaimaiHelper 的修改版本，按 **GNU General Public License v3.0** 分发，全文见 [GPL-3.0.txt](GPL-3.0.txt)。原始版权归 MaimaiHelper 原作者所有，界面与功能修改同样以 GPL-3.0 授权。第三方组件许可见 [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt)。
