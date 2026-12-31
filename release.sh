#!/usr/bin/env bash
# 一键发布：递增 versionCode → 同一密钥签名 → 打包源码 → 归档到 WebDAV → 更新三份索引
#
# 远端布局（自 2026-11-22 仓库重整后）：
#   android/archive/<版本>/   该版本完整快照，永不删除
#   android/latest/           当前版本，发版时整目录刷新
#   harmony/archive/<版本>/   鸿蒙 HAP + 源码（版本号独立，形如 1.1.0H）
#   harmony/latest/
#   server/…                  服务端另行发布，不归本脚本管
#   versions.json             总索引（channels 指向三个平台）
#
#   ./release.sh patch "本次改动说明"
#   ./release.sh minor "本次改动说明"
#   ./release.sh none  "仅重新打包"
#
# 平台过滤（默认 all）：三端版本号独立，常常只想发其中一端。
#   PLATFORM=harmony ./release.sh none "只发鸿蒙"    只上传鸿蒙，不重编、不覆盖 Android 归档
#   PLATFORM=android ./release.sh patch "只发安卓"
# 只发鸿蒙时会自动忽略 BUMP（安卓的 VERSION 文件不该被鸿蒙发版带动）。
set -euo pipefail

PROJ=$(cd "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
set -a; . "$PROJ/.dav"; set +a
DAV_URL=${DAV_URL%/}

# 三份日志在工作区根目录有一份主副本，工程内还有一份（随源码包分发）。
# 上传读的是工程内那份，两者容易漂移，发版前先同步，免得把旧日志传上去。
for doc in CHANGELOG-Android.md CHANGELOG-HarmonyOS.md CHANGELOG-Server.md CHANGELOG.md; do
  if [ -f "$PROJ/../$doc" ] && ! cmp -s "$PROJ/../$doc" "$PROJ/$doc"; then
    # 以「较新的那份」为准：只往一个方向覆盖，容易把刚写的内容冲掉
    # （2.4.0 就发生过：改了工程内那份，发版时被根目录的旧副本覆盖）
    if [ "$PROJ/$doc" -nt "$PROJ/../$doc" ]; then
      cp "$PROJ/$doc" "$PROJ/../$doc"
      echo "==> 同步日志副本：$doc（工程内较新，回写根目录）"
    else
      cp "$PROJ/../$doc" "$PROJ/$doc"
      echo "==> 同步日志副本：$doc（根目录较新，写入工程内）"
    fi
  fi
done

BUMP=${1:-patch}
NOTE=${2:-""}
PLATFORM=${PLATFORM:-all}
case "$PLATFORM" in
  all|android|harmony) ;;
  *) echo "PLATFORM 只能是 all | android | harmony（当前：$PLATFORM）"; exit 2 ;;
esac
if [ "$PLATFORM" = "harmony" ] && [ "$BUMP" != "none" ]; then
  echo "==> 只发鸿蒙：忽略版本递增（$BUMP → none），安卓的 VERSION 不动"
  BUMP=none
fi

# ---------- 1. 版本号 ----------
if [ "$PLATFORM" != "harmony" ]; then
python3 - "$PROJ/VERSION" "$BUMP" <<'PY'
import sys
path, kind = sys.argv[1], sys.argv[2]
ver, code = open(path).read().split()
code = int(code)
if kind == "none":
    # 支持 2.1.7-1 这类带后缀的版本名：不递增时原样保留
    open(path, "w").write("%s %d\n" % (ver, code))
else:
    parts = [int(x) for x in ver.split(".")]
    if kind == "patch":
        parts[2] += 1
    elif kind == "minor":
        parts[1] += 1
        parts[2] = 0
    elif kind == "major":
        parts[0] += 1
        parts[1] = 0
        parts[2] = 0
    else:
        raise SystemExit("bump 只能是 patch | minor | major | none")
    code += 1
    open(path, "w").write("%d.%d.%d %d\n" % (parts[0], parts[1], parts[2], code))
PY
fi
read -r VER CODE < "$PROJ/VERSION"
CHANNEL=""
if [ -f "$PROJ/CHANNEL" ]; then
  CHANNEL=$(tr -d '[:space:]' < "$PROJ/CHANNEL")
fi
VERFULL=$VER
[ -n "$CHANNEL" ] && VERFULL="$VER-$CHANNEL"
APKNAME="maimaihelper-plus-$VERFULL-md3.apk"
MIUIXNAME="maimaihelper-plus-$VERFULL-miuix.apk"
SRCNAME="source-maimaihelper-plus-$VERFULL.zip"

