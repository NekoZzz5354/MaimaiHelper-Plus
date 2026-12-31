#!/usr/bin/env bash
# MaimaiHelper Android —— 新机器工具链一键安装脚本（Windows + Git Bash）
#
# 安装内容（纯命令行，无需 Android Studio / Gradle）：
#   1. JDK 21      Adoptium Temurin（javac --release 11 编译；java 跑 R8 / apksigner）
#   2. build-tools 34.0.0（aapt2 / d8 / zipalign / apksigner）
#   3. platform android-34-ext12 的 android.jar
#
# 用环境变量可覆盖下载源：
#   JDK_URL  默认自动从清华 TUNA 的 Adoptium 21 镜像取最新 zip，取不到再回官方 API
#   BT_URL   build-tools 34 windows 包（默认 dl.google.com）
#   PLAT_URL platform-34-ext12 包（默认 dl.google.com）
#
# 用法：
#   bash setup-env-win.sh                 # 安装到 $HOME/.maimaihelper-android
#   bash setup-env-win.sh --dest D:/env   # 指定安装目录（建议不含空格与中文）
#   bash setup-env-win.sh --force         # 已存在也重新下载
#
# 完成后生成 <dest>/env.sh，末端会打印接下来的构建命令：
#   source "<dest>/env.sh" && ./build-win.sh
set -euo pipefail

DEST="${HOME}/.maimaihelper-android"
FORCE=0
while [ $# -gt 0 ]; do
  case "$1" in
    --dest) DEST="${2:?--dest 需要目录参数}"; shift 2 ;;
    --force) FORCE=1; shift ;;
    -h|--help) sed -n '2,16p' "$0"; exit 0 ;;
    *) echo "未知参数：$1（支持 --dest DIR / --force / -h）" >&2; exit 2 ;;
  esac
done

# Windows 写法（D:\env）统一转成 /d/env
DEST=$(cygpath -u "$DEST")

for tool in curl unzip; do
  command -v "$tool" >/dev/null || { echo "缺 $tool（Git Bash 自带，请检查安装）" >&2; exit 1; }
done

JDK="$DEST/jdk21"
BT="$DEST/android/build-tools/34.0.0"
PLAT="$DEST/android/platforms/android-34-ext12"

JDK_URL="${JDK_URL:-}"
BT_URL="${BT_URL:-https://dl.google.com/android/repository/build-tools_r34-windows.zip}"
PLAT_URL="${PLAT_URL:-https://dl.google.com/android/repository/platform-34-ext12_r01.zip}"

# JDK 21 未指定 URL 时：优先清华 TUNA 的 Adoptium 镜像（国内快），取不到再回官方 API
TUNA_DIR="https://mirrors.tuna.tsinghua.edu.cn/Adoptium/21/jdk/x64/windows/"
resolve_jdk_url() {
  local name="" i=1
  while [ "$i" -le 3 ]; do
    name=$(curl -fsSL --http1.1 --connect-timeout 15 --max-time 30 "$TUNA_DIR" 2>/dev/null \
           | grep -oE 'OpenJDK21U-jdk_x64_windows_hotspot_[0-9._]+\.zip' | sort -uV | tail -1 || true)
    [ -n "$name" ] && break
    i=$((i + 1)); sleep 2
  done
  if [ -n "$name" ]; then
    printf '%s%s\n' "$TUNA_DIR" "$name"
  else
    echo "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse"
  fi
}
if [ -z "$JDK_URL" ]; then
  JDK_URL=$(resolve_jdk_url)
fi

ok_jdk()  { [ -f "$JDK/bin/java.exe" ] && [ -f "$JDK/bin/javac.exe" ]; }
ok_bt()   { [ -f "$BT/aapt2.exe" ] && [ -f "$BT/lib/d8.jar" ] && [ -f "$BT/zipalign.exe" ] && [ -f "$BT/lib/apksigner.jar" ]; }
ok_plat() { [ -f "$PLAT/android.jar" ]; }

