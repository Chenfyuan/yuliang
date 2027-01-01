#!/bin/bash
# 把后端的压缩包解开，真的跑起来，用配对码连上一台电脑和一部手机，推一条再拿回来
set -euo pipefail
dir=$(mktemp -d)
unzip -q "$1" -d "$dir"
# 服务文件里写的是 /opt/某某/bin/某某，解开到 /opt 以后就得是这个路径
run=$dir/$(sed -nE 's|^ExecStart=/opt/([^ ]+).*|\1|p' "$dir"/*/deploy/*.service)
[ -x "$run" ] || { find "$dir" -maxdepth 3; echo "::error::服务文件里写的程序在压缩包里找不到：$run"; exit 1; }
export YUANQUE_DATA="$dir/data" YUANQUE_PORT=18787
at=http://127.0.0.1:18787
# 要一个码，换成令牌
join() {
  local code; code=$("$run" pair "$1" 2>/dev/null)
  curl -fsS "$at/v2/pair/claim" -H 'Content-Type: application/json' -d "{\"code\":\"$code\",\"name\":\"$1\",\"os\":\"linux\"}" | jq -er .token
}
# 很多服务器没设语言环境，中文名字也得读对
LC_ALL=C YUANQUE_NAME=家里的服务器 "$run" serve > "$dir/log" 2>&1 &
trap 'kill %1 2>/dev/null || true' EXIT
for _ in $(seq 30); do
  if [ "$(curl -fsS "$at/healthz" 2>/dev/null)" = ok ]; then
    echo "后端跑起来了"
    computer=$(join computer) phone=$(join phone)
    now=$(date -u +%FT%TZ)
    curl -fsS "$at/v2/push" -H "Authorization: Bearer $computer" -H 'Content-Type: application/json' \
      -d "{\"device\":{\"name\":\"电脑\",\"os\":\"linux\"},\"accounts\":[{\"id\":\"k3v9x1a7mq\",\"provider\":\"CODEX\"}],\"readings\":[{\"account\":\"k3v9x1a7mq\",\"window\":\"WEEK\",\"observedAt\":\"$now\",\"source\":\"OFFICIAL_API\",\"usedPercent\":36}]}"
    got=$(curl -fsS "$at/v2/state" -H "Authorization: Bearer $phone" | jq -r '"\(.name) \(.accounts[0].from) \(.readings[0].usedPercent)"')
    [ "$got" = "家里的服务器 电脑 36" ] || { echo "::error::手机拿到的不对：$got"; exit 1; }
    "$run" list
    [ "$("$run" remove 2)" = 断开了 ] || { echo "::error::断不开手机"; exit 1; }
    [ "$(curl -s -o /dev/null -w '%{http_code}' "$at/v2/state" -H "Authorization: Bearer $phone")" = 401 ] || { echo "::error::断开以后还能看"; exit 1; }
    echo "配对、推送、拿数据、断开都正常"
    exit 0
  fi
  sleep 1
done
cat "$dir/log"
echo "::error::30 秒了后端还没应声"
exit 1
