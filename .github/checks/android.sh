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
# 偶尔会下载到坏包，最多试三次。成没成看 package.xml，它是装完最后才写的
for n in 1 2 3; do
  yes 2>/dev/null | sdkmanager --install emulator platform-tools "$image" > "shots/sdk-$n.log" 2>&1 || true
  [ -f "$sdk/emulator/package.xml" ] && [ -f "$sdk/${image//;//}/package.xml" ] && break
  # 只留有用的话，进度条不要
  tr '\r' '\n' < "shots/sdk-$n.log" | grep -vE '^ *$|^ *\[' | tail -15 || true
  [ "$n" -lt 3 ] || { echo "::error::模拟器下载了三次都没装上，原因在上面。多半是下载源的问题，过一会儿再重跑"; exit 1; }
  echo "::warning::模拟器第 $n 次没装上，清掉下载到一半的，再试一次"
  rm -rf "${sdk:?}/.temp" "${sdk:?}/.downloadIntermediates"
  sleep $((n * 10))
done
# 两个工具默认的存放位置不一定一样，写死一个
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd -n check -k "$image" -d pixel_7 --force
emulator -avd check -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > shots/emulator.log 2>&1 &
trap 'adb emu kill > /dev/null 2>&1 || true' EXIT
for n in $(seq 150); do
  kill -0 $! 2>/dev/null || { cat shots/emulator.log; echo "::error::模拟器一开就退出了"; exit 1; }
  [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  [ "$n" -lt 150 ] || { tail -30 shots/emulator.log; echo "::error::五分钟了模拟器还没起来"; exit 1; }
  sleep 2
done
echo "模拟器起来了"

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
