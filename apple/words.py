#!/usr/bin/env python3
"""查界面上的话：代码里每一句 L("…") 都要有英文，英文里的数字位置要对得上，也没有忘了包起来的中文。

    python3 apple/words.py          检查
    python3 apple/words.py --list   列出还没有英文的
"""
import json, pathlib, re, sys

ROOT = pathlib.Path(__file__).parent
TABLE = ROOT / "Core/Sources/YuanqueCore/Resources/en.json"
HAN = re.compile(r"[\u4e00-\u9fff]")


def literal(source, at):
    """从开头的引号读到结尾，返回 (内容, 结束的位置, 里面插进来的代码)。插进来的代码换成 {0}、{1}。"""
    out, inner, i = [], [], at + 1
    while source[i] != '"':
        if source[i] != "\\":
            out.append(source[i])
            i += 1
        elif source[i + 1] == "(":
            depth, j = 1, i + 2
            while depth:
                if source[j] == '"':
                    j = literal(source, j)[1]
                    continue
                depth += {"(": 1, ")": -1}.get(source[j], 0)
                j += 1
            out.append("{%d}" % len(inner))
            inner.append(source[i + 2 : j - 1])
            i = j
        else:
            out.append({"n": "\n", "t": "\t"}.get(source[i + 1], source[i + 1]))
            i += 2
    return "".join(out), i + 1, inner


def strings(source):
    """一个文件里的所有文字：(是不是包在 L 里, 内容, 行号)。跳过注释、多行文字和 #"…"#。"""
    i = 0
    while i < len(source):
        if source.startswith("//", i):
            i = source.find("\n", i) if "\n" in source[i:] else len(source)
        elif source.startswith("/*", i):
            i = source.index("*/", i) + 2
        elif source.startswith('"""', i):
            i = source.index('"""', i + 3) + 3
        elif source.startswith('#"', i):
            i = source.index('"#', i + 2) + 2
        elif source[i] == '"':
            text, end, inner = literal(source, i)
            line = source.count("\n", 0, i) + 1
            yield bool(re.search(r"(?<![A-Za-z])L\($", source[max(0, i - 3) : i])), text, line
            for code in inner:
                for wrapped, t, n in strings(code):
                    yield wrapped, t, line + n - 1
            i = end
        else:
            i += 1


def main():
    words = json.loads(TABLE.read_text("utf-8"))
    problems, used = [], {}
    for file in sorted(ROOT.rglob("*.swift")):
        if "Tests" in file.parts or ".build" in file.parts:
            continue
        source = file.read_text("utf-8")
        exempt = {n for n, line in enumerate(source.split("\n"), 1) if "只有中文用" in line}
        for wrapped, text, line in strings(source):
            if wrapped:
                used.setdefault(text, f"{file.relative_to(ROOT)}:{line}")
            elif HAN.search(text) and line not in exempt:
                problems.append(f"{file.relative_to(ROOT)}:{line} 没有包在 L(…) 里：{text}")
    for text, where in used.items():
        if text not in words:
            problems.append(f"{where} 没有英文：{text}")
        elif set(re.findall(r"\{(\d)", text)) < set(re.findall(r"\{(\d)", words[text])):
            problems.append(f"{where} 英文里多了位置：{words[text]}")
    problems += [f"用不到了：{text}" for text in words if text not in used]
    problems += [f"英文里有中文：{text}" for text in words.values() if HAN.search(text)]
    if "--list" in sys.argv:
        print(json.dumps({t: "" for t in used if t not in words}, ensure_ascii=False, indent=2))
        return 0
    print("\n".join(problems) or f"{len(used)} 句，都有英文")
    return 1 if problems else 0


sys.exit(main())
