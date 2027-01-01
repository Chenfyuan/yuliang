#!/bin/bash
# 跑起一个真的后端给测试用：里面有一台电脑报上来的“Claude Code · 公司”，再给 Mac 和手机各要几个配对码。
# 用法：source apple/Tools/server.sh 解开的文件夹。之后有 YUANQUE_SERVER、YUANQUE_CODE（电脑用）和 YUANQUE_PHONES（几组“地址 码”）。
run=$(cd "$1" && pwd)/bin/yuanque-server
export YUANQUE_DATA=$(mktemp -d) YUANQUE_HOST=0.0.0.0 YUANQUE_NAME="Test server" JAVA_HOME=${JAVA_HOME_21_arm64:-${JAVA_HOME_21_X64:-${JAVA_HOME:-}}}
# 上一步留下的那个先停掉
pkill -f yuliang.server.MainKt && sleep 1 || true
"$run" serve > "$YUANQUE_DATA/log" 2>&1 &
for _ in $(seq 40); do [ "$(curl -fsS http://127.0.0.1:8787/healthz 2> /dev/null)" = ok ] && break; sleep 0.5; done
curl -fsS http://127.0.0.1:8787/healthz > /dev/null || { cat "$YUANQUE_DATA/log"; exit 1; }
export YUANQUE_SERVER=http://127.0.0.1:8787
YUANQUE_CODE=$("$run" pair computer 2> /dev/null); export YUANQUE_CODE
token=$(curl -fsS $YUANQUE_SERVER/v2/pair/claim -H 'Content-Type: application/json' -d "{\"code\":\"$("$run" pair computer 2> /dev/null)\",\"name\":\"书房电脑\",\"os\":\"windows\"}" | python3 -c 'import json, sys; print(json.load(sys.stdin)["token"])')
python3 - <<'P' | curl -fsS $YUANQUE_SERVER/v2/push -H "Authorization: Bearer $token" -H 'Content-Type: application/json' -d @- > /dev/null
import datetime, json
now = datetime.datetime.now(datetime.timezone.utc)
at = lambda minutes: (now + datetime.timedelta(minutes=minutes)).strftime("%Y-%m-%dT%H:%M:%SZ")
row = lambda ago, used: {"account": "k3v9x1a7mq", "window": "FIVE_HOUR", "observedAt": at(-ago), "source": "OFFICIAL_API", "usedPercent": used, "resetsAt": at(85)}
print(json.dumps({"device": {"name": "书房电脑", "os": "windows"}, "accounts": [{"id": "k3v9x1a7mq", "provider": "CLAUDE_CODE", "name": "公司", "plan": "Max"}], "readings": [row(40, 55), row(20, 66), row(1, 78)]}))
P
YUANQUE_PHONES=
ip=$(ipconfig getifaddr en0 2> /dev/null || ipconfig getifaddr en1 2> /dev/null || true)
# 手机连电脑会用到的几种地址：本机、局域网的 IP、.local 名字，都是没有证书的 http
for host in 127.0.0.1 $ip "$(scutil --get LocalHostName 2> /dev/null).local"; do
    [ "$host" = .local ] || YUANQUE_PHONES="$YUANQUE_PHONES${YUANQUE_PHONES:+,}http://$host:8787 $("$run" pair phone 2> /dev/null)"
done
export YUANQUE_PHONES