HARMONY_DIR="$PROJ/../maimaihelper-harmony"
# 鸿蒙自 1.1.0H 起单独排版本号，源码包与 HAP 都按它命名，不再跟着 Android 的号走
HARMONY_VER=""
HARMONY_CODE=""
if [ -d "$HARMONY_DIR" ]; then
  eval "$(python3 - "$HARMONY_DIR/AppScope/app.json5" <<'PY'
import json, sys
a = json.load(open(sys.argv[1], encoding='utf-8'))['app']
print("HARMONY_VER=%s" % a.get('versionName', ''))
print("HARMONY_CODE=%s" % a.get('versionCode', ''))
PY
)"
fi
[ -n "$HARMONY_VER" ] || HARMONY_VER="$VERFULL"
HAPNAME="source-maimaihelper-harmony-${HARMONY_VER}.zip"
HAPBIN="$PROJ/../maimaihelper-harmony-${HARMONY_VER}.hap"
[ -f "$HAPBIN" ] || HAPBIN=""
HAPBINNAME="maimaihelper-harmony-${HARMONY_VER}.hap"
HAR_PREVIEW="$HARMONY_DIR/preview-hap-${HARMONY_VER}.png"
[ -f "$HAR_PREVIEW" ] || HAR_PREVIEW=""

REL_AND="android/archive/$VERFULL"
REL_HAR="harmony/archive/$HARMONY_VER"
echo "==> Android $VERFULL (versionCode $CODE)  → $REL_AND/"
echo "==> Harmony $HARMONY_VER (versionCode ${HARMONY_CODE:-?})  → $REL_HAR/"

# ---------- 2. 编译签名 ----------
APK=""
SRC=""
if [ "$PLATFORM" != "harmony" ]; then
  # Windows（Git Bash）上 build.sh 跑不通：POSIX 路径与 classpath 分隔符都不兼容，
  # 有 build-win.sh 时优先用它，两者产物位置一致。
  BUILD_SH="$PROJ/build.sh"
  case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) [ -f "$PROJ/build-win.sh" ] && BUILD_SH="$PROJ/build-win.sh" ;;
  esac
  echo "==> 编译（$(basename "$BUILD_SH")）"
  APK=$(FLAVOR=md3 "$BUILD_SH" | tail -1)
  [ -f "$APK" ] || { echo "构建失败（md3）"; exit 1; }

  # ---------- 3. 源码包（不含签名密钥） ----------
  cd "$PROJ"
  rm -f "$PROJ/out/$SRCNAME"
  zip -qr "$PROJ/out/$SRCNAME" app libs tools build.sh build-win.sh toolchain.sh release.sh merge_res.py gen_miuix_embed.py gen_icon.py proguard.txt README.md CHANGELOG.md CHANGELOG-Android.md CHANGELOG-HarmonyOS.md CHANGELOG-Server.md GPL-3.0.txt THIRD-PARTY-NOTICES.txt VERSION
  SRC="$PROJ/out/$SRCNAME"
else
  echo "==> 只发鸿蒙：跳过安卓编译与源码打包"
fi
# 2.2.2 起 Miuix 已并入主应用，不再单独出包
APK_MIUIX=""

# 3b. HarmonyOS NEXT 工程源码
HAP=""
if [ -d "$HARMONY_DIR" ]; then
  rm -f "$PROJ/out/$HAPNAME"
  ( cd "$(dirname "$HARMONY_DIR")" && zip -qr "$PROJ/out/$HAPNAME" "$(basename "$HARMONY_DIR")" \
      -x '*/build/*' '*/.hvigor/*' '*/oh_modules/*' '*/.idea/*' '*.hap' )
  HAP="$PROJ/out/$HAPNAME"
  if [ -n "$HAPBIN" ]; then
    echo "    HAP：$(basename "$HAPBIN")（已编译，随包归档）"
  else
    echo "    提示：未找到已编译的 HAP，本次只归档鸿蒙源码"
  fi
fi

# PLATFORM=android 时不要把鸿蒙产物带上去
if [ "$PLATFORM" = "android" ]; then
  HAP=""
  HAPBIN=""
fi

