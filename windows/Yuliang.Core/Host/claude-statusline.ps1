# 由“余量”生成：存下 Claude Code 给状态栏的用量，再调用你原来的状态栏命令。
$utf8 = New-Object System.Text.UTF8Encoding $false
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
$text = [Console]::In.ReadToEnd()
if ($text.Contains('"rate_limits"')) {
  $tmp = Join-Path $dir "claude-status.json.$PID"
  [IO.File]::WriteAllText($tmp, $text, $utf8)
  Move-Item -Force $tmp (Join-Path $dir 'claude-status.json')
}
$previous = Join-Path $dir 'previous-statusline'
if (Test-Path $previous) {
  $git = (Get-Command git -ErrorAction SilentlyContinue).Source
  $bash = if ($git) { Join-Path (Split-Path -Parent (Split-Path -Parent $git)) 'bin\bash.exe' }
  if ($bash -and (Test-Path $bash)) { $text | & $bash ($previous -replace '\\', '/') }
  else { $text | powershell -NoProfile -Command ([IO.File]::ReadAllText($previous, $utf8)) }
} else {
  $limits = ($text | ConvertFrom-Json).rate_limits
  $parts = @()
  if ($limits.five_hour) { $parts += "5 小时剩 $([math]::Floor(100 - $limits.five_hour.used_percentage))%" }
  if ($limits.seven_day) { $parts += "每周剩 $([math]::Floor(100 - $limits.seven_day.used_percentage))%" }
  $parts -join '  '
}
exit 0
