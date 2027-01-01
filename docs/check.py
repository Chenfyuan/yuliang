#!/usr/bin/env python3
"""检查各语言的 README 和更新说明对不对得上。用法：python3 docs/check.py"""
import re
import sys
from pathlib import Path
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parent.parent
READMES = ["README.md", "README.zh-CN.md", "README.zh-TW.md", "README.ja.md", "README.ko.md"]
CHANGELOGS = {"CHANGELOG.md": ["Added", "Improved", "Fixed"], "CHANGELOG.zh-CN.md": ["新增", "改进", "修复"]}
problems = []


def read(name):
    return (ROOT / name).read_text(encoding="utf-8")


def slug(title):
    """GitHub 给标题起的锚点。"""
    return re.sub(r"[^\w\- ]", "", title.strip().lower()).replace(" ", "-")


def titles(text):
    return re.findall(r"^#{1,6} (.+)$", re.sub(r"```.*?```", "", text, flags=re.S), flags=re.M)


def links(text):
    return re.findall(r"\]\(([^)\s]+)\)", text) + re.findall(r'(?:href|src|srcset)="([^"]+)"', text)


def check_links(name):
    for link in links(re.sub(r"```.*?```", "", read(name), flags=re.S)):
        if re.match(r"https?:", link) or link.startswith("../../"):
            continue
        path, _, anchor = unquote(link).partition("#")
        target = (ROOT / name).parent / path if path else ROOT / name
        if not target.exists():
            problems.append(f"{name}：链接指到的文件不存在：{link}")
        elif anchor and target.suffix == ".md" and anchor not in map(slug, titles(target.read_text(encoding="utf-8"))):
            problems.append(f"{name}：链接指到的段落不存在：{link}")


def shape(text):
    """一份 README 的骨架。各语言只有文字不同，这些应该一样。"""
    return {
        "标题": [len(m) for m in re.findall(r"^(#{2,6}) ", text, flags=re.M)],
        "表格行数": [len(t.strip().splitlines()) for t in re.findall(r"(?:^\|.*\n)+", text, flags=re.M)],
        "列表条数": len(re.findall(r"^(?:-|\d+\.) ", text, flags=re.M)),
        "常见问题": text.count("<summary>"),
        # 英文界面的图叫 xxx-en-light.webp，和 xxx-light.webp 算同一张
        "图片": [p.replace("-en-", "-") for p in re.findall(r'docs/images/[\w.-]+', text)],
        "代码": re.findall(r"```.*?```", text, flags=re.S),
        "网址": sorted(set(re.findall(r"\]\((https?:[^)]+)\)", text))),
        "藏起来的下载表": text.count("<!--"),
    }


def versions(name):
    parts = re.split(r"^## \[(.+)$", read(name), flags=re.M)[1:]
    found = []
    for head, body in zip(parts[::2], parts[1::2]):
        if not re.fullmatch(r"Unreleased\]|\d+\.\d+\.\d+\] - \d{4}-\d\d-\d\d", head):
            problems.append(f"{name}：标题格式不对：## [{head}")
        kinds = []
        for kind, items in re.findall(r"^### (.+)\n((?:(?!^### ).*\n?)*)", body, flags=re.M):
            if kind not in CHANGELOGS[name]:
                problems.append(f"{name}：[{head} 里的分类不认识：{kind}")
                continue
            kinds.append((CHANGELOGS[name].index(kind), len(re.findall(r"^- ", items, flags=re.M))))
        found.append((head, kinds))
    return found


base = shape(read(READMES[1]))
for name in READMES:
    text = read(name)
    for other in READMES:
        if other != name and f'href="{other}"' not in text:
            problems.append(f"{name}：顶部少了到 {other} 的链接")
    for what, value in shape(text).items():
        if value != base[what] and not (what == "图片" and sorted(value) == sorted(base[what])):
            problems.append(f"{name}：{what}和 {READMES[1]} 对不上：{value} ≠ {base[what]}")

english, chinese = (versions(name) for name in CHANGELOGS)
if english != chinese:
    problems.append(f"两份更新说明对不上（版本、分类、条数）：\n    英文 {english}\n    中文 {chinese}")
released = [head.split("]")[0] for head, _ in chinese if not head.startswith("Unreleased")]
if (ROOT / "VERSION").exists() and read("VERSION").strip() != released[0]:
    problems.append(f"VERSION 是 {read('VERSION').strip()}，更新说明里最新的是 {released[0]}")
for name in READMES:
    if f"**{released[0]}" not in read(name):
        problems.append(f"{name}：没写最新版本 {released[0]}")

for name in [*READMES, *CHANGELOGS, "docs/开发.md"]:
    check_links(name)

print("\n".join(problems) or "都对得上")
sys.exit(bool(problems))
