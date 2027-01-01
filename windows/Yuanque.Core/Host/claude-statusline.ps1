# 由“圆缺”生成：存下 Claude Code 给状态栏的用量，再调用你原来的状态栏命令。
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
  Remove-Item -Force -ErrorAction SilentlyContinue (Join-Path $dir 'claude-status.seen')
} elseif (-not (Test-Path (Join-Path $dir 'claude-status.json'))) {
  [IO.File]::WriteAllText((Join-Path $dir 'claude-status.seen'), '')
}
# 输入一个字节不差地转过去，输出直接交给 Claude Code，不经过 PowerShell 转手，颜色和中文都不会变
function Invoke-Previous($program, $arguments) {
  $info = New-Object Diagnostics.ProcessStartInfo $program, $arguments
  $info.UseShellExecute = $false
  $info.RedirectStandardInput = $true
  $process = [Diagnostics.Process]::Start($info)
  $bytes = $utf8.GetBytes($text)
  try { $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length); $process.StandardInput.Close() } catch { }
  $process.WaitForExit()
}
$previous = Join-Path $dir 'previous-statusline'
if (Test-Path $previous) {
  # 和 Claude Code 自己一样：有 Git Bash 就用它执行，没有才用 PowerShell
  $bash = $env:CLAUDE_CODE_GIT_BASH_PATH
  if (-not $bash) {
    $places = @("$env:ProgramFiles\Git", "$env:LOCALAPPDATA\Programs\Git", "${env:ProgramFiles(x86)}\Git")
    $up = (Get-Command git.exe -ErrorAction SilentlyContinue | Select-Object -First 1).Source
    while ($up) { $up = Split-Path -Parent $up; if ($up) { $places += $up } }
    $bash = $places | ForEach-Object { "$_\bin\bash.exe" } | Where-Object { Test-Path $_ } | Select-Object -First 1
  }
  if ($bash -and (Test-Path $bash)) { Invoke-Previous $bash ('"' + ($previous -replace '\\', '/') + '"') }
  else {
    # 命令里可能有引号，编码后再传才不会被拆坏
    $command = "`$ProgressPreference = 'SilentlyContinue'`n" + [IO.File]::ReadAllText($previous, $utf8)
    Invoke-Previous 'powershell' ('-NoProfile -EncodedCommand ' + [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($command)))
  }
} else {
  $limits = ($text | ConvertFrom-Json).rate_limits
  $parts = @()
  if ($limits.five_hour) { $parts += "5 小时剩 $([math]::Floor(100 - $limits.five_hour.used_percentage))%" }
  if ($limits.seven_day) { $parts += "每周剩 $([math]::Floor(100 - $limits.seven_day.used_percentage))%" }
  $parts -join '  '
}
exit 0
