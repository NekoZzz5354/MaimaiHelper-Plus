#!/usr/bin/env bash
# 编译 + 签名，版本号取自 VERSION 文件（格式：<versionName> <versionCode>）
# 2.2.2 起只有一个安装包：Material 3 与 Miuix / HyperOS 两套界面在应用内切换。
# 独立的 Miuix 安装包（vip.cdms.maimaihelper.miuix）停止更新。
set -euo pipefail

PROJ=$(cd "$(dirname "$0")" && pwd)
APP=$PROJ/app
BT=${BT:-/opt/tools/bt/android-14}
AJ=${AJ:-/opt/tools/plat/android-34-ext12/android.jar}
ZX=${ZX:-$PROJ/libs/core-3.5.3.jar}
FLAVOR=${FLAVOR:-md3}

# Python 3：优先 python3，没有则退回 python（Windows 官方安装包通常只提供 python.exe）
PY=$(command -v python3 || command -v python || true)
[ -n "$PY" ] || { echo "缺 Python 3（PATH 中需有 python3 或 python）" >&2; exit 1; }

VER=$(head -n 1 "$PROJ/VERSION" | cut -d' ' -f1)
CODE=$(head -n 1 "$PROJ/VERSION" | cut -d' ' -f2)
# 预发布通道后缀（例如 BETA1）：写在 CHANNEL 文件里，留空即正式版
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
APK="$PROJ/out/$APKNAME"

if [ ! -x "$BT/aapt2" ] || [ ! -f "$AJ" ]; then
  "$PROJ/toolchain.sh"
fi

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# Shizuku 的 ContentProvider authority 必须全局唯一：按分支包名生成
PKG=vip.cdms.maimaihelper
[ "$FLAVOR" = "miuix" ] && PKG=vip.cdms.maimaihelper.miuix
sed "s/__SHIZUKU_AUTHORITY__/${PKG}.shizuku/g" "$APP/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"

# 版本号写进 BuildInfo，避免和 VERSION/CHANNEL 漂移（小组件在无 Activity 时用它）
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
# aapt2 link 不支持后置覆盖：先把「嵌入版 Miuix」资源合进基础资源再编译
# 嵌入版由 res-miuix 自动生成（mx_ 前缀），避免手工同步漂移
"$PY" "$PROJ/gen_miuix_embed.py" > /dev/null
RES_DIR="$OUT/res-merged"
"$PY" "$PROJ/merge_res.py" "$APP/res" "$RES_DIR" "$APP/res-miuix-embed" > /dev/null
"$BT/aapt2" compile --dir "$RES_DIR" -o "$OUT/res.zip"
LINK_INPUTS=("$OUT/res.zip")

echo "[2/6] aapt2 link"
"$BT/aapt2" link \
  -o "$OUT/base.apk" \
  -I "$AJ" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 21 \
  --target-sdk-version 33 \
  --version-code "$CODE" \
  --version-name "$VERFULL" \
  --java "$OUT/gen" \
  --no-version-vectors \
  --auto-add-overlay \
  -A "$APP/assets" \
  "${LINK_INPUTS[@]}"

echo "[3/6] javac"
find "$APP/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac --release 11 -encoding UTF-8 -nowarn -cp "$AJ:$ZX:$PROJ/libs/*" -d "$OUT/classes" @"$OUT/sources.txt"

echo "[4/6] dex (R8 收缩，失败回退 d8)"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
if ! java -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 \
      --release --min-api 21 --lib "$AJ" --output "$OUT/dex" \
      --pg-conf "$PROJ/proguard.txt" "@$OUT/classes.txt" "$PROJ"/libs/*.jar > "$OUT/r8.log" 2>&1; then
  echo "    R8 失败，改用 d8"
  "$BT/d8" --min-api 21 --lib "$AJ" --release --output "$OUT/dex" @"$OUT/classes.txt" "$PROJ"/libs/*.jar 
fi

echo "[5/6] package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[6/6] sign"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$APK" "$OUT/aligned.apk"
"$BT/apksigner" verify "$APK"

echo "$APK"