# ---------- 4. 上传 ----------
mkcol() {
  local acc="" seg code
  local IFS='/'
  for seg in $1; do
    [ -z "$seg" ] && continue
    acc=${acc:+$acc/}$seg
    code=$(curl -s -o /dev/null -w "%{http_code}" -u "$DAV_USER:$DAV_PASS" -X MKCOL "$DAV_URL/$acc")
    case "$code" in 201|405) ;; *) echo "创建目录失败：$acc -> $code"; exit 1;; esac
  done
}
put() {
  local f=$1 dest=$2 code
  code=$(curl -s -o /dev/null -w "%{http_code}" -u "$DAV_USER:$DAV_PASS" -T "$f" "$DAV_URL/$dest")
  printf "    PUT %-56s %s\n" "$dest" "$code"
  case "$code" in 200|201|204) ;; *) echo "上传失败：$dest -> $code"; exit 1;; esac
}
# 列出目录下的文件名（不含目录本身），用于刷新 latest
dav_ls() {
  python3 - "$DAV_URL" "$DAV_USER" "$DAV_PASS" "$1" <<'PY'
import sys, requests, xml.etree.ElementTree as ET
from urllib.parse import quote, unquote
url, user, pwd, path = sys.argv[1:5]
full = url + "/" + quote(path.strip("/"))
r = requests.request("PROPFIND", full, auth=(user, pwd), headers={"Depth": "1"}, timeout=60)
if r.status_code >= 400:
    sys.exit(0)
# href 形如 https://host/dav/<根目录>/<path>，要拿 <根目录>/<path> 整体做比较，
# 只取末段会把「目录自己」也当成子项列出来（会被误当成文件名去 DELETE）
base = url.split('/dav/', 1)[-1].strip('/')
self_path = (base + '/' + path.strip('/')).rstrip('/')
for e in ET.fromstring(r.content).iter('{DAV:}response'):
    href = unquote(e.find('{DAV:}href').text)
    p = href.split('/dav/', 1)[-1].rstrip('/')
    if p != self_path:
        print(p.split('/')[-1])
PY
}
refresh_latest() {
  local dir=$1
  # tr -d '\r'：Windows 上 python 输出 CRLF，文件名尾部带 \r 会拼出非法 URL（curl 报 3）
  for f in $(dav_ls "$dir" | tr -d '\r'); do
    curl -s -o /dev/null -u "$DAV_USER:$DAV_PASS" -X DELETE "$DAV_URL/$dir/$f"
  done
}

base_code=$(curl -s -o /dev/null -w "%{http_code}" -u "$DAV_USER:$DAV_PASS" -X MKCOL "$DAV_URL")
case "$base_code" in 201|405) ;; *) echo "归档根目录不可用：$DAV_URL -> $base_code"; exit 1;; esac

if [ -n "$APK" ]; then
  echo "==> 归档 $DAV_URL/$REL_AND/"
  mkcol "$REL_AND"
  put "$APK" "$REL_AND/$APKNAME"
  put "$SRC" "$REL_AND/$SRCNAME"
  put "$PROJ/preview.png" "$REL_AND/ui-preview.png"
  put "$PROJ/README.md" "$REL_AND/README.md"
  put "$PROJ/CHANGELOG-Android.md" "$REL_AND/CHANGELOG-Android.md"
  put "$PROJ/GPL-3.0.txt" "$REL_AND/GPL-3.0.txt"
  if [ -n "$APK_MIUIX" ]; then
    put "$APK_MIUIX" "$REL_AND/$MIUIXNAME"
  fi
fi

if [ -n "$HAP" ] || [ -n "$HAPBIN" ]; then
  echo "==> 归档 $DAV_URL/$REL_HAR/"
  mkcol "$REL_HAR"
  [ -n "$HAPBIN" ] && put "$HAPBIN" "$REL_HAR/$HAPBINNAME"
  put "$HAP" "$REL_HAR/$HAPNAME"
  put "$PROJ/CHANGELOG-HarmonyOS.md" "$REL_HAR/CHANGELOG-HarmonyOS.md"
  put "$PROJ/GPL-3.0.txt" "$REL_HAR/GPL-3.0.txt"
  [ -n "$HAR_PREVIEW" ] && put "$HAR_PREVIEW" "$REL_HAR/ui-preview.png"
  [ -f "$HARMONY_DIR/README.md" ] && put "$HARMONY_DIR/README.md" "$REL_HAR/README.md"
fi

