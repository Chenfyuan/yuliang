#!/usr/bin/env python3
"""重新裁剪界面用的两套字体。平时不用运行：只有界面上出现了没收进来的字，测试会提醒你跑一次。

先装 fonttools，从 https://github.com/google/fonts 的 ofl/inter 和 ofl/notosanssc 下载两份可变字体，再运行：
    python3 desktop/tools/fonts.py Inter.ttf NotoSansSC.ttf
"""
import glob
import pathlib
import subprocess
import sys

root = pathlib.Path(__file__).resolve().parents[2]
out = root / "desktop/src/main/resources/fonts"
inter, chinese = sys.argv[1:3]


def common():
    """GB2312 的一级汉字和符号区。生僻字用系统里的字体。"""
    for high in [0xA1, 0xA3, *range(0xB0, 0xD8)]:
        for low in range(0xA1, 0xFF):
            try:
                yield bytes([high, low]).decode("gb2312")
            except UnicodeDecodeError:
                pass


words = "".join(pathlib.Path(f).read_text(encoding="utf-8") for f in [root / "docs/words.json", root / "shared/words.json", root / "desktop/words.json"])
chars = "".join(sorted({c for c in [*common(), *words, "\u200b"] if ord(c) >= 0x2000}))


def subset(font, name, *options):
    subprocess.run([sys.executable, "-m", "fontTools.subset", font, f"--output-file={out / name}", "--name-IDs=*", "--notdef-outline", *options], check=True)


subset(chinese, "NotoSansSC.ttf", f"--text={chars}", "--unicodes=0020-007E,00A0-00FF", "--layout-features=kern,liga,locl,ccmp,palt,halt")
subset(
    inter, "Inter.ttf", "--layout-features=kern,liga,calt,ccmp,locl,mark,mkmk,tnum,case",
    "--unicodes=0000-024F,0259,02BB-02DD,0300-036F,0370-03FF,0400-052F,1E00-1EFF,2000-206F,2070-209F,20A0-20BF,2100-214F,2190-2193,2212,2215,2248,2260,2264,2265,FB01,FB02",
)
