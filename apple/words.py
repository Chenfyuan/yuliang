#!/usr/bin/env python3
"""查界面上的话：代码里每一句 L("…") 都要有英文，和 docs/words.json 里有的说法一致，也没有忘了包起来的中文。

    python3 apple/words.py          检查
    python3 apple/words.py --write  把共用的说法抄进 en.json，去掉用不到的，再检查
"""
import json, pathlib, re, sys

ROOT = pathlib.Path(__file__).parent
TABLE = ROOT / "Core/Sources/YuanqueCore/Resources/en.json"
SHARED = ROOT.parent / "docs/words.json"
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
    """一个文件里的所有文字：(是不是包在 L 里, 内容, 行号)。跳过注释、多行文字、正则和 #"…"#。

    同一句中文在两个地方英文不同时，写成 L("…", "words.json 里的名字")，内容后面就接上 #名字。
    """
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
            wrapped = bool(re.search(r"(?<![A-Za-z])L\($", source[max(0, i - 3) : i]))
            named = re.match(r', "([\w.]+)"\)', source[end:]) if wrapped else None
            yield wrapped, text + (f"#{named[1]}" if named else ""), line
            for code in inner:
                for wrapped, t, n in strings(code):
                    yield wrapped, t, line + n - 1
            i = end
        else:
            i += 1


def shared():
    """words.json 里的中文和英文，{name} 按在中文里出现的先后换成 {0}、{1}。"""
    table = {}
    for name, entry in json.loads(SHARED.read_text("utf-8")).items():
        order = list(dict.fromkeys(re.findall(r"\{(\w+)\}", entry["zh"])))
        number = lambda text: re.sub(r"\{(\w+)\}", lambda m: "{%s}" % (order.index(m[1]) if m[1] in order else m[1]), text)
        en = entry["en"]
        en = {k: number(v) for k, v in en.items()} if isinstance(en, dict) else number(en)
        table.setdefault(number(entry["zh"]), []).append((name, en))
        table[f"{number(entry['zh'])}#{name}"] = [(name, en)]
    return table


def main():
    words, common = json.loads(TABLE.read_text("utf-8")), shared()
    problems, used = [], {}
    for file in sorted(ROOT.rglob("*.swift")):
        if "Tests" in str(file.relative_to(ROOT)) or {".build", "Tools"} & set(file.parts):
            continue
        source = file.read_text("utf-8")
        exempt = {n for n, line in enumerate(source.split("\n"), 1) if "// 只有中文用" in line or "// 两种语言一样" in line}
        for wrapped, text, line in strings(source):
            if wrapped:
                used.setdefault(text, f"{file.relative_to(ROOT)}:{line}")
            elif HAN.search(text) and line not in exempt:
                problems.append(f"{file.relative_to(ROOT)}:{line} 没有包在 L(…) 里：{text}")
    if "--write" in sys.argv:
        words = {t: common[t][0][1] if t in common and words.get(t) not in [en for _, en in common[t]] else words.get(t, "") for t in used}
        TABLE.write_text(json.dumps(words, ensure_ascii=False, indent=2) + "\n", "utf-8")
    for text, where in used.items():
        english = words.get(text)
        if not english:
            problems.append(f"{where} 没有英文：{text}")
            continue
        for one in english.values() if isinstance(english, dict) else [english]:
            if not set(re.findall(r"\{(\w+)[|}]", one)) <= set(re.findall(r"\{(\d)\}", text)):
                problems.append(f"{where} 英文里多了位置：{one}")
            if HAN.search(one):
                problems.append(f"{where} 英文里有中文：{one}")
        if text in common and english not in [en for _, en in common[text]]:
            problems.append(f"{where} 和 docs/words.json 的 {common[text][0][0]} 不一样：{english}")
    problems += [f"用不到了：{text}" for text in words if text not in used]
    problems += [f"docs/words.json 里没有 {text.split('#')[1]}：{where}" for text, where in used.items() if "#" in text and text not in common]
    print("\n".join(problems) or f"{len(used)} 句都有英文，其中 {sum(t in common for t in used)} 句和各平台共用")
    return 1 if problems else 0


sys.exit(main())
