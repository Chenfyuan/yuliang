#!/bin/bash
# 在安卓模拟器里装上 APK，核对版本号，打开，截图，看有没有崩溃
# 用法：android.sh 包.apk 版本号
set -euo pipefail
apk=$1 version=$2
sdk=$ANDROID_HOME
export PATH="$sdk/platform-tools:$sdk/emulator:$sdk/cmdline-tools/latest/bin:$PATH"
mkdir -p shots

has=$("$(find "$sdk/build-tools" -name aapt2 | sort -V | tail -1)" dump badging "$apk" | grep -m1 ^package:)
package=$(sed -E "s/.*[^a-z]name='([^']+)'.*/\1/" <<< "$has")
echo "$has"
# 版本号不对先记下，后面照样查完，一次看到全部问题
failed=0
grep -q "versionName='$version'" <<< "$has" || { echo "::error::APK 里的版本号和 VERSION（$version）不一样"; failed=1; }

# GitHub 的机器有 KVM，只是默认不让普通用户用
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules > /dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm

image="system-images;android-35;google_apis;x86_64"
yes 2>/dev/null | sdkmanager --install emulator platform-tools "$image" > /dev/null || true
echo no | avdmanager create avd -n check -k "$image" -d pixel_7 --force > /dev/null
emulator -avd check -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > shots/emulator.log 2>&1 &
trap 'adb emu kill > /dev/null 2>&1 || true' EXIT
timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done' \
  || { tail -20 shots/emulator.log; echo "::error::模拟器没起来"; exit 1; }

adb install "$apk"
adb logcat -c
activity=$(adb shell cmd package resolve-activity --brief "$package" | tail -1 | tr -d '\r')
adb shell am start -W -n "$activity"
sleep 12
adb exec-out screencap -p > shots/home.png
if adb logcat -d -b crash | grep -q "$package"; then
  adb logcat -d -b crash; echo "::error::一打开就崩溃了"; exit 1
fi
[ -n "$(adb shell pidof "$package")" ] || { adb logcat -d | tail -80; echo "::error::打开后程序不在了"; exit 1; }
adb uninstall "$package"
echo "装上、打开都正常：$package"
exit $failed
