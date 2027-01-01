#!/bin/bash
# 装上 deb，核对版本号，在虚拟屏幕上打开、截图，再卸掉；jar 也打开一次。
# 用法：linux.sh 包.deb 包.jar 版本号 [系统名]，不想试哪个就写 -
# 在容器里也能跑，用来看别的发行版装不装得上，见 linux-distros.sh
set -euo pipefail
deb=$1 jar=$2 version=$3 on=${4:-here}
mkdir -p shots
failed=0
[ "$(id -u)" = 0 ] && root=() || root=(sudo)
log=shots/install-$on.log
install() {
  if command -v apt-get > /dev/null; then
    "${root[@]}" apt-get update -qq && "${root[@]}" env DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "$@"
  else
    "${root[@]}" dnf install -y -q "$@"
  fi >> "$log" 2>&1 || { tail -30 "$log"; echo "::error::$on：装不上 $*"; exit 1; }
}

if command -v apt-get > /dev/null; then install xvfb xdotool imagemagick procps; else install xorg-x11-server-Xvfb xdotool ImageMagick procps-ng java-latest-openjdk; fi
export HOME; HOME=$(mktemp -d)
export YUANQUE_SAMPLE=1 DISPLAY=:99
# “同步到手机”先设成打开，顺便看手机连不连得上
mkdir -p "$HOME/.yuanque"
echo '{"phones": true, "language": "SYSTEM", "welcomed": true}' > "$HOME/.yuanque/config.json"
Xvfb :99 -screen 0 1400x1000x24 > /dev/null 2>&1 &
screen=$!
trap 'kill $screen 2>/dev/null || true' EXIT
sleep 2

answers() (
  exec 3<> /dev/tcp/127.0.0.1/8787
  printf 'GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n' >&3
  timeout 10 grep -q ok <&3
)

# 名字 命令…：打开后要在 40 秒内出现窗口，再等几秒还活着才算数
open() {
  local shot=$1-$on; shift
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
        answers || { cat "shots/$shot.log"; echo "::error::$shot 打开了“同步到手机”，手机却连不上"; return 1; }
        kill $pid; wait $pid 2>/dev/null || true
        return 0
      fi
    done
    sleep 1
  done
  import -window root "shots/$shot.png"; cat "shots/$shot.log"
  echo "::error::$shot 40 秒了还没有窗口"; return 1
}

if [ "$deb" != - ]; then
  deb=$(realpath "$deb")
  name=$(dpkg-deb -f "$deb" Package)
  has=$(dpkg-deb -f "$deb" Version)
  # 版本号不对先记下，后面照样查完，一次看到全部问题
  [[ "$has" == "$version" || "$has" == "$version-"* ]] || { echo "::error::deb 里的版本号是 $has，VERSION 里是 $version"; failed=1; }
  install "$deb"
  bin=$(dpkg -L "$name" | grep -E '/bin/[^/]+$' | head -1)
  open deb "$bin"
  "${root[@]}" apt-get remove -y -qq "$name" > /dev/null
  [ ! -e "$bin" ] || { echo "::error::卸载后 $bin 还在"; exit 1; }
fi
if [ "$jar" != - ]; then open jar java -jar "$(realpath "$jar")"; fi
echo "$on：装上、打开、卸掉都正常"
exit $failed
