#!/bin/bash
# 编译并打包。apple/Tools/build.sh mac 打出通用的 .dmg，phone 打出模拟器用的 .zip，都放在 dist/
set -euo pipefail
cd "$(dirname "$0")/../.."
version=$(tr -d '[:space:]' < VERSION)
IFS=. read -r major minor patch <<< "$version"
number=$((major * 10000 + minor * 100 + patch))
mkdir -p dist build

compile() { # 方案 目的地 其他设置…
    local scheme=$1 where=$2
    shift 2
    # 日志很长，平时只看出错的地方
    if ! xcodebuild -project apple/Yuanque.xcodeproj -scheme "$scheme" -configuration Release -destination "$where" -derivedDataPath build/apple \
        MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$number" "$@" build > "build/$scheme.log" 2>&1; then
        grep -E "(error|warning):|\\*\\* BUILD" "build/$scheme.log" | sort -u | head -200
        exit 1
    fi
    grep -E "/apple/.*warning:" "build/$scheme.log" | sort -u || true
}

case $1 in
mac)
    compile Mac "generic/platform=macOS" ARCHS="arm64 x86_64" ONLY_ACTIVE_ARCH=NO
    app=build/apple/Build/Products/Release/Yuanque.app
    codesign --verify --deep --strict "$app"
    lipo -archs "$app/Contents/MacOS/Yuanque"
    ;;
phone)
    compile Phone "generic/platform=iOS Simulator" ARCHS="arm64 x86_64" ONLY_ACTIVE_ARCH=NO
    ;;
esac
