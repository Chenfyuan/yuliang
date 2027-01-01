"""发版最后一步：核对各平台的安装包，写好发布页，在 main 上生成或更新 Release 草稿。

这里只会写草稿。公开发布由人在 GitHub 页面上点，流程里没有、也不要加自动公开的步骤。
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

# 每个平台：流程名、显示的名字、文件名（{v} 是版本号）、给下载的人看的话（中文、英文）、是不是一定要有
PACKAGES = [
    ("windows", "Windows", "yuanque-windows-x64-{v}-setup.exe", True,
     "多数电脑选这个。Windows 10 2004 或更新。没有代码签名，弹出“Windows 已保护你的电脑”时点“更多信息 > 仍要运行”。",
     "Most PCs. Windows 10 2004 or later. Not code-signed: if SmartScreen appears, choose More info > Run anyway."),
    ("windows", "Windows (ARM)", "yuanque-windows-arm64-{v}-setup.exe", True,
     "骁龙处理器的电脑选这个。同样没有代码签名。",
     "For Snapdragon PCs. Not code-signed either."),
    ("apple", "Mac", r"yuanque-mac-(universal|arm64)-{v}\.dmg", True,
     "没有苹果签名和公证。第一次打开会被拦下，到“系统设置 > 隐私与安全性”里点“仍要打开”。",
     "Not signed or notarized by Apple. macOS blocks the first launch: allow it in System Settings > Privacy & Security."),
    ("apple", "iPhone 模拟器 / iPhone simulator", "yuanque-ios-simulator-{v}.zip", True,
     "只能在 Mac 上的 Xcode 模拟器里运行，**装不到真的 iPhone 上**。",
     "Runs only in the Xcode simulator on a Mac. **It can't be installed on a real iPhone.**"),
    ("linux", "Linux (deb)", "yuanque-linux-x64-{v}.deb", True,
     "Ubuntu 24.04 或更新，x64。",
     "Ubuntu 24.04 or later, x64."),
    ("linux", "Linux (jar)", "yuanque-linux-x64-{v}.jar", False,
     "其他发行版用这个，要有 Java 21。",
     "For other distributions. Needs Java 21."),
    ("android", "安卓 / Android", "yuanque-android-{v}.apk", False,
     "安卓 8 或更新。",
     "Android 8 or later."),
    ("android", "安卓（测试签名） / Android (test-signed)", "yuanque-android-{v}-testsigned.apk", False,
     "安卓 8 或更新。**这是测试签名**：每次打包的签名都不同，以后装任何新版本（包括正式签名的）都要先卸载这一个，数据会一起清掉。",
     "Android 8 or later. **Test-signed**: the key changes with every build, so you must uninstall this one, and lose its data, before installing any later version."),
    ("server", "后端 / Server", "yuanque-server-{v}.zip", True,
     "手机不在同一个局域网时才需要，装在自己的 Linux 机器上，要有 Java 21。",
     "Only needed when the phone isn't on the same network. Runs on your own Linux machine with Java 21."),
]
NAMES = {"windows": "Windows", "apple": "Mac 和 iPhone", "linux": "Linux", "android": "安卓", "server": "后端"}
NAMES_EN = {"windows": "Windows", "apple": "Mac and iPhone", "linux": "Linux", "android": "Android", "server": "the server"}

repo = os.environ["GITHUB_REPOSITORY"]
commit = os.environ["GITHUB_SHA"]


def gh(*args: str, body: dict | None = None):
    done = subprocess.run(["gh", "api", *args, *(["--input", "-"] if body is not None else [])],
                          input=json.dumps(body) if body is not None else None, capture_output=True, text=True)
    if done.returncode:
        sys.exit(f"::error::gh api {' '.join(args)}：{done.stderr.strip()}")
    return json.loads(done.stdout) if done.stdout.strip() else None


def changes(file: str, version: str) -> str | None:
    """从更新说明里截出这一版：标题 `## [2.0.0] - 日期` 的下一行起，到下一个 `## [` 为止。"""
    if not Path(file).is_file():
        return None
    lines, inside = [], False
    for line in Path(file).read_text(encoding="utf-8").splitlines():
        if line.startswith("## ["):
            inside = line.startswith(f"## [{version}]")
        elif inside:
            lines.append(line)
    return "\n".join(lines).strip() or None


def collect(folder: Path, version: str, results: dict[str, str]):
    """认出每个包。多出来的、该有却没有的，都算出错。"""
    left = {p.name: p for p in folder.rglob("*") if p.is_file()} if folder.is_dir() else {}
    found, problems = [], {}
    for platform, title, pattern, required, zh, en in PACKAGES:
        regex = pattern.replace("{v}", re.escape(version)) if "\\" in pattern else re.escape(pattern.replace("{v}", version))
        name = next((n for n in sorted(left) if re.fullmatch(regex, n)), None)
        if name:
            path = left.pop(name)
            found.append({"platform": platform, "title": title, "path": path, "zh": zh, "en": en,
                          "sha256": hashlib.sha256(path.read_bytes()).hexdigest()})
        elif required and results.get(platform) == "success":
            problems.setdefault(platform, f"流程跑完了，但没有交出 {title.split(' / ')[0]} 的安装包")
    if results.get("android") == "success" and not any(p["platform"] == "android" for p in found):
        problems["android"] = "流程跑完了，但没有交出 APK"
    for platform, result in results.items():
        if result not in ("success", "skipped"):
            problems[platform] = "这次没打出来"
    for name in left:
        problems.setdefault(name, "不认识的文件，名字不符合约定，没放进草稿")
    return found, problems


def page(version: str, found: list, missing: list[str], problems: dict) -> tuple[str, list[str]]:
    """发布页：中文在前，英文在后。"""
    zh, en = changes("CHANGELOG.zh-CN.md", version), changes("CHANGELOG.md", version)
    todo = [f"{NAMES.get(k, k)}：{v}" for k, v in problems.items()]
    todo += [f"缺少 {version} 的更新说明（{file}）" for file, text in (("CHANGELOG.zh-CN.md", zh), ("CHANGELOG.md", en)) if not text]
    if changes("CHANGELOG.zh-CN.md", "Unreleased") or changes("CHANGELOG.md", "Unreleased"):
        todo.append(f"更新说明里还有没归到 {version} 的改动（在 Unreleased 下面），安装包里已经带上了。一般是该改成新版本号再发")
    docs = subprocess.run([sys.executable, "docs/check.py"], capture_output=True, text=True)
    if docs.returncode:
        todo.append("更新说明或 README 对不上，跑一遍 `python3 docs/check.py` 看是哪里")
        print(docs.stdout + docs.stderr)
    out = []
    if todo:
        out += ["> [!CAUTION]", "> **先别发布，还有没齐的：**", *[f"> - {line}" for line in todo], ""]
    sums = "\n".join(f"{p['sha256']}  {p['path'].name}" for p in found)

    def table(head: str, key: str):
        return [head, "| --- | --- | --- |", *[f"| {p['title'].split(' / ')[0 if key == 'zh' else -1]} | `{p['path'].name}` | {p[key]} |" for p in found], ""]

    out += [zh or "（缺少更新说明）", "", "## 下载哪个", "", *table("| 系统 | 文件 | 要知道的 |", "zh")]
    if missing:
        out += [f"这一版还没有：{'、'.join(NAMES[m] for m in missing)}。", ""]
    out += ["想核对文件有没有下坏，对照 `SHA256SUMS.txt`。", "", "---", ""]
    out += [en or "(Release notes missing)", "", "## Which file", "", *table("| System | File | Good to know |", "en")]
    if missing:
        out += [f"Not in this version yet: {', '.join(NAMES_EN[m] for m in missing)}.", ""]
    out += ["To check a download, compare it with `SHA256SUMS.txt`.", "", "<details><summary>SHA-256</summary>", "", "```", sums, "```", "", "</details>", ""]
    return "\n".join(out), todo


def save(version: str, title: str, body: str, files: list[Path]) -> str:
    """同一个版本号只留一份草稿，重跑就更新它；已经公开的绝不碰。"""
    tag = f"v{version}"
    # 分页拿全，草稿也在里面（按标签查是查不到草稿的）
    every, page_number = [], 1
    while batch := gh(f"repos/{repo}/releases?per_page=100&page={page_number}"):
        every += batch
        page_number += 1
    same = [r for r in every if r["tag_name"] == tag]
    if any(not r["draft"] for r in same):
        sys.exit(f"::error::{tag} 已经公开发布，不会改它")
    content = {"tag_name": tag, "target_commitish": commit, "name": title, "body": body, "draft": True}
    if same:
        release = same[0]
        print(f"更新已有的草稿 {release['html_url']}")
        if len(same) > 1:
            print(f"::warning::{tag} 有 {len(same)} 份草稿，只更新最近的一份，其余的请自己删")
    else:
        release = gh("-X", "POST", f"repos/{repo}/releases", body={**content, "body": "正在上传，还没好。", "name": f"{title}（上传中）"})
        print(f"新建草稿 {release['html_url']}")
    here = f"repos/{repo}/releases/{release['id']}"
    for asset in gh(f"{here}/assets?per_page=100"):
        gh("-X", "DELETE", f"repos/{repo}/releases/assets/{asset['id']}")
    upload = release["upload_url"].split("{")[0]
    for file in files:
        # 上传前再看一眼，万一有人正好在这时点了发布
        if not gh(here)["draft"]:
            sys.exit(f"::error::{tag} 刚刚被公开发布了，停下不再改")
        gh("-X", "POST", f"{upload}?name={file.name}", "-H", "Content-Type: application/octet-stream", "--input", str(file))
    gh("-X", "PATCH", here, body=content)

    now = gh(here)
    want = {f.name: hashlib.sha256(f.read_bytes()).hexdigest() for f in files}
    have = {a["name"]: (a.get("digest") or "").removeprefix("sha256:") for a in now["assets"]}
    if not now["draft"] or want != have:
        sys.exit(f"::error::草稿和打好的包对不上：{want} {have}")
    return now["html_url"]


def main():
    version = os.environ["VERSION"]
    needs = json.loads(os.environ["NEEDS"])
    results = {k: v["result"] for k, v in needs.items() if k not in ("plan", "pin")}
    missing = [k for k, r in results.items() if r == "skipped"]
    found, problems = collect(Path(sys.argv[1]), version, results)
    body, todo = page(version, found, missing, problems)
    title = f"圆缺 {version}" + ("（还不齐，先别发布）" if todo else "")

    link = None
    if os.environ["GITHUB_REF"] == "refs/heads/main":
        if not found:
            sys.exit("::error::一个平台都没打出来，不建草稿")
        with tempfile.TemporaryDirectory() as tmp:
            sums = Path(tmp, "SHA256SUMS.txt")
            sums.write_text("".join(f"{p['sha256']}  {p['path'].name}\n" for p in found), encoding="utf-8")
            link = save(version, title, body, [*(p["path"] for p in found), sums])
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
        out.write(f"# {title}\n\n" + (f"**[打开草稿]({link})**，核对后自己点发布。\n\n" if link else "不在 main 上，只是试跑，没有建草稿。下面是草稿会有的内容。\n\n") + body)
    print(f"{title}\n{len(found)} 个包：" + "".join(f"\n  {p['path'].name}  {p['path'].stat().st_size / 1e6:.1f} MB" for p in found))
    for m in missing:
        print(f"还没有 {NAMES[m]} 版")
    for line in todo:
        print(f"::warning::{line}")
    if problems:
        sys.exit("::error::有平台没齐，修好后在这次运行里点 Re-run failed jobs，草稿会自己补上")


if __name__ == "__main__":
    main()
