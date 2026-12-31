# MaimaiHelper Plus 安卓版 · 迁移说明

| 项目 | 值 |
| --- | --- |
| 工程 | MaimaiHelper Plus（`vip.cdms.maimaihelper`），Material 3 + Miuix 单包 |
| 版本 | **3.0.2**（versionCode **48**） |
| 打包日期 | 2026-12-26 |
| 来源 | 原工作区 `01-workspace/maimaihelper-project/` 的完整独立快照 |
| 许可 | GPL-3.0（衍生作品，必须随包附带源码与许可声明） |

本包把安卓工程从多端工作区中完整剥离出来：解压、装好工具链即可 `./build-win.sh` 重新编译，
产出与线上同签名、可覆盖安装的 `maimaihelper-plus-3.0.2-md3.apk`。
**不包含**构建产物（`out/`）与 WebDAV 凭据（`.dav`），其余项目文件齐全。

---

## 一、包内容清单

共 **180 个文件**（含本说明与 `SHA256SUMS.txt`），解压后得到单一目录 `maimaihelper-android/`。

### 目录

| 路径 | 文件数 | 说明 |
| --- | ---: | --- |
| `app/` | 148 | 安卓资源与 Java 源码（详见下表） |
| `libs/` | 5 | 第三方库：`core-3.5.3.jar`（ZXing，离线解析二维码）、`shizuku-api.jar` / `shizuku-aidl.jar` / `shizuku-provider.jar` / `shizuku-shared.jar`（Shizuku 保活） |
| `tools/` | 4 | `zipadd.py`（追加 dex 到 APK）、`preflight.sh`（原工作区门禁转发壳）、`Poppins-ExtraBold.ttf` + `OFL-Poppins.txt`（图标字体及许可） |

`app/` 组成：

| 子目录 | 文件数 | 说明 |
| --- | ---: | --- |
| `app/src/` | 17 | Java 源码，全部位于 `vip/cdms/maimaihelper/`（`MainActivity` 等） |
| `app/res/` | 66 | MD3 基础资源：界面布局、颜色、样式、多语言、图标、小组件配置 |
| `app/res-miuix/` | 36 | Miuix 风格覆盖层（构建时由 `gen_miuix_embed.py` 加 `mx_` 前缀生成嵌入版） |
| `app/res-miuix-embed/` | 27 | 上述生成结果（构建时自动重建，改样式请改 `res-miuix/`） |
| 其他 | 2 | `AndroidManifest.xml`、`assets/fonts/consola.ttf` |

### 根目录文件

| 文件 | 用途 |
| --- | --- |
| `build-win.sh` | **Windows / Git Bash 构建入口**（推荐）：aapt2 编译链接 → javac → R8（失败回退 d8）→ zipalign → apksigner 签名验证 |
| `build.sh` | Linux / WSL 构建入口（流程与产物同名同逻辑） |
| `setup-env-win.sh` | **本次新增**：Windows 一键下载安装工具链，生成 `env.sh` |
| `toolchain.sh` | Linux 工具链下载脚本（下载到 `/opt/tools`，需可写权限） |
| `release.sh` | 一键发版（递增版本 → 构建 → 打源码包 → 上传 WebDAV → 回读校验），需要 `.dav` 与 `zip` |
| `dav.example` | WebDAV 凭据模板（复制为 `.dav` 并填写后才可发布） |
| `gen_miuix_embed.py` | `res-miuix/` → `res-miuix-embed/`（加前缀、改布局名，避免两套 UI 资源冲突） |
| `merge_res.py` | 合并基础资源与覆盖层到 `out/md3/res-merged/` |
| `gen_icon.py` | 重新生成应用图标（需 Pillow，非构建必需，改图标时才用） |
| `proguard.txt` | R8 收缩配置（只保留应用自身类，裁掉未用到的解码器） |
| `VERSION` | 版本号：`3.0.2 48`（versionName versionCode，空格分隔） |
| `CHANNEL` | 预发布后缀，当前为空（正式版）；写 `BETA1` 等则拼到版本名后 |
| `maimaihelper-ui.keystore` | **签名密钥**（md3 包使用，口令 `maimaihelper`） |
| `maimaihelper-miuix.keystore` | 旧 Miuix 独立分支密钥（2.2.2 起停用，仅历史保留） |
| `README.md` | 工程说明：逆向结论、两套界面、目录、构建与发布规则 |
| `CHANGELOG-Android.md` | 安卓完整更新日志（版本总览 + 每版改动细节） |
| `CHANGELOG.md` | 三端更新日志索引 |
| `CHANGELOG-HarmonyOS.md` / `CHANGELOG-Server.md` | 鸿蒙 / 服务端日志（`release.sh` 会一并上传，故随包） |
| `GPL-3.0.txt` | GPL-3.0 许可全文 |
| `THIRD-PARTY-NOTICES.txt` | 第三方组件声明（ZXing / Shizuku / Poppins / Consolas / isMaiDown / 原程序） |
| `MIGRATION.md` | 本迁移说明 |
| `SHA256SUMS.txt` | 包内逐文件 SHA-256 校验清单 |

