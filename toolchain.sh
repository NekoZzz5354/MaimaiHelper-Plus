#!/usr/bin/env bash
# 下载 Android build-tools 34 与 platform 34 到 /opt/tools（仅在缺失时执行）
set -euo pipefail
DEST=/opt/tools
mkdir -p "$DEST"

if [ ! -x "$DEST/bt/android-14/aapt2" ]; then
  echo "[toolchain] 下载 build-tools 34 ..."
  curl -sL -o "$DEST/build-tools.zip" https://dl.google.com/android/repository/build-tools_r34-linux.zip
  unzip -q -o "$DEST/build-tools.zip" -d "$DEST/bt"
  chmod +x "$DEST/bt/android-14/"* 2>/dev/null || true
fi

if [ ! -f "$DEST/plat/android-34-ext12/android.jar" ]; then
  echo "[toolchain] 下载 platform 34 ..."
  curl -sL -o "$DEST/platform34.zip" https://dl.google.com/android/repository/platform-34-ext12_r01.zip
  unzip -q -o "$DEST/platform34.zip" -d "$DEST/plat"
fi

echo "[toolchain] ok: $DEST/bt/android-14 , $DEST/plat/android-34-ext12/android.jar"
