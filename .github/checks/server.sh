#!/bin/bash
# 把后端的压缩包解开，真的跑起来，建一个设备，问一声在不在
set -euo pipefail
dir=$(mktemp -d)
unzip -q "$1" -d "$dir"
# 服务文件里写的是 /opt/某某/bin/某某，解开到 /opt 以后就得是这个路径
run=$dir/$(sed -nE 's|^ExecStart=/opt/([^ ]+).*|\1|p' "$dir"/*/deploy/*.service)
[ -x "$run" ] || { find "$dir" -maxdepth 3; echo "::error::服务文件里写的程序在压缩包里找不到：$run"; exit 1; }
export YULIANG_DATA="$dir/data" YULIANG_PORT=18787
token=$("$run" device add check 2>/dev/null)
[ ${#token} -ge 20 ] || { echo "::error::建设备没给令牌"; exit 1; }
"$run" serve > "$dir/log" 2>&1 &
trap 'kill %1 2>/dev/null || true' EXIT
for _ in $(seq 30); do
  if [ "$(curl -fsS http://127.0.0.1:18787/healthz 2>/dev/null)" = ok ]; then echo "后端跑起来了"; exit 0; fi
  sleep 1
done
cat "$dir/log"
echo "::error::30 秒了后端还没应声"
exit 1
