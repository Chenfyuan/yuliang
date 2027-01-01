#!/bin/bash
# 装上 deb，核对版本号，在虚拟屏幕上打开、截图，再卸掉；jar 也打开一次
# 用法：linux.sh 包.deb 包.jar 版本号
set -euo pipefail
deb=$(realpath "$1") jar=$(realpath "$2") version=$3
mkdir -p shots
name=$(dpkg-deb -f "$deb" Package)
has=$(dpkg-deb -f "$deb" Version)
# 版本号不对先记下，后面照样查完，一次看到全部问题
failed=0
[[ "$has" == "$version" || "$has" == "$version-"* ]] || { echo "::error::deb 里的版本号是 $has，VERSION 里是 $version"; failed=1; }

sudo apt-get update -qq
# GitHub 的机器没有桌面，也就没有放菜单的文件夹，安装脚本登记图标时会出错；有桌面的系统本来就有
sudo mkdir -p /usr/share/desktop-directories
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "$deb" xvfb xdotool imagemagick fonts-noto-cjk > install.log 2>&1 \
  || { tail -30 install.log; echo "::error::deb 装不上"; exit 1; }
export HOME; HOME=$(mktemp -d)
export YULIANG_SAMPLE=1 DISPLAY=:99
Xvfb :99 -screen 0 1400x1000x24 > /dev/null 2>&1 &
trap 'kill $(jobs -p) 2>/dev/null || true' EXIT
sleep 2

# 名字 命令…：打开后要在 40 秒内出现窗口，再等几秒还活着才算数
open() {
  local shot=$1; shift
  "$@" > "shots/$shot.log" 2>&1 &
  local pid=$!
  for _ in $(seq 40); do
    kill -0 $pid 2>/dev/null || { cat "shots/$shot.log"; echo "::error::$shot 一打开就退出了"; return 1; }
    # 托盘之类的小窗口不算
    for w in $(xdotool search --onlyvisible --name '.+' 2>/dev/null); do
      eval "$(xdotool getwindowgeometry --shell "$w" 2>/dev/null)"
      if [ "${WIDTH:-0}" -ge 300 ] && [ "${HEIGHT:-0}" -ge 300 ]; then
        sleep 5
        kill -0 $pid || { cat "shots/$shot.log"; echo "::error::$shot 打开几秒后退出了"; return 1; }
        echo "$shot：窗口“$(xdotool getwindowname "$w")”，${WIDTH}x${HEIGHT}"
        import -window root "shots/$shot.png"
        kill $pid; wait $pid 2>/dev/null || true
        return 0
      fi
    done
    sleep 1
  done
  import -window root "shots/$shot.png"; cat "shots/$shot.log"
  echo "::error::$shot 40 秒了还没有窗口"; return 1
}

bin=$(dpkg -L "$name" | grep -E '/bin/[^/]+$' | head -1)
open deb "$bin"
open jar java -jar "$jar"

sudo apt-get remove -y -qq "$name" > /dev/null
[ ! -e "$bin" ] || { echo "::error::卸载后 $bin 还在"; exit 1; }
echo "装上、打开、卸掉都正常"
exit $failed