echo "==> 刷新 latest"
if [ -n "$APK" ]; then
  mkcol "android/latest"
  refresh_latest "android/latest"
  put "$APK" "android/latest/$APKNAME"
  put "$SRC" "android/latest/$SRCNAME"
  put "$PROJ/preview.png" "android/latest/ui-preview.png"
  put "$PROJ/README.md" "android/latest/README.md"
  put "$PROJ/CHANGELOG-Android.md" "android/latest/CHANGELOG-Android.md"
  put "$PROJ/GPL-3.0.txt" "android/latest/GPL-3.0.txt"
fi

if [ -n "$HAPBIN" ] || [ -n "$HAP" ]; then
  mkcol "harmony/latest"
  refresh_latest "harmony/latest"
  [ -n "$HAPBIN" ] && put "$HAPBIN" "harmony/latest/$HAPBINNAME"
  put "$HAP" "harmony/latest/$HAPNAME"
  put "$PROJ/CHANGELOG-HarmonyOS.md" "harmony/latest/CHANGELOG-HarmonyOS.md"
  put "$PROJ/GPL-3.0.txt" "harmony/latest/GPL-3.0.txt"
  [ -n "$HAR_PREVIEW" ] && put "$HAR_PREVIEW" "harmony/latest/ui-preview.png"
  [ -f "$HARMONY_DIR/README.md" ] && put "$HARMONY_DIR/README.md" "harmony/latest/README.md"
fi

echo "==> 平台文档"
put "$PROJ/README.md" "android/README.md"
put "$PROJ/CHANGELOG-Android.md" "android/CHANGELOG-Android.md"
put "$PROJ/CHANGELOG-HarmonyOS.md" "harmony/CHANGELOG-HarmonyOS.md"
put "$PROJ/CHANGELOG-Server.md" "server/CHANGELOG-Server.md"
# 根目录放三份日志 + 总目录，总目录里的相对链接才点得开
put "$PROJ/CHANGELOG-Android.md" "CHANGELOG-Android.md"
put "$PROJ/CHANGELOG-HarmonyOS.md" "CHANGELOG-HarmonyOS.md"
put "$PROJ/CHANGELOG-Server.md" "CHANGELOG-Server.md"
put "$PROJ/CHANGELOG.md" "CHANGELOG.md"
put "$PROJ/GPL-3.0.txt" "GPL-3.0.txt"
if [ -f "$HARMONY_DIR/README.md" ]; then
  put "$HARMONY_DIR/README.md" "harmony/README.md"
fi

# ---------- 5. 三份索引 ----------
# 临时目录放在工程内：Git Bash 的 mktemp 会返回带盘符的混合路径（C:\Users\...\Temp/xxx），
# 后续 sha256sum 会给文件名加转义前缀、rm 也可能被安全策略拦下，索性避开。
TMP="$PROJ/out/.pubtmp"
rm -rf "$TMP"
mkdir -p "$TMP"
for ch in android harmony; do
  curl -s -u "$DAV_USER:$DAV_PASS" -o "$TMP/$ch.json" "$DAV_URL/$ch/versions.json" || true
done
curl -s -u "$DAV_USER:$DAV_PASS" -o "$TMP/root.json" "$DAV_URL/versions.json" || true

AND_VER="$VERFULL" AND_CODE="$CODE" AND_REL="$REL_AND" NOTE="$NOTE" CHANNEL="$CHANNEL" \
HAR_VER="$HARMONY_VER" HAR_CODE="${HARMONY_CODE:-0}" HAR_REL="$REL_HAR" \
APK="$APK" APKNAME="$APKNAME" SRC="$SRC" SRCNAME="$SRCNAME" PLATFORM="$PLATFORM" \
HAP="$HAP" HAPNAME="$HAPNAME" HAPBIN="$HAPBIN" HAPBINNAME="$HAPBINNAME" \
PREVIEW="$PROJ/preview.png" HAR_PREVIEW="$HAR_PREVIEW" \
README="$PROJ/README.md" CHANGELOG_AND="$PROJ/CHANGELOG-Android.md" CHANGELOG_HAR="$PROJ/CHANGELOG-HarmonyOS.md" GPL="$PROJ/GPL-3.0.txt" \
python3 - "$TMP" <<'PY'
import datetime, hashlib, json, os, sys

tmp = sys.argv[1]
env = os.environ

def sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()

def rec(name, path):
    if not path or not os.path.exists(path):
        return None
    return {"name": name, "size": os.path.getsize(path), "sha256": sha(path)}

now = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8))).isoformat(timespec="seconds")

def load(p):
    try:
        return json.load(open(p))
    except Exception:
        return {}

