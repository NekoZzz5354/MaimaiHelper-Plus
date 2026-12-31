#!/usr/bin/env python3
"""把 res-miuix 转成「可嵌入 MD3 主应用」的资源目录。

Miuix 分支原本靠资源覆盖（同名替换）实现，两个分支不可能共存于一个 APK。
这里把 Miuix 的配色 / drawable / 样式统一加 `mx_` 前缀，布局改名为
activity_main_miuix.xml，于是主应用可以同时包含两套界面，运行时二选一。

用法：gen_miuix_embed.py [源目录] [输出目录]
默认：app/res-miuix -> app/res-miuix-embed
"""
import os
import re
import shutil
import sys

ROOT = os.path.dirname(os.path.abspath(__file__))
SRC = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "app", "res-miuix")
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(ROOT, "app", "res-miuix-embed")


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    # newline="" 关闭换行转换：Windows 上也不会把 \n 写成 \r\n，
    # 保证与 Linux 端生成的文件逐字节一致
    with open(path, "w", encoding="utf-8", newline="") as f:
        f.write(text)


def color_names():
    names = set()
    for rel in ("values/colors.xml", "values-night/colors.xml"):
        path = os.path.join(SRC, rel)
        if os.path.exists(path):
            names.update(re.findall(r'<color\s+name="([^"]+)"', read(path)))
    return names


def drawable_names():
    """所有 drawable* 目录（含 -night）里的文件名，按文件名做前缀映射。"""
    names = set()
    for entry in os.listdir(SRC):
        folder = os.path.join(SRC, entry)
        if not os.path.isdir(folder) or not entry.startswith("drawable"):
            continue
        names.update(name[:-4] for name in os.listdir(folder) if name.endswith(".xml"))
    return names


def color_state_names():
    """res/color 下的状态色（开关、单选等），也按 mx_ 前缀复制一份。"""
    folder = os.path.join(SRC, "color")
    if not os.path.isdir(folder):
        return set()
    return {name[:-4] for name in os.listdir(folder) if name.endswith(".xml")}


COLORS = color_names()
DRAWABLES = drawable_names()
COLOR_STATES = color_state_names()
STYLE_MAP = {
    "Widget.Field": "Widget.MxField",
    "Widget.NumberField": "Widget.MxNumberField",
}


def rewrite(text):
    def color(match):
        name = match.group(1)
        if name in COLORS or name in COLOR_STATES:
            return "@color/mx_" + name
        return match.group(0)

    def drawable(match):
        name = match.group(1)
        return "@drawable/mx_" + name if name in DRAWABLES else match.group(0)

    text = re.sub(r"@color/([A-Za-z0-9_]+)", color, text)
    text = re.sub(r"@drawable/([A-Za-z0-9_]+)", drawable, text)
    for old, new in STYLE_MAP.items():
        text = text.replace("@style/" + old + '"', "@style/" + new + '"')
        text = text.replace('style="' + old + '"', 'style="' + new + '"')
        text = text.replace('parent="' + old + '"', 'parent="' + new + '"')
    return text


def convert_colors(src_rel, dst_rel):
    path = os.path.join(SRC, src_rel)
    if not os.path.exists(path):
        return
    text = read(path)
    text = re.sub(r'<color\s+name="([^"]+)"',
                  lambda m: '<color name="mx_%s"' % m.group(1), text)
    write(os.path.join(OUT, dst_rel), text)


def main():
    if os.path.exists(OUT):
        shutil.rmtree(OUT)

    # 配色
    convert_colors("values/colors.xml", "values/mx_colors.xml")
    convert_colors("values-night/colors.xml", "values-night/mx_colors.xml")

    # 样式：只保留控件样式，AppTheme / TextAppearance 与基础资源同名，不能带进来
    styles = os.path.join(SRC, "values/styles.xml")
    if os.path.exists(styles):
        text = rewrite(read(styles))
        blocks = []
        for name in STYLE_MAP:
            match = re.search(
                r'<style\s+name="%s".*?</style>' % re.escape(name), text, re.S)
            if match:
                blocks.append(match.group(0).replace(
                    'name="%s"' % name, 'name="%s"' % STYLE_MAP[name], 1))
        body = "\n\n".join(blocks)
        write(os.path.join(OUT, "values/mx_styles.xml"),
              '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
              + body + '\n</resources>\n')

    # drawable（含 drawable-night 等限定目录）
    for entry in sorted(os.listdir(SRC)):
        folder = os.path.join(SRC, entry)
        if not os.path.isdir(folder) or not entry.startswith("drawable"):
            continue
        for name in sorted(DRAWABLES):
            path = os.path.join(folder, name + ".xml")
            if not os.path.exists(path):
                continue
            text = rewrite(read(path))
            write(os.path.join(OUT, entry, "mx_" + name + ".xml"), text)

    # 状态色（res/color）：内部引用的调色板同步换成 mx_
    for name in sorted(COLOR_STATES):
        text = rewrite(read(os.path.join(SRC, "color", name + ".xml")))
        write(os.path.join(OUT, "color", "mx_" + name + ".xml"), text)

    # 布局
    layout = os.path.join(SRC, "layout/activity_main.xml")
    if os.path.exists(layout):
        write(os.path.join(OUT, "layout/activity_main_miuix.xml"), rewrite(read(layout)))

    print(OUT)


if __name__ == "__main__":
    main()