TMP="$DEST/.tmp-dl"
mkdir -p "$DEST" "$TMP"
cleanup() { rm -rf "$TMP"; }
trap cleanup EXIT

# 下载 zip，解开顶层目录并移动到目标位置
# install_zip <名称> <URL> <目标目录> <校验函数>
install_zip() {
  local name="$1" url="$2" target="$3" check="$4"
  if "$check" && [ "$FORCE" = 0 ]; then
    echo "[跳过] $name 已就绪：$target"
    return 0
  fi
  echo "[下载] $name ..."
  echo "       $url"
  local zip="$TMP/$name.zip"
  local raw="$TMP/$name-raw"
  rm -rf "$raw"; mkdir -p "$raw"
  local try=1 ok=0
  while [ "$try" -le 3 ]; do
    if curl -fL --http1.1 --connect-timeout 30 --max-time 1800 -sS -o "$zip" "$url"; then
      ok=1
      break
    fi
    echo "       第 $try 次失败，重试 ..."
    try=$((try + 1))
    sleep 2
  done
  if [ "$ok" != 1 ]; then
    echo "[失败] $name 下载失败（检查网络或代理）；可用环境变量覆盖下载地址：$url" >&2
    exit 1
  fi
  echo "[解压] $name ($(du -h "$zip" | cut -f1))"
  unzip -q -o "$zip" -d "$raw"
  local root topcnt
  root=$(find "$raw" -mindepth 1 -maxdepth 1 -type d | head -1 || true)
  topcnt=$(find "$raw" -mindepth 1 -maxdepth 1 | wc -l)
  rm -rf "$target"
  mkdir -p "$(dirname "$target")"
  if [ -n "$root" ] && [ "$topcnt" -eq 1 ]; then
    mv "$root" "$target"
  else
    mkdir -p "$target"
    mv "$raw"/* "$target"/
  fi
  rm -f "$zip"; rm -rf "$raw"
  if ! "$check"; then
    echo "[失败] $name 解压后结构不符：$target" >&2
    exit 1
  fi
  echo "[完成] $name -> $target"
}

install_zip "jdk21"         "$JDK_URL"  "$JDK"  ok_jdk
install_zip "build-tools34" "$BT_URL"   "$BT"   ok_bt
install_zip "platform34"    "$PLAT_URL" "$PLAT" ok_plat

# unzip 不保留可执行位时兜底
chmod +x "$JDK/bin"/*.exe "$BT"/*.exe 2>/dev/null || true

# 生成环境文件，之后 source 即可
ENVFILE="$DEST/env.sh"
JDK_WIN=$(cygpath -w "$JDK")
{
  echo "# 由 setup-env-win.sh 生成于 $(date '+%Y-%m-%d %H:%M:%S')"
  echo "# 用法：source \"$ENVFILE\""
  printf "export JAVA_HOME='%s'\n" "$JDK_WIN"
  printf "export BT='%s'\n" "$BT"
  printf "export AJ='%s'\n" "$PLAT/android.jar"
} > "$ENVFILE"

echo
echo "[自检]"
"$JDK/bin/java.exe" -version 2>&1 | sed -n '1p'
"$BT/aapt2.exe" version 2>&1 | sed -n '1p'
echo "android.jar: $(stat -c%s "$PLAT/android.jar") 字节"
echo "环境文件：$ENVFILE"
if command -v python3 >/dev/null || command -v python >/dev/null; then
  echo "Python: $(command -v python3 || command -v python)"
else
  echo "[提示] 未检测到 Python 3：构建资源合并需要它，建议先装再构建"
  echo "         winget install -e --id Python.Python.3.12  （装完重开 Git Bash）"
fi
echo
echo "环境就绪。下一步："
echo "  source \"$ENVFILE\""
echo "  ./build-win.sh"
