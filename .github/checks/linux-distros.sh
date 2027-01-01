#!/bin/bash
# 安装说明里写着支持的别的发行版，在容器里各装一遍、打开一遍
# 用法：linux-distros.sh 包.deb 包.jar 版本号
set -uo pipefail
deb=$1 jar=$2 version=$3
mkdir -p shots
declare -A running
start() { # 镜像 deb jar
  local on=${1//:/-}
  docker run --rm -v "$PWD:/work" -w /work "$1" bash .github/checks/linux.sh "$2" "$3" "$version" "$on" > "shots/$on.txt" 2>&1 &
  running[$on]=$!
}
start ubuntu:22.04 "$deb" -
start debian:12 "$deb" -
start debian:13 "$deb" -
start fedora:latest - "$jar"
failed=0
for on in "${!running[@]}"; do
  wait "${running[$on]}" || failed=1
  tail -5 "shots/$on.txt"
done
exit $failed
