#!/bin/sh
# 由“圆缺”生成：存下 Claude Code 给状态栏的用量，再调用你原来的状态栏命令。
# Written by Yuanque: saves the usage Claude Code gives to the status line, then runs your own status line command.
dir=$(cd "$(dirname "$0")" && pwd)
data="$dir/claude-status.json"
input=$(cat)
umask 077
case "$input" in
  *'"rate_limits"'*)
    printf '%s' "$input" > "$data.$$" && mv -f "$data.$$" "$data" && rm -f "$dir/claude-status.seen"
    ;;
  *)
    [ -e "$data" ] || : > "$dir/claude-status.seen"
    ;;
esac
if [ -s "$dir/previous-statusline" ]; then
  run=$(command -v bash || command -v sh)
  printf '%s' "$input" | "$run" "$dir/previous-statusline"
else
  flat=$(printf '%s' "$input" | tr -d ' \n\t')
  left() {
    used=$(printf '%s' "$flat" | sed -n "s/.*\"$1\":{[^}]*\"used_percentage\":\([0-9]*\).*/\1/p")
    [ -n "$used" ] && printf "$2" "$((100 - used))"
  }
  left five_hour '@FIVE@'
  left seven_day '@WEEK@'
fi
exit 0
