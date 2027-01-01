"""发版第一步：读 VERSION，看这个版本能不能打，再看仓库里现在有哪些平台。"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

PLATFORMS = {"windows": "windows", "apple": "apple", "linux": "desktop", "android": "android", "server": "server"}

version = Path("VERSION").read_text(encoding="utf-8").strip()
if not re.fullmatch(r"\d+\.\d{1,2}\.\d{1,2}", version):
    sys.exit(f"::error file=VERSION::VERSION 里要写成 2.1.0 这样，现在是“{version}”")

platforms = [name for name, folder in PLATFORMS.items() if Path(folder).is_dir()]

# 草稿不带标签，标签是公开发布时才有的。有了标签就说明已经公开，绝不再动
tag = subprocess.run(["git", "ls-remote", "--tags", "origin", f"refs/tags/v{version}"], capture_output=True, text=True, check=True)
if tag.stdout.strip():
    message = f"{version} 已经公开发布过，不会再动它。要发新的，先把 VERSION 改成新版本号"
    if os.environ["GITHUB_EVENT_NAME"] == "workflow_dispatch":
        sys.exit(f"::error file=VERSION::{message}")
    print(f"::notice file=VERSION::{message}")
    platforms = []

with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
    out.write(f"version={version}\nplatforms={json.dumps(platforms)}\n")
print(f"版本 {version}，要打的平台：{'、'.join(platforms) or '没有'}")
