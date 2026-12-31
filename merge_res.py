#!/usr/bin/env python3
"""把分支资源覆盖到基础资源目录，产出一份合并后的 res 目录。

用法：merge_res.py <base_res> <out_dir> <overlay_res> [overlay_res...]

- values*/ 下的 XML 按资源名逐条替换（避免整文件覆盖丢掉未覆盖的条目）
- 其余目录（drawable、mipmap…）按文件名直接替换
"""
import os
import re
import shutil
import sys


def merge_values(src_file, dst_file):
    src = open(src_file, encoding="utf-8").read()
    if not os.path.exists(dst_file):
        os.makedirs(os.path.dirname(dst_file), exist_ok=True)
        shutil.copy2(src_file, dst_file)
        return
    dst = open(dst_file, encoding="utf-8").read()

    pattern = re.compile(r"<(\w+)\b[^>]*\bname=\"([^\"]+)\"[^>]*>.*?</\1>", re.S)
    for match in pattern.finditer(src):
        tag, name = match.group(1), match.group(2)
        block = match.group(0)
        one = re.compile(
            r"<%s\b[^>]*\bname=\"%s\"[^>]*>.*?</%s>" % (tag, re.escape(name), tag), re.S)
        if one.search(dst):
            dst = one.sub(lambda _m: block, dst, count=1)
        else:
            dst = dst.replace("</resources>", block + "\n</resources>", 1)
    # newline="" 关闭换行转换，产物与 Linux 端一致（Windows 上不会写成 CRLF）
    open(dst_file, "w", encoding="utf-8", newline="").write(dst)


def main():
    if len(sys.argv) < 4:
        raise SystemExit("用法：merge_res.py <base_res> <out_dir> <overlay>...")
    base, out = sys.argv[1], sys.argv[2]
    overlays = sys.argv[3:]
    if os.path.exists(out):
        shutil.rmtree(out)
    shutil.copytree(base, out)

    for overlay in overlays:
        for root, _dirs, files in os.walk(overlay):
            rel = os.path.relpath(root, overlay)
            target_dir = out if rel == "." else os.path.join(out, rel)
            os.makedirs(target_dir, exist_ok=True)
            in_values = rel.split(os.sep)[0].startswith("values")
            for name in files:
                src = os.path.join(root, name)
                dst = os.path.join(target_dir, name)
                if in_values and name.endswith(".xml") and os.path.exists(dst):
                    merge_values(src, dst)
                else:
                    shutil.copy2(src, dst)
    print(out)


if __name__ == "__main__":
    main()