### 与原工作区相比的改动与排除项

**打包时做的小改动**（原工程同步修改，均非功能变更）：

1. `README.md`：版本行 3.0.1 / 47 → 3.0.2 / 48（2 处，上次发版漏同步）。
2. `VERSION`：行尾从 CRLF 统一为 LF（原文件带 `\r`，`cut` 取出的 versionCode 实际是 `48\r`，靠 aapt2 容错才编过）。
3. `build-win.sh` / `build.sh`：新增 `PY` 自动探测，`python3` 不存在时回退 `python`（Windows 官方 Python 通常只装 `python.exe`）。

**未打包的内容**：

| 排除项 | 原因 |
| --- | --- |
| `out/`（约 58 MB） | 历次构建的中间产物与 APK，可重新编译得到 |
| `.dav` | WebDAV 真实凭据，**故意不随包**，只提供 `dav.example` 模板 |
| `.preview/`、`preview*.html`、`preview*.png`、`preview.png` | 界面迭代预览草稿与截图，非工程文件 |
| `repo/` | WebDAV 发布索引 `versions.json` 的本地镜像，属于线上状态而非源码 |
| 工作区根目录的 `maimaihelper-plus-3.0.2-md3.apk`、`source-maimaihelper-plus-3.0.2.zip` | 构建产物与已发布归档，仍保存在原工作区根目录 |
| `maimaihelper-harmony/`、`MaimaiHelperServer.exe`、`runtime` 等 | 鸿蒙 / 服务端 / 工作区公共件，不属安卓工程 |
| 工作区根 `tools/preflight.sh`（发版门禁实现） | 多端共用的校验脚本；包内 `tools/preflight.sh` 只是转发壳，单独跑会提示「请在完整工作区运行」，属正常现象 |

---

## 二、⚠️ 敏感文件提醒

- **本包内含签名密钥** `maimaihelper-ui.keystore`（口令 `maimaihelper`，脚本里也明文写着）。
  README 的约定是「密钥不进公开源码包」——对外分发请用原工作区 `release.sh` 产出的
  `source-maimaihelper-plus-3.0.2.zip`（不含密钥）；**本迁移包不要上传公开仓库或发给他人**。
- 为什么要带密钥：Android 覆盖安装要求「同包名 + 同签名 + versionCode 递增」。不带密钥重建，
  新包与手机上已装版本签名不一致，只能卸载重装，会把已保存的 `url` / `token` 清掉。
- 密钥一旦丢失无法恢复；备份请与包分开存放。

---

## 三、环境要求

### 需要的组件

| 组件 | 要求 | 用途 |
| --- | --- | --- |
| 操作系统 | Windows 10/11 + **Git Bash**（已在本机验证）；或 Linux / WSL 用 `build.sh` | 构建脚本运行环境 |
| JDK | **21**（Adoptium Temurin 即可；≥11 能满足 `--release 11`） | `javac` 编译、`java` 跑 R8 / apksigner |
| Android build-tools | **34.0.0**（需含 `aapt2(.exe)`、`lib/d8.jar`、`zipalign(.exe)`、`lib/apksigner.jar`） | 资源编译链接、dex、对齐、签名 |
| Android platform | **android-34-ext12** 的 `android.jar` | 编译 classpath 与 aapt2 `-I` |
| Python | **3.x**（只用标准库；`python3` 或 `python` 均可，脚本自动探测） | 资源生成 / 合并、dex 追加 |
| `curl` + `unzip` | Git Bash 自带 | 仅 `setup-env-win.sh` 用 |
| `zip` | 仅 `release.sh` 需要（`build-win.sh` 不需要，dex 用内置 `tools/zipadd.py` 追加） | 打源码包 |
| Pillow | 仅 `gen_icon.py` 需要（可选） | 重画应用图标 |

### 环境变量（脚本默认值可被覆盖）

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `JAVA_HOME` | `C:\MH\env\jdk21` | JDK 根目录，**Windows 形式路径** |
| `BT` | `/c/MH/env/android/build-tools/34.0.0` | build-tools 目录，Git Bash 形式 |
| `AJ` | `/c/MH/env/android/platforms/android-34-ext12/android.jar` | platform 的 android.jar |
| `ZX` | `$PROJ/libs/core-3.5.3.jar` | ZXing 核心库 |
| `FLAVOR` | `md3` | 唯一有效值（2.2.2 起单包内置两套界面） |
| `KS` | `$PROJ/maimaihelper-ui.keystore` | 签名密钥库 |
| `KSPASS` | `maimaihelper` | 密钥库口令（key 口令相同） |

