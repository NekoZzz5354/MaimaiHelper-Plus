#!/usr/bin/env bash
# 转发壳：在 maimaihelper-project 里发版时也能跑门禁，实现只有工作区根 tools/ 一份。
IMPL="$(cd "$(dirname "$0")/../.." 2>/dev/null && pwd)/tools/preflight.sh"
[ -f "$IMPL" ] || { printf 'preflight: 找不到门禁实现（%s），请在完整工作区运行\n' "$IMPL" >&2; exit 2; }
exec "$IMPL" "$@"
