#!/usr/bin/env bash
# Windows / Git Bash 版构建入口 —— build.sh 的跨平台移植，步骤、产物、版本号逻辑完全一致。
#
# 与 build.sh 的差异只有平台相关项：
#   1) 工具带 .exe 后缀；存在性判断用 -f（Windows 无 POSIX 可执行位）
#   2) javac / R8 的 classpath 用 Windows 分号分隔（cygpath -m 转成 C:/... 形式）
#   3) 传给 JVM 的源文件 / class 列表先转成 Windows 路径（@argfile）
#   4) 签名直接调 lib/apksigner.jar，绕过 apksigner.bat 包装
#   5) 追加 classes.dex 用 tools/zipadd.py（Git Bash 无 zip 命令）
#   6) dex 回退用 java -cp d8.jar D8 而不是 d8.bat
#
# 用法（Git Bash）：
#   ./build-win.sh
# 可用环境变量覆盖：BT AJ ZX KS KSPASS FLAVOR JAVA_HOME
set -euo pipefail

PROJ=$(cd "$(dirname "$0")" && pwd)
APP=$PROJ/app

# ---------------- 工具链 ----------------
BT=${BT:-/c/MH/env/android/build-tools/34.0.0}
AJ=${AJ:-/c/MH/env/android/platforms/android-34-ext12/android.jar}
ZX=${ZX:-$PROJ/libs/core-3.5.3.jar}
FLAVOR=${FLAVOR:-md3}

# Python 3：优先 python3，没有则退回 python（Windows 官方安装包通常只提供 python.exe）
PY=$(command -v python3 || command -v python || true)
[ -n "$PY" ] || { echo "缺 Python 3（PATH 中需有 python3 或 python）" >&2; exit 1; }

# JAVA_HOME 用 Windows 形式（给 .bat/JVM 看），bash 侧再转回 POSIX
export JAVA_HOME=${JAVA_HOME:-'C:\MH\env\jdk21'}
JAVA_HOME_U=$(cygpath -u "$JAVA_HOME")
JAVA=$JAVA_HOME_U/bin/java.exe
JAVAC=$JAVA_HOME_U/bin/javac.exe

# ---------------- 版本号 ----------------
VER=$(head -n 1 "$PROJ/VERSION" | cut -d' ' -f1)
CODE=$(head -n 1 "$PROJ/VERSION" | cut -d' ' -f2)
CHANNEL=""
if [ -f "$PROJ/CHANNEL" ]; then
  CHANNEL=$(tr -d '[:space:]' < "$PROJ/CHANNEL")
fi
VERFULL=$VER
[ -n "$CHANNEL" ] && VERFULL="$VER-$CHANNEL"

case "$FLAVOR" in
  md3)
    APKNAME="maimaihelper-plus-$VERFULL-md3.apk"
    KS=${KS:-$PROJ/maimaihelper-ui.keystore}
    KSPASS=${KSPASS:-maimaihelper}
    ;;
  *)
    echo "未知分支：$FLAVOR。2.2.2 起只构建 md3（Miuix 已并入主应用）"; exit 2 ;;
esac

OUT=$PROJ/out/$FLAVOR
APK=$PROJ/out/$APKNAME

# ---------------- 工具链自检 ----------------
missing=0
[ -f "$BT/aapt2.exe" ]      || { echo "缺 aapt2.exe：$BT"; missing=1; }
[ -f "$BT/lib/d8.jar" ]     || { echo "缺 d8.jar：$BT/lib"; missing=1; }
[ -f "$BT/zipalign.exe" ]   || { echo "缺 zipalign.exe：$BT"; missing=1; }
[ -f "$BT/lib/apksigner.jar" ] || { echo "缺 apksigner.jar：$BT/lib"; missing=1; }
[ -f "$AJ" ]                || { echo "缺 android.jar：$AJ"; missing=1; }
[ -x "$JAVA" ]              || { echo "缺 java.exe：$JAVA（检查 JAVA_HOME）"; missing=1; }
[ -f "$KS" ]                || { echo "缺 keystore：$KS"; missing=1; }
if [ "$missing" = 1 ]; then
  echo
  echo "工具链未就位。默认路径："
  echo "  BT=/c/MH/env/android/build-tools/34.0.0"
  echo "  AJ=/c/MH/env/android/platforms/android-34-ext12/android.jar"
  echo "  JAVA_HOME=C:\\MH\\env\\jdk21"
  echo "用环境变量覆盖，或先跑 /c/MH/env/env.sh 里的配置。"
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

