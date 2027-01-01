#!/bin/bash
# 编译、打包、在这台机器上装上打开，再把每一页点一遍。要 Xcode 26。
#   apple/Tools/build.sh mac     打出通用的 .dmg
#   apple/Tools/build.sh phone   打出模拟器用的 .zip
# 成品在 build/dist，截图在 build/shots。YUANQUE_BOX 给了后端的文件夹，手机就顺便连一次真的后端。
set -euo pipefail
cd "$(dirname "$0")/../.."
kind=$1 version=$(tr -d '[:space:]' < VERSION)
IFS=. read -r major minor patch <<< "$version"
number=$((major * 10000 + minor * 100 + patch))
out=build/dist shots=$PWD/build/shots
rm -rf "$out" "$shots" && mkdir -p "$out" "$shots"

# 日志很长，只看出错的地方，全文留在 build/ 里
quiet() { # 名字 命令…
    local log=build/$1.log
    shift
    "$@" > "$log" 2>&1 && { grep -E "/apple/.*warning:" "$log" | sort -u || true; return; }
    grep -E "(error|warning):|\*\* |XCTAssert|Test Case.*failed" "$log" | sort -u | head -150
    tail -15 "$log"
    return 1
}

build() { # 方案 目的地
    quiet "build-$1" xcodebuild build-for-testing -project apple/Yuanque.xcodeproj -scheme "$1" -configuration Release -destination "$2" -derivedDataPath build/apple \
        MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$number" ARCHS="arm64 x86_64" ONLY_ACTIVE_ARCH=NO
}

run() { # 方案 目的地
    export TEST_RUNNER_SERVER=${YUANQUE_PHONES:-}
    quiet "test-$1" xcodebuild test-without-building -project apple/Yuanque.xcodeproj -scheme "$1" -configuration Release -destination "$2" -derivedDataPath build/apple -resultBundlePath "build/$1.xcresult" && ok=1 || ok=
    # 测试结果里的截图取出来，名字换回测试里起的
    local all
    all=$(mktemp -d)
    xcrun xcresulttool export attachments --path "build/$1.xcresult" --output-path "$all" > /dev/null || true
    python3 - "$all" "$shots" << 'P' || true
import json, pathlib, re, shutil, sys
box, shots = map(pathlib.Path, sys.argv[1:])
for test in json.loads((box / "manifest.json").read_text()):
    for one in test["attachments"]:
        name = re.sub(r"_\d+_[0-9A-Fa-f-]{36}(?=\.\w+$)", "", one["suggestedHumanReadableName"])
        if name.endswith(".png"): shutil.copy(box / one["exportedFileName"], shots / name)
P
    echo "截图 $(ls "$shots" | wc -l | tr -d ' ') 张"
    grep -E "^配对 |Test Case.*(passed|failed)" "build/test-$1.log" || true
    [ -n "$ok" ]
}

has() { # 哪个 App 里的版本号对不对
    local got
    got=$(plutil -extract CFBundleShortVersionString raw -o - "$1/$2")
    [ "$got" = "$version" ] || { echo "::error::$1 里的版本号是 $got，VERSION 里是 $version"; exit 1; }
}

case $kind in
mac)
    build Mac "generic/platform=macOS"
    app=build/apple/Build/Products/Release/Yuanque.app
    codesign --verify --deep --strict "$app"
    archs=$(lipo -archs "$app/Contents/MacOS/Yuanque")
    [[ $archs == *arm64* && $archs == *x86_64* ]] || { echo "::error::只有 $archs"; exit 1; }
    dmg=$out/yuanque-mac-universal-$version.dmg
    box=$(mktemp -d)
    cp -R "$app" "$box/"
    ln -s /Applications "$box/Applications"
    hdiutil create -quiet -volname 圆缺 -srcfolder "$box" -fs APFS -format ULFO "$dmg"

    # 照用户的做法装一遍：打开 dmg，拖进“应用程序”，再打开
    at=$(mktemp -d)
    hdiutil attach -quiet -nobrowse -mountpoint "$at" "$dmg"
    rm -rf /Applications/Yuanque.app
    cp -R "$at/Yuanque.app" /Applications/
    hdiutil detach -quiet "$at"
    has /Applications/Yuanque.app Contents/Info.plist
    has /Applications/Yuanque.app/Contents/PlugIns/YuanqueWidgets.appex Contents/Info.plist
    open -n /Applications/Yuanque.app --args -sample YES -offline YES
    sleep 8
    pgrep -f /Applications/Yuanque.app/Contents/MacOS/Yuanque > /dev/null || { echo "::error::装好以后打不开"; exit 1; }
    # 一直开着的程序，闲着时不该占 CPU
    idle=$(top -l 2 -s 10 -pid "$(pgrep -f /Applications/Yuanque.app/Contents/MacOS/Yuanque | head -1)" -stats cpu | tail -1 | tr -d ' ')
    echo "开着不动时占 CPU $idle%"
    awk "BEGIN { exit !($idle > 5) }" && { echo "::error::开着不动时占 CPU $idle%"; exit 1; }
    pluginkit -m -i io.github.chenfyuan.yuanque.widget | grep -q yuanque && echo "系统认得小组件" || echo "::warning::系统还没认出小组件"
    pkill -f /Applications/Yuanque.app/Contents/MacOS/Yuanque
    rm -rf /Applications/Yuanque.app
    run Mac "platform=macOS,arch=$(uname -m)"
    ;;
phone)
    # 模拟器头一次开机要好几分钟，编译的时候就让它先开着
    name=$(xcrun simctl list devices available -j | python3 -c 'import json, sys; print([d["udid"] for r, l in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in r for d in l if d["name"].startswith("iPhone") and "Pro" in d["name"] and "Max" not in d["name"]][-1])')
    xcrun simctl boot "$name"
    build Phone "generic/platform=iOS Simulator"
    echo "编译好了，用了 $SECONDS 秒"
    app=build/apple/Build/Products/Release-iphonesimulator/Yuanque.app
    has "$app" Info.plist
    has "$app/PlugIns/YuanquePhoneWidgets.appex" Info.plist
    ditto -c -k --keepParent "$app" "$out/yuanque-ios-simulator-$version.zip"
    xcrun simctl bootstatus "$name" -b > /dev/null
    echo "模拟器开好了，到这里 $SECONDS 秒"
    xcrun simctl status_bar "$name" override --time 9:41 --batteryState charged --batteryLevel 100 --cellularBars 4 || true
    # 配对码十分钟就过期，开始测之前才去要
    [ -z "${YUANQUE_BOX:-}" ] || source apple/Tools/server.sh "$YUANQUE_BOX"
    run Phone "platform=iOS Simulator,id=$name"
    ;;
esac
ls -l "$out"