> 默认路径是本机原工作区的位置，**换机器时无需改脚本**，用环境变量指向新的工具链目录即可；
> `setup-env-win.sh` 生成的 `env.sh` 就是替你做这件事的。

---

## 四、在 Windows 新机器上还原（推荐流程）

### 1. 解压

把 zip 解压到**英文、无空格、非 OneDrive 同步**的路径，例如 `D:\work\maimaihelper-android`。

### 2. 一键装工具链（二选一）

**A. 自动下载**（约 320 MB 下载，需要网络；已实测脚本可用）：

```bash
cd /d/work/maimaihelper-android
bash setup-env-win.sh                                  # 默认装到 ~/.maimaihelper-android
# 或指定目录（建议英文无空格）：
bash setup-env-win.sh --dest /d/android-env
```

脚本会依次下载并校验 JDK 21（Adoptium Temurin）、build-tools 34.0.0、platform android-34-ext12，
最后生成 `<安装目录>/env.sh` 并打印自检结果。已存在且完整的组件自动跳过，`--force` 可强制重下。

> 下载源：JDK 默认自动从**清华 TUNA 的 Adoptium 21 镜像**取最新 zip（国内快，取不到自动回官方 API）；
> build-tools 与 platform 来自 `dl.google.com`。可用环境变量覆盖任意地址：`JDK_URL` / `BT_URL` / `PLAT_URL`。
> 若自动下载不通，也可手动下载后解压到三个目标目录（`jdk21/`、`android/build-tools/34.0.0/`、
> `android/platforms/android-34-ext12/`），再重跑脚本，它会识别并跳过已就绪的组件。

**B. 复用旧机器上的工具链**：把原 `C:\MH\env\android` 和 `C:\MH\env\jdk21` 两个目录拷到新机器任意位置，
手动 `export` 下面三个变量（`env.sh` 内容照抄改路径即可）：

```bash
export JAVA_HOME='D:\env\jdk21'
export BT='/d/env/android/build-tools/34.0.0'
export AJ='/d/env/android/platforms/android-34-ext12/android.jar'
```

> 注意两种路径写法：`JAVA_HOME` 用 Windows 形式（`D:\...`），`BT` / `AJ` 用 Git Bash 形式（`/d/...`）。
> 脚本内部用 `cygpath` 互转，写错形式是构建报错的常见原因。

### 3. 加载环境并构建

```bash
source ~/.maimaihelper-android/env.sh    # 路径以脚本末尾打印的「环境文件」为准
./build-win.sh
```

成功时最后一行打印 `out/maimaihelper-plus-3.0.2-md3.apk`，且 `apksigner verify` 通过。
产物位于 `out/maimaihelper-plus-3.0.2-md3.apk`。

### 4. 验收

```bash
"$BT/aapt2.exe" dump badging out/maimaihelper-plus-3.0.2-md3.apk | head -1
# 期望：package: name='vip.cdms.maimaihelper' versionCode='48' versionName='3.0.2' ...

"$JAVA_HOME/bin/java.exe" -jar "$(cygpath -m "$BT/lib/apksigner.jar")" verify out/maimaihelper-plus-3.0.2-md3.apk
adb install -r out/maimaihelper-plus-3.0.2-md3.apk        # 手机上已有同密钥旧版时应显示「更新」
```

### Linux / WSL 简述

```bash
./toolchain.sh     # 下载 build-tools 34 + platform 34 到 /opt/tools（目录写死在脚本里，按需改 DEST）
BT=/opt/tools/bt/android-14 AJ=/opt/tools/plat/android-34-ext12/android.jar ./build.sh
```

需要 `JDK≥11`、`python3`、`zip` 在 PATH 中；`build.sh` 与 `build-win.sh` 产物同名同流程。

---

## 五、构建流程（对照源码时用）

`build-win.sh` 固定 6 步，不用 Gradle：