def strip_platform(rel, platform):
    # 平台索引里的 dir/apk 是相对平台目录的（archive/…），不能带 android/ 前缀
    prefix = platform + "/"
    return rel[len(prefix):] if rel.startswith(prefix) else rel

AND_REL = strip_platform(env["AND_REL"], "android")
HAR_REL = strip_platform(env["HAR_REL"], "harmony")

# ---------- android ----------
# PLATFORM=harmony 时 APK 为空：整段跳过，不覆盖 Android 归档记录与索引
hist = []
and_entry = None
if env.get("APK"):
    and_files = [rec(env["APKNAME"], env["APK"]), rec(env["SRCNAME"], env["SRC"]),
                 rec("ui-preview.png", env["PREVIEW"]), rec("README.md", env["README"]),
                 rec("CHANGELOG-Android.md", env["CHANGELOG_AND"]), rec("GPL-3.0.txt", env["GPL"])]
    and_files = [f for f in and_files if f]
    apk = and_files[0]
    and_entry = {
        "version": env["AND_VER"], "versionCode": int(env["AND_CODE"]),
        "dir": AND_REL + "/", "apk": "%s/%s" % (AND_REL, env["APKNAME"]),
        "size": apk["size"], "sha256": apk["sha256"], "date": now,
        "note": env["NOTE"], "channel": env.get("CHANNEL", ""),
        "apks": [f for f in and_files if f["name"].endswith(".apk")],
        "files": and_files,
    }
    and_idx = load(os.path.join(tmp, "android.json")) or {"platform": "android"}
    and_idx["platform"] = "android"
    and_idx.setdefault("package", "vip.cdms.maimaihelper")
    and_idx["updated"] = now
    hist = [h for h in and_idx.get("history", []) if h.get("version") != env["AND_VER"]]
    hist.insert(0, and_entry)
    and_idx["history"] = hist
    and_idx["latest"] = and_entry
    and_idx.setdefault("notes", {
        "layout": "latest/ 为当前版本，archive/<版本>/ 为历史归档；鸿蒙 HAP 已独立到 ../harmony/",
    })
    json.dump(and_idx, open(os.path.join(tmp, "and_new.json"), "w"), ensure_ascii=False, indent=2)

# ---------- harmony ----------
if env.get("HAPBIN") or env.get("HAP"):
    files = [rec(env["HAPBINNAME"], env["HAPBIN"]), rec(env["HAPNAME"], env["HAP"]),
             rec("CHANGELOG-HarmonyOS.md", env["CHANGELOG_HAR"]), rec("GPL-3.0.txt", env["GPL"]),
             rec("ui-preview.png", env.get("HAR_PREVIEW"))]
    files = [f for f in files if f]
    hap = files[0]
    har_entry = {
        "version": env["HAR_VER"], "versionCode": int(env["HAR_CODE"] or 0),
        "dir": HAR_REL + "/", "hap": "%s/%s" % (HAR_REL, env["HAPBINNAME"]),
        "size": hap["size"], "sha256": hap["sha256"], "date": now,
        "note": env["NOTE"], "files": files,
    }
    har_idx = load(os.path.join(tmp, "harmony.json")) or {"platform": "harmony"}
    har_idx["platform"] = "harmony"
    har_idx.setdefault("bundleName", "vip.cdms.maimaihelper")
    har_idx["updated"] = now
    hh = [h for h in har_idx.get("history", []) if h.get("version") != env["HAR_VER"]]
    hh.insert(0, har_entry)
    har_idx["history"] = hh
    har_idx["latest"] = har_entry
    json.dump(har_idx, open(os.path.join(tmp, "har_new.json"), "w"), ensure_ascii=False, indent=2)

# ---------- root ----------
root = load(os.path.join(tmp, "root.json")) or {}
if and_entry is not None:
    root_entry = json.loads(json.dumps(and_entry))
    for k in ("dir", "apk"):
        if k in root_entry and not root_entry[k].startswith("android/"):
            root_entry[k] = "android/" + root_entry[k]
    rh = []
    for h in hist:
        e = json.loads(json.dumps(h))
        if not e.get("dir", "").startswith("android/"):
            e["dir"] = "android/" + e["dir"]
            if "apk" in e:
                e["apk"] = "android/" + e["apk"]
        rh.append(e)
    root["latest"] = root_entry
    root["history"] = rh