PKG=vip.cdms.maimaihelper
[ "$FLAVOR" = "miuix" ] && PKG=vip.cdms.maimaihelper.miuix
sed "s/__SHIZUKU_AUTHORITY__/${PKG}.shizuku/g" "$APP/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"

# 版本号写进 BuildInfo
cat > "$APP/src/vip/cdms/maimaihelper/BuildInfo.java" <<EOF
package vip.cdms.maimaihelper;

/** 构建期写入的版本信息（供小组件在无 Activity 时读取）。 */
final class BuildInfo {
    static final String VERSION_NAME = "$VERFULL";

    private BuildInfo() {
    }
}
EOF

echo "[1/6] aapt2 compile ($FLAVOR, v$VERFULL / $CODE)"
"$PY" "$PROJ/gen_miuix_embed.py" > /dev/null
RES_DIR="$OUT/res-merged"
"$PY" "$PROJ/merge_res.py" "$APP/res" "$RES_DIR" "$APP/res-miuix-embed" > /dev/null
"$BT/aapt2.exe" compile --dir "$(cygpath -m "$RES_DIR")" -o "$(cygpath -m "$OUT/res.zip")"
LINK_INPUTS=("$OUT/res.zip")

echo "[2/6] aapt2 link"
"$BT/aapt2.exe" link \
  -o "$(cygpath -m "$OUT/base.apk")" \
  -I "$(cygpath -m "$AJ")" \
  --manifest "$(cygpath -m "$OUT/AndroidManifest.xml")" \
  --min-sdk-version 21 \
  --target-sdk-version 33 \
  --version-code "$CODE" \
  --version-name "$VERFULL" \
  --java "$(cygpath -m "$OUT/gen")" \
  --no-version-vectors \
  --auto-add-overlay \
  -A "$(cygpath -m "$APP/assets")" \
  "$(cygpath -m "${LINK_INPUTS[0]}")"

echo "[3/6] javac"
find "$APP/src" "$OUT/gen" -name '*.java' | cygpath -m -f - > "$OUT/sources.txt"
CP="$(cygpath -m "$AJ");$(cygpath -m "$ZX");$(cygpath -m "$PROJ/libs")/*"
"$JAVAC" --release 11 -encoding UTF-8 -nowarn -cp "$CP" \
  -d "$(cygpath -m "$OUT/classes")" "@$(cygpath -m "$OUT/sources.txt")"

echo "[4/6] dex (R8 收缩，失败回退 d8)"
find "$OUT/classes" -name '*.class' | cygpath -m -f - > "$OUT/classes.txt"
LIBJARS=()
for j in "$PROJ"/libs/*.jar; do LIBJARS+=("$(cygpath -m "$j")"); done
if ! "$JAVA" -cp "$(cygpath -m "$BT/lib/d8.jar")" com.android.tools.r8.R8 \
      --release --min-api 21 --lib "$(cygpath -m "$AJ")" --output "$(cygpath -m "$OUT/dex")" \
      --pg-conf "$(cygpath -m "$PROJ/proguard.txt")" \
      "@$(cygpath -m "$OUT/classes.txt")" "${LIBJARS[@]}" > "$OUT/r8.log" 2>&1; then
  echo "    R8 失败，改用 d8（详见 out/$FLAVOR/r8.log）"
  "$JAVA" -cp "$(cygpath -m "$BT/lib/d8.jar")" com.android.tools.r8.D8 \
    --min-api 21 --lib "$(cygpath -m "$AJ")" --release \
    --output "$(cygpath -m "$OUT/dex")" \
    "@$(cygpath -m "$OUT/classes.txt")" "${LIBJARS[@]}"
fi

echo "[5/6] package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
"$PY" "$PROJ/tools/zipadd.py" "$OUT/unsigned.apk" "$OUT/dex/classes.dex" classes.dex
"$BT/zipalign.exe" -f -p 4 "$(cygpath -m "$OUT/unsigned.apk")" "$(cygpath -m "$OUT/aligned.apk")"

echo "[6/6] sign"
"$JAVA" -jar "$(cygpath -m "$BT/lib/apksigner.jar")" sign \
  --ks "$(cygpath -m "$KS")" --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$(cygpath -m "$APK")" "$(cygpath -m "$OUT/aligned.apk")"
"$JAVA" -jar "$(cygpath -m "$BT/lib/apksigner.jar")" verify "$(cygpath -m "$APK")"

echo "$APK"