| 步骤 | 做了什么 |
| --- | --- |
| 0. 准备 | 校验工具链；按 `VERSION` / `CHANNEL` 算出 `VERFULL`；重写 `app/src/.../BuildInfo.java`；替换 `AndroidManifest.xml` 的 `__SHIZUKU_AUTHORITY__` 占位符到 `out/md3/` |
| 1. 资源准备 | `gen_miuix_embed.py` 重生成 `app/res-miuix-embed/` → `merge_res.py` 合并 `app/res` 与该覆盖层到 `out/md3/res-merged/` |
| 2. 编译资源 | `aapt2 compile --dir ... -o out/md3/res.zip` |
| 3. 链接 | `aapt2 link` 生成 `out/md3/base.apk` 与 `out/md3/gen/`（R.java）；`--auto-add-overlay`、`-A app/assets` |
| 4. 编译 Java | `javac --release 11` 编译 `app/src` + `out/md3/gen`（classpath：android.jar、ZXing、libs/*） |
| 5. dex | R8 收缩（`proguard.txt`），失败自动回退 d8（日志 `out/md3/r8.log`） |
| 6. 打包签名 | `tools/zipadd.py` 把 `classes.dex` 追加进 base.apk → `zipalign -p 4` → `apksigner`（v1+v2+v3）→ `verify` |

构建会自动改写两处文件，**不要手改**：`app/src/vip/cdms/maimaihelper/BuildInfo.java`（写入版本名）、
`app/res-miuix-embed/`（由脚本生成）。改界面样式请改 `app/res/`（MD3）或 `app/res-miuix/`（Miuix）。

---

## 六、版本号与发版

- `VERSION` 格式 `<versionName> <versionCode>`，当前 `3.0.2 48`。手动升版：改 versionName 同时 **versionCode 必须 +1**。
- `CHANNEL` 当前是空行（正式版）。写 `BETA1` 之类会得到 `3.0.3-BETA1` 后缀的产物。
- 发版脚本（需要凭据，迁移机可选）：

```bash
cp dav.example .dav && chmod 600 .dav    # 填入真实 WebDAV 地址/账号/应用密码（坚果云）
PLATFORM=android ./release.sh patch "本次改动说明"
```

  `release.sh` 会：递增 `VERSION` → 调用 `build-win.sh` → 打包 `source-maimaihelper-plus-<版本>.zip`
  → 上传 `android/archive/<版本>/` 并刷新 `android/latest/` 与 `versions.json` → 回读比对 SHA-256。
  依赖：`PLATFORM=android` 只发安卓；`zip` 命令（Git Bash 一般不自带，可从原机器 `/c/MH/env/bin` 拷贝兼容层或装 MSYS2 zip）；
  以及 `python3` 命令名（若本机只有 `python`，先 `alias python3=python` 再跑）。
- 门禁脚本：原工作区的 `tools/preflight.sh --platform android --phase build` 未随包；本包内 `tools/preflight.sh` 是壳，单独执行会提示离开工作区无法运行，不影响构建。

### 覆盖安装规则（务必记住）

Android 允许覆盖安装必须同时满足：**同包名**（`vip.cdms.maimaihelper`）、**同签名证书**（`maimaihelper-ui.keystore`）、
**versionCode 更大**。三者成立才会弹「更新」；否则只能卸载重装（清空已保存的 url / token）。
换签名 = 放弃老用户的平滑升级；改密钥务必同步改 `build-win.sh` 的 `KS` / `KSPASS`。

---

## 七、已知注意事项（踩过的坑）

1. **行尾 LF**：`.sh` 必须是 LF；Windows 编辑器另存成 CRLF 会报 `$'\r': command not found`。
   `gen_miuix_embed.py` / `merge_res.py` 已用 `newline=""` 写出，避免资源文件漂移成 CRLF。
2. **路径形式**：`BT` / `AJ` 用 `/d/...`，`JAVA_HOME` 用 `D:\...`；脚本内用 `cygpath` 转换。
3. **别改生成物**：`app/res-miuix-embed/`、`BuildInfo.java`、`out/` 都是构建期生成的。
4. **R8 日志**：若提示回退 d8，看 `out/md3/r8.log`，一般只是缺少可收缩类，回退产物同样可用。
5. **Pillow**：只有 `gen_icon.py` 需要；普通构建不要装。
6. **zip 兼容层**：原机 `/c/MH/env/bin/zip` 是 `zip_impl.py` 包装；新机没有 `zip` 不影响 `build-win.sh`，只影响 `release.sh` 打源码包。
7. **路径含空格/中文**：aapt2 / javac / R8 在含空格或非 ASCII 路径下易出问题，解压位置选纯英文短路径。
8. **`CHANNEL` 文件**：不是删除而是留一个空行；脚本无该文件时也按正式版处理。

---

## 八、完整性校验

在解压后的 `maimaihelper-android/` 根目录执行（Git Bash）：

```bash
sha256sum -c SHA256SUMS.txt | tail -3     # 应全部冒号后 OK
```

`SHA256SUMS.txt` 覆盖除自身外全部 179 个文件；压缩包本身的 SHA-256 见交付消息。

---

## 九、许可

本程序是 MaimaiHelper 的修改版本，按 **GNU General Public License v3.0** 分发，
全文见 `GPL-3.0.txt`，第三方组件声明见 `THIRD-PARTY-NOTICES.txt`。
分发二进制（APK）时须同时提供对应源码；原始程序版权归 MaimaiHelper 原作者所有。
