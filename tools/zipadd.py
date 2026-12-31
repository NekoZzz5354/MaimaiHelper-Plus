#!/usr/bin/env python3
"""往现有 zip/apk 里追加一个条目（替代 Linux 的 `zip -q -X`）。

用法：zipadd.py <目标.zip> <源文件> <条目名>
例：  zipadd.py unsigned.apk dex/classes.dex classes.dex

用追加模式重写中央目录；不写额外字段（对应 zip 的 -X）。
"""
import sys
import zipfile

if len(sys.argv) != 4:
    sys.exit("用法：zipadd.py <目标.zip> <源文件> <条目名>")

apk, src, arcname = sys.argv[1], sys.argv[2], sys.argv[3]

with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    # 先删掉同名旧条目，避免重复
    names = set(z.namelist())
    if arcname in names:
        z.remove(arcname) if hasattr(z, "remove") else None
    z.write(src, arcname)

print(f"zipadd: {arcname} -> {apk}")