# 只发鸿蒙时 latest / history 保持远端原样，只刷新 updated 与 channels
root["updated"] = now
root["channels"] = {
    "android": {"index": "android/versions.json", "latest": "android/latest/", "archive": "android/archive/"},
    "harmony": {"index": "harmony/versions.json", "latest": "harmony/latest/", "archive": "harmony/archive/"},
    "server":  {"index": "server/versions.json",  "latest": "server/latest/",  "archive": "server/archive/"},
}
root.setdefault("archive_note",
                "归档自 1.1.0 起；2.1.4-BETA1~3 已由 MaimaiHelper-Beta 并入 android/archive/；"
                "1.2.1 与 1.3.0 在启用归档策略前已被覆盖删除，无法补档。")
json.dump(root, open(os.path.join(tmp, "root_new.json"), "w"), ensure_ascii=False, indent=2)
PY

if [ -f "$TMP/and_new.json" ]; then
  put "$TMP/and_new.json" "android/versions.json"
fi
if [ -f "$TMP/har_new.json" ]; then
  put "$TMP/har_new.json" "harmony/versions.json"
fi
put "$TMP/root_new.json" "versions.json"

# ---------- 6. 回读校验 ----------
echo "==> 校验"
VERIFY=""
if [ -n "$APK" ]; then
  VERIFY="$APK:$REL_AND/$APKNAME $SRC:$REL_AND/$SRCNAME $APK:android/latest/$APKNAME"
fi
if [ -n "$HAPBIN" ]; then
  VERIFY="$VERIFY $HAPBIN:$REL_HAR/$HAPBINNAME $HAPBIN:harmony/latest/$HAPBINNAME"
fi
if [ -n "$HAP" ]; then
  VERIFY="$VERIFY $HAP:$REL_HAR/$HAPNAME"
fi
# 取文件 sha256。GNU coreutils 在文件名含反斜杠（Windows 临时目录路径）时会输出
# 一个前导 \ 作为转义标记，必须先剥掉，否则本地与远端算出来的「哈希」长度不同。
sha_of() {
  sha256sum "$1" | sed 's/^\\//' | awk '{print $1}'
}

for pair in $VERIFY; do
  f=${pair%%:*}; dest=${pair##*:}
  a=$(sha_of "$f")
  ok=0
  # 坚果云在 PUT 之后立刻 GET 偶尔会拿到旧版本或限速响应，重试三次再判失败
  for attempt in 1 2 3; do
    code=$(curl -s -u "$DAV_USER:$DAV_PASS" -o "$TMP/re" -w "%{http_code}" "$DAV_URL/$dest")
    if [ "$code" = "200" ]; then
      b=$(sha_of "$TMP/re")
      if [ "$a" = "$b" ]; then
        ok=1
        break
      fi
    fi
    if [ "$attempt" -lt 3 ]; then
      sleep 2
    fi
  done
  if [ "$ok" = 1 ]; then
    printf "    OK   %s\n" "$dest"
  else
    printf "    FAIL %s（最后一次 HTTP %s）\n" "$dest" "${code:-?}"
    exit 1
  fi
done
rm -rf "$TMP" 2>/dev/null || true

# 产物在发布后复制回工作区根目录（原来写死 /workspace，Windows 上没有该路径）
OUT_DIR="$(cd "$PROJ/.." && pwd)"
copy_back() {
  local src=$1 name=$2
  local dst="$OUT_DIR/$name"
  [ -f "$src" ] || return 0
  # 源头本来就在目标目录时 cp 会报 "same file"，set -e 下会中断
  [ "$src" -ef "$dst" ] || cp "$src" "$dst"
}
if [ -n "$APK" ]; then
  copy_back "$APK" "$APKNAME"
  copy_back "$SRC" "$SRCNAME"
fi
if [ -n "$HAP" ]; then
  copy_back "$HAP" "$HAPNAME"
fi
if [ -n "$HAPBIN" ]; then
  copy_back "$HAPBIN" "$HAPBINNAME"
fi
if [ -n "$APK" ]; then
  echo "==> 完成：Android $VERFULL ($CODE)"
  echo "    安卓归档：$DAV_URL/$REL_AND/"
fi
if [ -n "$HAPBIN" ] || [ -n "$HAP" ]; then
  echo "==> 完成：Harmony $HARMONY_VER ($HARMONY_CODE)"
  echo "    鸿蒙归档：$DAV_URL/$REL_HAR/"
fi
[ -n "$APK" ] && echo "    安装：adb install -r $APKNAME"
# 上面那行在只发鸿蒙时（APK 为空）会返回 1，成为整个脚本的退出码；显式收尾
exit 0
