# 在真的 Windows 上把圆缺跑一遍：界面、托盘、通知、单实例、退出，每一步截图。
# 数据来自临时目录和两个假命令，不碰这台电脑上真的 Claude Code、Codex 和 Kiro。
param([Parameter(Mandatory)][string]$Exe, [string]$Shots = 'shots')
$ErrorActionPreference = 'Stop'
$PSStyle.OutputRendering = 'PlainText'
Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes, System.Drawing, System.Windows.Forms
Add-Type @'
using System; using System.Runtime.InteropServices; using System.Text;
public static class W {
  [StructLayout(LayoutKind.Sequential)] public struct R { public int L, T, Rt, B; }
  [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)] public struct DM { [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string n; public short v, dv, size, extra; public int fields, x, y, o, fo; public short c, d, yr, tt, co; [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string f; public short lp; public int bpp, w, h, fl, fr, a, b2, c2, d2, e2, f2, g2, h2; }
  [DllImport("user32", CharSet = CharSet.Unicode)] public static extern IntPtr FindWindowW(string c, string t);
  [DllImport("user32")] public static extern bool PostMessageW(IntPtr h, uint m, IntPtr w, IntPtr l);
  [DllImport("user32")] public static extern bool SetWindowPos(IntPtr h, IntPtr a, int x, int y, int w, int ht, uint f);
  [DllImport("user32")] public static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32")] public static extern bool GetWindowRect(IntPtr h, out R r);
  [DllImport("user32")] public static extern bool PrintWindow(IntPtr h, IntPtr dc, uint f);
  [DllImport("dwmapi")] public static extern int DwmGetWindowAttribute(IntPtr h, int a, out R r, int s);
  [DllImport("user32", CharSet = CharSet.Unicode)] public static extern bool EnumDisplaySettingsW(string d, int m, ref DM dm);
  [DllImport("user32", CharSet = CharSet.Unicode)] public static extern int ChangeDisplaySettingsW(ref DM dm, int f);
  [DllImport("user32")] public static extern bool SetProcessDPIAware();
  [DllImport("user32")] public static extern IntPtr SetThreadDpiAwarenessContext(IntPtr c);
  [DllImport("user32")] public static extern uint GetDpiForWindow(IntPtr h);
  [DllImport("user32")] public static extern uint GetDpiForSystem();
  [DllImport("user32")] static extern int GetDisplayConfigBufferSizes(uint f, out uint p, out uint m);
  [DllImport("user32")] static extern int QueryDisplayConfig(uint f, ref uint p, byte[] paths, ref uint m, byte[] modes, IntPtr t);
  [DllImport("user32")] static extern int DisplayConfigGetDeviceInfo(byte[] b);
  [DllImport("user32")] static extern int DisplayConfigSetDeviceInfo(byte[] b);
  static readonly int[] Scales = { 100, 125, 150, 175, 200, 225, 250, 300, 350, 400, 450, 500 };
  // 和“设置 > 屏幕 > 缩放”做的是同一件事
  public static string Scale(int percent) {
    uint p, m; GetDisplayConfigBufferSizes(2, out p, out m);
    var paths = new byte[72 * p]; var modes = new byte[64 * m];
    int r = QueryDisplayConfig(2, ref p, paths, ref m, modes, IntPtr.Zero); if (r != 0 || p == 0) return "查不到屏幕 " + r;
    var get = new byte[32]; BitConverter.GetBytes(-3).CopyTo(get, 0); BitConverter.GetBytes(32).CopyTo(get, 4); Array.Copy(paths, 0, get, 8, 12);
    r = DisplayConfigGetDeviceInfo(get); if (r != 0) return "查不到缩放 " + r;
    int min = BitConverter.ToInt32(get, 20), max = BitConverter.ToInt32(get, 28), want = Array.IndexOf(Scales, percent) + min;
    if (want > max) return "最大只到 " + Scales[max - min];
    var set = new byte[24]; BitConverter.GetBytes(-4).CopyTo(set, 0); BitConverter.GetBytes(24).CopyTo(set, 4); Array.Copy(paths, 0, set, 8, 12); BitConverter.GetBytes(want).CopyTo(set, 20);
    r = DisplayConfigSetDeviceInfo(set); return r == 0 ? "" : "改不了 " + r;
  }
  public static int Resize(int w, int h) { var m = new DM(); m.size = (short)Marshal.SizeOf(typeof(DM)); EnumDisplaySettingsW(null, -1, ref m); m.w = w; m.h = h; m.fields = 0x180000; return ChangeDisplaySettingsW(ref m, 0); }
}
'@
# 示例固定在 19:10：下一个刻度 20:00 离“现在”50 分钟，宽窗口写得下，窄窗口会和“现在”挤在一起
$env:YUANQUE_CLOCK = '19:10'
# 第一次让手机连时 Windows 会弹窗问，检查的时候先放行
New-NetFirewallRule -DisplayName 'Yuanque check' -Direction Inbound -Program (Resolve-Path $Exe).Path -Action Allow -ErrorAction Ignore | Out-Null
[void][W]::SetProcessDPIAware(); [void][W]::SetThreadDpiAwarenessContext(-4)
"分辨率调整：$([W]::Resize(1920, 1080))，现在 $([System.Windows.Forms.Screen]::PrimaryScreen.Bounds)"
$Shots = (New-Item -ItemType Directory -Force $Shots).FullName
$Exe = (Resolve-Path $Exe).Path
# 出错时把程序自己记的错误和系统记的崩溃都打出来
trap {
  $Problems
  "出错的地方：$($_.InvocationInfo.ScriptLineNumber) 行，$($_.Exception.Message)"
  if ($app) { $app.Refresh(); "程序$(if ($app.HasExited) { "已经退出，退出码 0x{0:X8}" -f $app.ExitCode } else { '还在运行' })" }
  if ($app -and -not $app.HasExited -and ($w = Main-Window)) { "界面上的字：$(Show-Texts $w)" }
  Get-Content "$data\last-error.txt" -ErrorAction Ignore
  Get-WinEvent -FilterHashtable @{ LogName = 'Application'; ProviderName = 'Application Error', '.NET Runtime'; StartTime = (Get-Date).AddMinutes(-10) } -MaxEvents 4 -ErrorAction Ignore | ForEach-Object { $_.Message }
  exit 1
}

function Wait-For([scriptblock]$Test, [string]$What, [int]$Seconds = 40) {
  $end = (Get-Date).AddSeconds($Seconds)
  while ((Get-Date) -lt $end) { $r = & $Test; if ($r) { return $r }; Start-Sleep -Milliseconds 200 }
  Save-Screen 'failed'
  throw "等不到：$What"
}
function Save-Area([int]$x, [int]$y, [int]$w, [int]$h, [string]$Name) {
  $bmp = [System.Drawing.Bitmap]::new($w, $h)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen($x, $y, 0, 0, $bmp.Size)
  $bmp.Save("$Shots\$Name.png"); $g.Dispose(); $bmp.Dispose()
}
function Save-Screen([string]$Name) { $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds; Save-Area 0 0 $b.Width $b.Height $Name }
# 让窗口自己画一张，别的窗口挡着也没关系。Windows 11 那台机器截屏幕截不到 WinUI 的窗口，只能这样
function Print-Window([IntPtr]$h, [string]$Name) {
  $all = [W+R]::new(); [void][W]::GetWindowRect($h, [ref]$all)
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  $bmp = [System.Drawing.Bitmap]::new($all.Rt - $all.L, $all.B - $all.T); $g = [System.Drawing.Graphics]::FromImage($bmp); $dc = $g.GetHdc()
  [void][W]::PrintWindow($h, $dc, 2); $g.ReleaseHdc($dc)
  $part = $bmp.Clone([System.Drawing.Rectangle]::new($r.L - $all.L, $r.T - $all.T, $r.Rt - $r.L, $r.B - $r.T), $bmp.PixelFormat)
  $part.Save("$Shots\$Name.png"); $part.Dispose(); $g.Dispose(); $bmp.Dispose()
}
function Save-Window([IntPtr]$h, [string]$Name, [int]$Around = 0) {
  Start-Sleep -Milliseconds 900
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  Save-Area ($r.L - $Around) ($r.T - $Around) ($r.Rt - $r.L + 2 * $Around) ($r.B - $r.T + 2 * $Around) $Name
  "$Name：$($r.Rt - $r.L) x $($r.B - $r.T)"
}
$Title = '圆缺'
function Main-Window { $h = [W]::FindWindowW('WinUIDesktopWin32WindowClass', $Title); if ($h -ne 0 -and [W]::IsWindowVisible($h)) { $h } }
function Find-Element([IntPtr]$h, [string]$Name, $Type) {
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $c = [System.Windows.Automation.AndCondition]::new(
    [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::NameProperty, $Name),
    [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::ControlTypeProperty, $Type))
  $root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $c)
}
$Types = [System.Windows.Automation.ControlType]
function Select-Page([IntPtr]$h, [string]$Name) {
  $item = Wait-For { Find-Element $h $Name $Types::ListItem } "导航里的 $Name"
  $item.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
}
# 导航里的账户，名字后面跟着会变的数字
function Select-Account([IntPtr]$h, [string]$Name) {
  $item = Wait-For {
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
    $c = [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::ControlTypeProperty, $Types::ListItem)
    $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $c) | Where-Object { $_.Current.Name -match "^$Name(，|, |$)" } | Select-Object -First 1
  } "导航里的账户 $Name"
  $item.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
  Start-Sleep -Milliseconds 700
}
# 窄窗口里导航收起来了，先点菜单按钮
function Select-Page-Narrow([IntPtr]$h, [string]$Name) {
  Press $h ($Title -eq '圆缺' ? '切换导航' : 'Toggle Navigation')
  Select-Page $h $Name
  Start-Sleep -Milliseconds 500
}
function Press([IntPtr]$h, [string]$Name) {
  $b = Wait-For { Find-Element $h $Name $Types::Button } "按钮 $Name"
  $b.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
}
function Show-Texts([IntPtr]$h) {
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $c = [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::ControlTypeProperty, $Types::Text)
  ($root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $c) | ForEach-Object { $_.Current.Name } | Where-Object { $_.Trim() }) -join ' | '
}

# 布局上的问题先记着，全部跑完再一起报
$Problems = [System.Collections.Generic.List[string]]::new()
function Bad([string]$What) { $script:Problems.Add($What); "!! $What" }

# 把界面上每样东西的位置列出来，并检查：文字没有互相压住，没有超出窗口，按钮够大好点
function Test-Layout([IntPtr]$h, [string]$Name) {
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $all = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)
  $items = foreach ($e in $all) {
    $c = $e.Current; $b = $c.BoundingRectangle
    if ($b.IsEmpty -or $c.IsOffscreen -or $b.Width -le 0) { continue }
    # 鼠标正好停在按钮上时冒出来的提示，不算布局
    if ($b.Y -lt $r.T -or $c.Name -in '刷新 (F5)', 'Refresh (F5)') { continue }
    [pscustomobject]@{ Type = $c.ControlType.ProgrammaticName -replace 'ControlType.', ''; Name = $c.Name; X = [int]($b.X - $r.L); Y = [int]($b.Y - $r.T); W = [int]$b.Width; H = [int]$b.Height; Focus = $c.IsKeyboardFocusable }
  }
  "== 布局：$Name（$($r.Rt - $r.L) x $($r.B - $r.T)）"
  $items | Where-Object Type -in Text, Button, ListItem, ProgressBar, ComboBox, Edit, Image | ForEach-Object { "{0,-12}{1,5},{2,-5}{3,4}x{4,-4}{5}" -f $_.Type, $_.X, $_.Y, $_.W, $_.H, ($_.Name -replace '\s+', ' ') }
  $texts = @($items | Where-Object { $_.Type -eq 'Text' -and $_.Name.Trim() })
  for ($i = 0; $i -lt $texts.Count; $i++) {
    $a = $texts[$i]
    if ($a.X -lt 0 -or $a.X + $a.W -gt ($r.Rt - $r.L)) { Bad "$Name：文字超出窗口：$($a.Name)" }
    for ($j = $i + 1; $j -lt $texts.Count; $j++) {
      $b = $texts[$j]
      $w = [Math]::Min($a.X + $a.W, $b.X + $b.W) - [Math]::Max($a.X, $b.X); $t = [Math]::Min($a.Y + $a.H, $b.Y + $b.H) - [Math]::Max($a.Y, $b.Y)
      if ($w -gt 2 -and $t -gt 2) { Bad "$Name：文字压在一起：$($a.Name) / $($b.Name)" }
    }
  }
  foreach ($a in $items | Where-Object Type -eq 'Button') {
    foreach ($b in $texts) {
      $w = [Math]::Min($a.X + $a.W, $b.X + $b.W) - [Math]::Max($a.X, $b.X); $t = [Math]::Min($a.Y + $a.H, $b.Y + $b.H) - [Math]::Max($a.Y, $b.Y)
      $inside = $b.X -ge $a.X -and $b.Y -ge $a.Y -and $b.X + $b.W -le $a.X + $a.W -and $b.Y + $b.H -le $a.Y + $a.H
      if ($w -gt 2 -and $t -gt 2 -and -not $inside) { Bad "$Name：按钮压着文字：$($a.Name) / $($b.Name)" }
    }
  }
  $unnamed = @($items | Where-Object { $_.Focus -and -not $_.Name.Trim() -and $_.Type -notin 'Pane', 'Window', 'Custom', 'Group', 'ScrollBar' })
  if ($unnamed) { Bad "$Name：有 $($unnamed.Count) 个能操作的控件没有名字，读屏软件念不出来：$($unnamed[0].Type) $($unnamed[0].X),$($unnamed[0].Y)" }
}
# 看某一点的颜色，用来确认进度条的颜色和深浅色真的换了
function Get-Pixel([IntPtr]$h, [int]$x, [int]$y) {
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  $bmp = [System.Drawing.Bitmap]::new(1, 1); $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen($r.L + $x, $r.T + $y, 0, 0, $bmp.Size); $p = $bmp.GetPixel(0, 0); $g.Dispose(); $bmp.Dispose()
  '#{0:X2}{1:X2}{2:X2}' -f $p.R, $p.G, $p.B
}
function Show-Bars([IntPtr]$h) {
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $c = [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::ControlTypeProperty, $Types::ProgressBar)
  foreach ($e in $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $c)) {
    $b = $e.Current.BoundingRectangle
    if ($b.IsEmpty -or $e.Current.IsOffscreen) { continue }
    $y = [int]($b.Y - $r.T + $b.Height / 2)
    "进度条 {0}：左端 {1}，右端 {2}，卡片底色 {3}" -f $e.Current.Name, (Get-Pixel $h ([int]($b.X - $r.L) + 4) $y), (Get-Pixel $h ([int]($b.X - $r.L + $b.Width) - 4) $y), (Get-Pixel $h ([int]($b.X - $r.L) - 6) $y)
  }
}

# 找一段文字的左边缘
function Left-Of([IntPtr]$h, [string]$Name) {
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $c = [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::ControlTypeProperty, $Types::Text)
  $e = $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $c) | Where-Object { $_.Current.Name -like $Name } | Select-Object -First 1
  if (-not $e) { throw "没有这段文字：$Name" }
  [int]($e.Current.BoundingRectangle.X - $r.L)
}
# 标题和卡片的左边要对齐，宽窗口两边要留够空
function Test-Edges([IntPtr]$h, [string]$Title, [string]$InCard, [int]$Indent = 17) {
  $a = Left-Of $h $Title; $b = (Left-Of $h $InCard) - $Indent
  "左边缘：标题 $a，卡片 $b"
  if ([Math]::Abs($a - $b) -gt 1) { Bad "标题和卡片没对齐：$a / $b" }
  if ($a -lt 80) { Bad "页面边距没生效：$a" }
}

# 装成官方终端版的 Claude Code，照官方文档的格式回答 /usage。登录没登录看同目录的 login.txt，
# 另外登录的账户看它自己那个目录里的 login.txt
function New-FakeClaude([string]$Bin, [string]$Login) {
  $Login | Set-Content -NoNewline "$Bin\login.txt"
  @"
const fs = require('fs'), room = process.env.CLAUDE_CONFIG_DIR || '', own = /claude[\\/][a-z0-9]{10}`$/.test(room), file = (own ? room : __dirname) + '/login.txt';
const login = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : 'none', args = process.argv.slice(2).join(' ');
if (args === 'auth logout') { fs.rmSync(file, {force: true}); process.exit(0); }
if (args === 'auth status' || args === 'auth status --json') { console.log(JSON.stringify({loggedIn: login !== 'none', authMethod: login})); process.exit(0); }
if (!args.startsWith('-p /usage ')) process.exit(3);
console.log(JSON.stringify({type: 'system', subtype: 'init', claude_code_version: '2.1.358'}));
const at = m => new Date(Date.now() + m * 60000).toISOString(), row = (kind, percent, m) => ({kind, group: kind, percent, resets_at: at(m), severity: 'normal', is_active: false});
console.log(JSON.stringify({type: 'assistant', message: {content: []}, ...(login === 'claude.ai' ? {usage_report: {rate_limits: {limits: [row('session', own ? 15 : 39, 130), row('weekly_all', 12, 5000)]}}} : {})}));
"@ | Set-Content "$Bin\claude.js"
  "@node `"%~dp0claude.js`" %*" | Set-Content -Encoding ascii "$Bin\claude.cmd"
}

# 英文界面里不该剩下中文，只有“简体中文”这个选项例外
function Test-English([IntPtr]$h, [string]$Name, [switch]$Dialog) {
  Start-Sleep -Milliseconds 300
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  foreach ($e in $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition)) {
    $t = $e.Current.Name
    if ($t -match '[\u4e00-\u9fff，。：；、（）]' -and $t -ne '简体中文') { Bad "$Name：英文界面里有中文：$t" }
  }
  Save-Window $h $Name
  # 弹窗盖在页面上，底下的字还在，位置重叠是正常的
  if (-not $Dialog) { Test-Layout $h $Name }
}
# 一点一点往下滚，直到这句话来到窗口中间
function Scroll-To([IntPtr]$h, [string]$Text) {
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $c = [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::IsScrollPatternAvailableProperty, $true)
  foreach ($e in $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $c)) {
    $s = $e.GetCurrentPattern([System.Windows.Automation.ScrollPattern]::Pattern)
    if (-not $s.Current.VerticallyScrollable) { continue }
    foreach ($percent in 0..20) {
      $s.SetScrollPercent(-1, 5 * $percent); Start-Sleep -Milliseconds 250
      $t = Find-Element $h $Text $Types::Text
      if ($t -and -not $t.Current.IsOffscreen -and $t.Current.BoundingRectangle.Y -lt 560) { return }
    }
  }
}
# 宽一遍，窄一遍
function Test-Both([IntPtr]$h, [string]$Name, [string]$To) {
  if ($To) { Scroll-To $h $To }
  Test-English $h $Name
  [void][W]::SetWindowPos($h, 0, 200, 80, 440, 860, 4); Start-Sleep -Milliseconds 500
  if ($To) { Scroll-To $h $To }
  Test-English $h "$Name-窄"
  [void][W]::SetWindowPos($h, 0, 200, 80, 1100, 760, 4); Start-Sleep -Milliseconds 500
}
# 时间轴上“20:00”这个刻度：宽窗口要有，窄窗口要让开
function Test-Tick([IntPtr]$h, [bool]$Want, [string]$Name) {
  $tick = Find-Element $h '20:00' $Types::Text
  $seen = $null -ne $tick -and -not $tick.Current.IsOffscreen
  "$Name 的 20:00：$(if ($seen) { '写着' } else { '没写' })"
  if ($seen -ne $Want) { Bad "$Name：20:00 这个刻度$(if ($Want) { '该写没写' } else { '该让开' })" }
}
# 设置里能展开的那种卡片
function Expand-Card([IntPtr]$h, [string]$Name) {
  $pattern = [System.Windows.Automation.ExpandCollapsePattern]::Pattern
  $card = Wait-For {
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
    $c = [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::IsExpandCollapsePatternAvailableProperty, $true)
    $root.FindAll([System.Windows.Automation.TreeScope]::Descendants, $c) | Where-Object { $_.Current.Name -like "$Name*" } | Select-Object -First 1
  } "能展开的 $Name"
  $card.GetCurrentPattern($pattern).Expand()
  Start-Sleep -Milliseconds 700
}
# 开关。能展开的卡片自己也叫这个名字，所以要挑能开关的那个
function Find-Toggle([IntPtr]$h, [string]$Name) {
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($h)
  $c = [System.Windows.Automation.AndCondition]::new(
    [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::IsTogglePatternAvailableProperty, $true),
    [System.Windows.Automation.PropertyCondition]::new([System.Windows.Automation.AutomationElement]::NameProperty, $Name))
  $found = $root.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $c)
  if ($found) { $found.GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern) }
}
# 屏幕上现在有哪些窗口，从上到下。别的窗口挡在前面时，看这个就知道
function Show-Tops {
  foreach ($e in [System.Windows.Automation.AutomationElement]::RootElement.FindAll([System.Windows.Automation.TreeScope]::Children, [System.Windows.Automation.Condition]::TrueCondition)) {
    $c = $e.Current; $b = $c.BoundingRectangle
    if ($b.IsEmpty -or $c.IsOffscreen) { continue }
    "窗口：$((Get-Process -Id $c.ProcessId -ErrorAction Ignore).Name)，标题是 $($c.Name)，$([int]$b.X),$([int]$b.Y) $([int]$b.Width)x$([int]$b.Height)"
    if ($c.NativeWindowHandle -ne $h) { "  上面的字：$(Show-Texts ([IntPtr]$c.NativeWindowHandle))" }
  }
}
# 像手机那样去拿数据，返回状态码和内容
function Ask-Endpoint([string]$Method, [string]$Path, [string]$Token, $Body) {
  $more = if ($Body) { @{ Body = ($Body | ConvertTo-Json); ContentType = 'application/json' } } else { @{} }
  $r = Invoke-WebRequest "http://127.0.0.1:$port$Path" -Method $Method -Headers ($Token ? @{ Authorization = "Bearer $Token" } : @{}) @more -SkipHttpErrorCheck -TimeoutSec 10
  [pscustomobject]@{ Status = [int]$r.StatusCode; Body = ("$($r.Content)".StartsWith('{') ? ($r.Content | ConvertFrom-Json) : $null) }
}
function Choose([IntPtr]$h, [string]$Box, [string]$Item) {
  $c = Wait-For { Find-Element $h $Box $Types::ComboBox } "$Box 下拉框"
  $c.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Expand()
  $i = Wait-For { Find-Element $h $Item $Types::ListItem } "选项 $Item"
  $i.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
  $c.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Collapse()
  Start-Sleep -Milliseconds 400
}

# GitHub 的机器上本来就开着的窗口会挡住截图，Windows 11 那台还有一个盖住整个屏幕的登录提示。先记下来，再收起、关掉
'开始之前屏幕上有：'; Show-Tops
(New-Object -ComObject Shell.Application).MinimizeAll(); Start-Sleep 1
if ($env:GITHUB_ACTIONS) {
  foreach ($e in [System.Windows.Automation.AutomationElement]::RootElement.FindAll([System.Windows.Automation.TreeScope]::Children, [System.Windows.Automation.Condition]::TrueCondition)) {
    if ($e.Current.Name -in 'Microsoft account', 'System Properties') { [void][W]::PostMessageW([IntPtr]$e.Current.NativeWindowHandle, 0x10, 0, 0) }
  }
  Start-Sleep 2; '收拾完还有：'; Show-Tops
}

# ---- 英文系统上第一次打开：不用设置就是英文 ----
$system = (Get-WinUserLanguageList)[0].LanguageTag; "系统的首选语言：$system"
if ($system -notlike 'zh*') {
  $Title = 'Yuanque'
  $data = Join-Path ([IO.Path]::GetTempPath()) "yuanque-english-$PID"; $env:YUANQUE_HOME = $data
  $app = Start-Process $Exe -PassThru
  $h = Wait-For { if ($app.HasExited) { throw "一启动就退出了：$($app.ExitCode) $(Get-Content "$data\last-error.txt" -ErrorAction Ignore)" }; Main-Window } '英文的主窗口'
  [void](Wait-For { Find-Element $h 'Go to overview' $Types::Button; Find-Element $h 'Try it with sample data' $Types::Button } '英文的介绍页')
  Start-Sleep 2
  Test-Both $h 'en1-第一次打开'
  Press $h 'Try it with sample data'
  [void](Wait-For { (Show-Texts $h) -match 'This is sample data' } '英文的示例数据')
  Test-Both $h 'en2-示例-概览'
  Test-Tick $h $true '英文，宽窗口'
  [void][W]::SetWindowPos($h, 0, 200, 80, 440, 860, 4); Start-Sleep -Milliseconds 500
  Test-Tick $h $false '英文，窄窗口'
  [void][W]::SetWindowPos($h, 0, 200, 80, 1100, 760, 4); Start-Sleep -Milliseconds 500
  foreach ($n in 'Claude Code', 'Kiro', 'OpenRouter') { Select-Account $h $n; Test-Both $h "en3-示例-$n" }
  Select-Page $h 'Usage'
  foreach ($n in '30 days', 'Today', '7 days') {
    (Wait-For { Find-Element $h $n $Types::ListItem } "用量页的 $n").GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
    Start-Sleep -Milliseconds 400
    Test-Both $h "en4-示例-用量-$n"
  }
  $tray = [W]::FindWindowW('YuanqueTray', $null)
  [void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
  $panel = Wait-For { $p = [W]::FindWindowW('WinUIDesktopWin32WindowClass', 'Yuanque panel'); if ($p -ne 0 -and [W]::IsWindowVisible($p)) { $p } } '英文的托盘面板'
  Test-English $panel 'en5-托盘面板'
  [void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
  [void](Wait-For { -not [W]::IsWindowVisible($panel) } '面板收起')
  if (Test-Path "$data\last-error.txt") { Get-Content "$data\last-error.txt"; throw '英文界面出过错' }
  Stop-Process $app; $app.WaitForExit()
  $Title = '圆缺'
}

# ---- 第一次打开：Codex 一点没用，没装终端版的 Claude Code，没装 Kiro ----
$root = Join-Path ([IO.Path]::GetTempPath()) "yuanque-first-$PID"
$data, $claude, $bin = "$root\.yuanque", "$root\.claude", "$root\bin"
New-Item -ItemType Directory -Force $data, $claude, $bin, "$root\.codex" | Out-Null
'{"model":"opus"}' | Set-Content "$claude\settings.json"
@"
require('readline').createInterface({input: process.stdin}).on('line', l => {
  const m = JSON.parse(l), now = Math.floor(Date.now() / 1000);
  if (m.id === 1) console.log(JSON.stringify({id: 1, result: {}}));
  if (m.id === 2) console.log(JSON.stringify({id: 2, result: {rateLimits: {primary: {usedPercent: 0, windowDurationMins: 300, resetsAt: now + 18000}, secondary: {usedPercent: 0, windowDurationMins: 10080, resetsAt: now + 604800}}}}));
});
"@ | Set-Content "$bin\codex.js"
"@node `"%~dp0codex.js`" %*" | Set-Content -Encoding ascii "$bin\codex.cmd"
'{"language":"zh"}' | Set-Content "$data\window.json"
$path = $env:PATH
$env:YUANQUE_HOME = $data; $env:CLAUDE_CONFIG_DIR = $claude; $env:CODEX_HOME = "$root\.codex"; $env:PATH = "$bin;$path"
$app = Start-Process $Exe -PassThru
$h = Wait-For { if ($app.HasExited) { throw "一启动就退出了：$($app.ExitCode) $(Get-Content "$data\last-error.txt" -ErrorAction Ignore)" }; Main-Window } '主窗口'
$tile = 'Claude Code，安装并登录'
[void](Wait-For { Find-Element $h $tile $Types::Button } '介绍页上的 Claude Code')
[void](Wait-For { (Show-Texts $h) -match '找到了 1 个工具' } '找到 Codex')
[void](Wait-For { Find-Element $h 'Kiro，装了就自动读' $Types::Button } '知道没装 Kiro')
Save-Window $h 'A-第一次打开'
Test-Layout $h '第一次打开'
if (Find-Element $h '返回' $Types::Button) { throw '首页不该有返回按钮' }

Press $h $tile
[void](Wait-For { Find-Element $h '打开并运行' $Types::Button } '安装前的说明')
Save-Window $h 'B-安装前的说明'
Press $h '复制命令'
[void](Wait-For { Find-Element $h '已复制' $Types::Button } '命令已复制')
$copied = Get-Clipboard -Raw
"复制的命令：$copied"
if ($copied.Trim() -ne 'irm https://claude.ai/install.ps1 | iex; & "$HOME\.local\bin\claude.exe" auth login') { throw '复制的命令不对' }
Press $h '取消'
[void](Wait-For { -not (Find-Element $h '打开并运行' $Types::Button) } '说明关掉')
Press $h 'DeepSeek，填 Key'
[void](Wait-For { Find-Element $h '保存' $Types::Button } '填 Key 的窗口')
Save-Window $h 'B2-填 Key'
Press $h '取消'
[void](Wait-For { -not (Find-Element $h '保存' $Types::Button) } '填 Key 的窗口关掉')

# ---- 示例数据：和定稿的效果图是同一组数字，每一页都截下来 ----
Press $h '先用示例数据看看'
[void](Wait-For { (Show-Texts $h) -match '还能用 .+ 这是示例数据' } '示例数据')
Save-Window $h 'S1-示例-概览'
Test-Layout $h '示例概览'
Test-Tick $h $true '宽窗口'
[void][W]::SetWindowPos($h, 0, 200, 80, 440, 860, 4); Start-Sleep -Milliseconds 500
Test-Tick $h $false '窄窗口'
Save-Window $h 'S1b-示例-概览-窄'
Test-Layout $h '示例概览，窄窗口'
[void][W]::SetWindowPos($h, 0, 200, 80, 1100, 760, 4); Start-Sleep -Milliseconds 500
Select-Account $h 'Claude Code'
Save-Window $h 'S2-示例-账户'
Test-Layout $h '示例账户'
Select-Account $h 'Kiro'
Save-Window $h 'S3-示例-按月的账户'
Test-Layout $h '示例按月的账户'
Select-Account $h 'OpenRouter'
Save-Window $h 'S4-示例-余额账户'
Test-Layout $h '示例余额账户'
Select-Page $h '用量'
[void](Wait-For { (Show-Texts $h) -match '万 token' } '示例用量')
Save-Window $h 'S5-示例-用量'
Test-Layout $h '示例用量'
foreach ($n in '30 天', '今天') {
  $tab = Wait-For { Find-Element $h $n $Types::ListItem } "用量页的 $n"
  $tab.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
  Start-Sleep -Milliseconds 400
  Save-Window $h "S6-示例-用量-$n"
  Test-Layout $h "示例用量，$n"
}
$tray = [W]::FindWindowW('YuanqueTray', $null)
[void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
$panel = Wait-For { $p = [W]::FindWindowW('WinUIDesktopWin32WindowClass', '圆缺面板'); if ($p -ne 0 -and [W]::IsWindowVisible($p)) { $p } } '托盘面板'
Save-Window $panel 'S7-示例-托盘面板' 24
Test-Layout $panel '示例托盘面板'
[void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
[void](Wait-For { -not [W]::IsWindowVisible($panel) } '面板收起')
Select-Page $h '概览'
Press $h '退出示例'
[void](Wait-For { Find-Element $h $tile $Types::Button } '回到介绍页')

Press $h '进入概览'
[void](Wait-For { (Show-Texts $h) -match '额度是满的' } 'Codex 的读数')
Save-Window $h 'C-只有一个工具'
Test-Layout $h '只有一个工具'
Test-Edges $h '额度是满的' '接下来 6 小时'
$texts = Show-Texts $h
if ($texts -match 'Kiro|示例') { throw '没装的 Kiro 和示例数据不该出现在首页' }
if ($texts -notmatch '用了才计时') { throw '没用过的额度不该写重置时间' }
Select-Page $h '添加账户'
[void](Wait-For { Find-Element $h '安装并登录 Claude Code' $Types::Button } '添加账户里的安装按钮')
Save-Window $h 'C2-添加账户'
Test-Layout $h '添加账户'
Press $h '返回'
[void](Wait-For { (Show-Texts $h) -match '额度是满的' } '回到概览')
Start-Sleep -Milliseconds 400
if (Find-Element $h '返回' $Types::Button) { throw '回到首页后返回按钮还在' }

# 装好了还没登录，再到登录好
New-FakeClaude $bin 'none'
[void](Wait-For { Find-Element $h '登录 Claude Code' $Types::Button } '装好后提示登录')
Save-Window $h 'D-还没登录'
'claude.ai' | Set-Content -NoNewline "$bin\login.txt"
[void](Wait-For { (Show-Texts $h) -match '\b61%' } '登录后出现 Claude Code 的额度')
Save-Window $h 'E-都有数据'
Test-Layout $h '都有数据'
# 换成别的供应商：数字留着，说清楚只是暂时问不到
'third_party' | Set-Content -NoNewline "$bin\login.txt"
Press $h '刷新'
[void](Wait-For { (Show-Texts $h) -match 'Claude Code 正在用其他供应商' } '换了供应商的提示')
Save-Window $h 'F-换了供应商'
Test-Layout $h '换了供应商'
if ((Show-Texts $h) -notmatch '上次读到') { throw '问不到时要写清楚数字是什么时候的' }
if (Test-Path "$data\last-error.txt") { Get-Content "$data\last-error.txt"; throw '运行中出过错' }
Stop-Process $app; $app.WaitForExit()
$env:PATH = $path

# ---- 准备数据 ----
$root = Join-Path ([IO.Path]::GetTempPath()) "yuanque-check-$PID"
$data, $claude, $bin = "$root\.yuanque", "$root\.claude", "$root\bin"
New-Item -ItemType Directory -Force $data, $claude, $bin, "$root\.codex" | Out-Null
'{"model":"opus"}' | Set-Content "$claude\settings.json"
$now = [DateTimeOffset]::UtcNow
function At($minutes) { $now.AddMinutes($minutes).ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'") }
# 2.0 存的历史没有账户编号，要能接上
'{"accounts":[{"id":"orkey00000","provider":"OPENROUTER"},{"id":"dskey00000","provider":"DEEPSEEK"}]}' | Set-Content "$data\config.json"
$lines = @()
foreach ($i in 12..0) { $lines += @{ provider = 'CLAUDE_CODE'; window = 'FIVE_HOUR'; observedAt = (At (-1 - $i * 5)); source = 'CLAUDE_STATUS_LINE'; usedPercent = 78 - 22 * $i * 5 / 60; resetsAt = (At 86) } }
$lines += @{ provider = 'CLAUDE_CODE'; window = 'WEEK'; observedAt = (At -2400); source = 'CLAUDE_STATUS_LINE'; usedPercent = 20; resetsAt = (At 5900) }
$lines += @{ provider = 'CLAUDE_CODE'; window = 'WEEK'; observedAt = (At -1); source = 'CLAUDE_STATUS_LINE'; usedPercent = 39; resetsAt = (At 5900) }
$lines += @{ provider = 'OPENROUTER'; window = 'BALANCE'; observedAt = (At -6); source = 'OFFICIAL_API'; balance = 12.4; unit = 'USD' }
$lines += @{ provider = 'DEEPSEEK'; window = 'BALANCE'; observedAt = (At -6); source = 'OFFICIAL_API'; balance = 36.8; unit = 'CNY' }
[IO.File]::WriteAllLines("$data\history.jsonl", [string[]]($lines | ForEach-Object { $_ | ConvertTo-Json -Compress }))
$reset = $now.AddMinutes(210).ToUnixTimeSeconds(); $weekly = $now.AddMinutes(4600).ToUnixTimeSeconds()
@"
require('readline').createInterface({input: process.stdin}).on('line', l => {
  const m = JSON.parse(l);
  if (m.id === 1) console.log(JSON.stringify({id: 1, result: {}}));
  if (m.id === 2) console.log(JSON.stringify({id: 2, result: {rateLimits: {primary: {usedPercent: 12, windowDurationMins: 300, resetsAt: $reset}, secondary: {usedPercent: 36, windowDurationMins: 10080, resetsAt: $weekly}}}}));
});
"@ | Set-Content "$bin\codex.js"
"console.log('(590.00 of 1,000 covered in plan)')" | Set-Content "$bin\kiro-cli.js"
# 两家自己的会话日志，用量页从这里数
New-Item -ItemType Directory -Force "$claude\projects\demo", "$root\.codex\sessions\2027\01\01" | Out-Null
$log = foreach ($d in 0..8) { foreach ($k in 1..4) { @{ type = 'assistant'; timestamp = (At (-$d * 1440 - $k * 50)); message = @{ id = "m$d-$k"; model = 'claude-opus-5-6'; usage = @{ input_tokens = 2100; cache_creation_input_tokens = 48000 + 9000 * $k; cache_read_input_tokens = 900000; output_tokens = 5200 * ($d % 3 + 1) } } } | ConvertTo-Json -Compress -Depth 5 } }
[IO.File]::WriteAllLines("$claude\projects\demo\a.jsonl", [string[]]$log)
$sum = 0
$log = foreach ($d in 8..0) { $sum += 70000 + 11000 * ($d % 4); @{ type = 'event_msg'; timestamp = (At (-$d * 1440 - 90)); payload = @{ type = 'token_count'; info = @{ total_token_usage = @{ input_tokens = $sum + 300000; cached_input_tokens = 300000; output_tokens = 0 } } } } | ConvertTo-Json -Compress -Depth 6 }
[IO.File]::WriteAllLines("$root\.codex\sessions\2027\01\01\rollout-a.jsonl", [string[]]$log)
New-FakeClaude $bin 'none'
foreach ($n in 'codex', 'kiro-cli') { "@node `"%~dp0$n.js`" %*" | Set-Content -Encoding ascii "$bin\$n.cmd" }
$env:YUANQUE_HOME = $data; $env:CLAUDE_CONFIG_DIR = $claude; $env:CODEX_HOME = "$root\.codex"; $env:PATH = "$bin;$env:PATH"

# ---- 启动 ----
$clock = [Diagnostics.Stopwatch]::StartNew()
$app = Start-Process $Exe -PassThru
$h = Wait-For { if ($app.HasExited) { throw "一启动就退出了：$($app.ExitCode) $(Get-Content "$data\last-error.txt" -ErrorAction Ignore)" }; Main-Window } '主窗口'
"主窗口出现用了 $($clock.ElapsedMilliseconds) 毫秒"
[void](Wait-For { Find-Element $h '概览' $Types::ListItem } '导航')
[void](Wait-For { (Show-Texts $h) -match 'Kiro' } 'Codex 和 Kiro 的读数')
Save-Window $h '1-概览-浅色'
Test-Layout $h '概览'
Test-Edges $h 'Claude Code 还能用*' '接下来 6 小时'
Show-Bars $h
"标题栏底色 $(Get-Pixel $h 400 8)，内容区底色 $(Get-Pixel $h 700 60)"
Select-Account $h 'Claude Code'
[void](Wait-For { Find-Element $h '接入 终端状态栏' $Types::Button } '接入按钮')
Save-Window $h '2-账户-浅色'
Test-Layout $h '账户'
Press $h '接入 终端状态栏'
[void](Wait-For { Find-Element $h '断开 终端状态栏' $Types::Button } '接入成功')
Get-Content "$claude\settings.json"
Select-Page $h '用量'
[void](Wait-For { (Show-Texts $h) -match '万 token' } '从日志算出来的用量')
Save-Window $h '2b-用量-浅色'
Test-Layout $h '用量'
"用量页：$(Show-Texts $h)"

# 只管一个账户的开关：藏起来、移除，再加回来
Select-Account $h 'Kiro'
(Wait-For { Find-Element $h '在概览里显示' $Types::Button } '在概览里显示').GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern).Toggle()
Select-Page $h '概览'
Start-Sleep -Milliseconds 600
if ((Show-Texts $h) -match '本月额度') { throw '藏起来的账户还在概览里' }
Select-Account $h 'Kiro'
Press $h '移除这个账户'
Save-Window $h '2c-移除账户'
Press $h '移除'
[void](Wait-For { (Show-Texts $h) -notmatch 'Kiro' } '移除后哪里都没有 Kiro')
Select-Page $h '添加账户'
Press $h '添加 Kiro'
[void](Wait-For { (Show-Texts $h) -match '41%' } '加回来后又有 Kiro')
Save-Window $h '2d-添加账户'
Test-Layout $h '添加账户'
# 再登录一个账号：起名字，在它自己的目录里登录，登录成了自动出现
function Type-In([string]$Text) {
  $box = Wait-For { Find-Element $h '名字' $Types::Edit } '填名字的框'
  $box.GetCurrentPattern([System.Windows.Automation.ValuePattern]::Pattern).SetValue($Text)
}
Press $h '再登录一个 Claude Code 账号'
Press $h '下一步'
[void](Wait-For { (Show-Texts $h) -match '起个名字' } '没起名字时的说明')
Type-In '公司'
Save-Window $h '2e-起名字'
Press $h '下一步'
[void](Wait-For { Find-Element $h '打开并运行' $Types::Button } '登录前的说明')
Save-Window $h '2f-登录另一个账号'
Press $h '复制命令'
[void](Wait-For { Find-Element $h '已复制' $Types::Button } '命令已复制')
$room = (Get-ChildItem "$data\claude" -Directory).FullName
"登录的命令：$(Get-Clipboard -Raw)"
if ((Get-Clipboard -Raw) -notlike "`$env:CLAUDE_CONFIG_DIR = '$room'; *auth login") { throw '登录的命令没有指到单独的目录' }
Press $h '取消'
[void](Wait-For { (Show-Texts $h) -match '等你登录“公司”' } '等着登录')
Test-Layout $h '等着登录'
'claude.ai' | Set-Content -NoNewline "$room\login.txt"
[void](Wait-For { (Show-Texts $h) -match 'Claude Code · 公司 已添加' } '登录后自动添加')
Save-Window $h '2g-添加了两个'
Select-Account $h 'Claude Code · 公司'
[void](Wait-For { (Show-Texts $h) -match '85%' } '第二个账户的额度')
Save-Window $h '2h-第二个账户'
Test-Layout $h '第二个账户'
Select-Page $h '概览'
Start-Sleep -Milliseconds 600
if ((Show-Texts $h) -notmatch '22%.*85%') { throw '两个账户要各算各的' }
Save-Window $h '2i-概览里有两个账户'
Test-Layout $h '概览里有两个账户'
Select-Account $h 'Claude Code · 公司'
Press $h '改名字'
Type-In '工作'
Press $h '保存'
Select-Account $h 'Claude Code · 工作'
if ((Show-Texts $h) -match '公司') { throw '改名后还有旧名字' }
if (-not (Select-String -Quiet (Split-Path $room -Leaf) "$data\history.jsonl")) { throw '第二个账户的历史没有记在它自己名下' }
Press $h '移除这个账户'
Save-Window $h '2j-移除第二个账户'
Press $h '移除'
[void](Wait-For { -not (Test-Path $room) } '移除后目录收走了')
if (Select-String -Quiet (Split-Path $room -Leaf) "$data\history.jsonl", "$data\config.json") { throw '移除后历史或设置里还有它' }
[void](Wait-For { (Show-Texts $h) -notmatch '工作' } '移除后哪里都没有它')

# 填 Key 的：国内版、国际版要让用户选
Select-Page $h '添加账户'
Press $h '填 Key MiniMax'
[void](Wait-For { Find-Element $h '国际版' $Types::RadioButton } '选国内版还是国际版')
Save-Window $h '2k-填 MiniMax 的 Key'
Press $h '取消'
[void](Wait-For { -not (Find-Element $h '保存' $Types::Button) } '填 Key 的窗口关掉')
Select-Page $h '设置'
Save-Window $h '3-设置-浅色'
Test-Layout $h '设置'

$toggle = Wait-For { Find-Element $h '开机启动' $Types::Button } '开机启动开关'
$flip = $toggle.GetCurrentPattern([System.Windows.Automation.TogglePattern]::Pattern)
$run = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$flip.Toggle(); Start-Sleep -Milliseconds 500
"开机启动项：$((Get-ItemProperty $run).Yuanque)"
if ((Get-ItemProperty $run).Yuanque -ne "`"$Exe`" --hidden") { throw '开机启动没有写对' }
$flip.Toggle(); Start-Sleep -Milliseconds 500
if ((Get-ItemProperty $run).PSObject.Properties.Name -contains 'Yuanque') { throw '关掉开机启动后还在' }

# ---- 同步到手机：打开、扫码、来拿数据、断开 ----
Test-Layout $h '设置，还没打开同步'
(Wait-For { Find-Toggle $h '同步到手机' } '同步到手机的开关').Toggle()
$code = Wait-For { (Show-Texts $h) -split ' \| ' | Where-Object { $_ -cmatch '^[A-HJ-NP-Z2-9]{10}$' } | Select-Object -First 1 } '配对码'
$addresses = (Show-Texts $h) -split ' \| ' | Where-Object { $_ -match 'http://.+:(\d+)' } | Select-Object -First 1
$port = [regex]::Match($addresses, ':(\d+)').Groups[1].Value
"配对码 $($code.Length) 位，地址 $($addresses -replace '\s+', ' ')，端口 $port"
Start-Sleep -Milliseconds 800
Save-Window $h 'P1-同步到手机'
Test-Layout $h '同步到手机，等着扫码'
# 拿截图去扫，确认屏幕上画出来的真的认得出。码在那句话的左边，中间隔 24
python -c 'import cv2' 2>$null
if ($LASTEXITCODE) { '这台机器上没有扫码的工具，跳过' }
else {
  $env:PYTHONIOENCODING = 'utf-8'; [Console]::OutputEncoding = [Text.Encoding]::UTF8
  $clock = [Diagnostics.Stopwatch]::StartNew()
  # 展开和滚动有动画，慢的机器上要等一会儿才停下来
  do {
    Save-Window $h 'P1-同步到手机'
    $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
    $words = (Find-Element $h '用手机上的圆缺扫这个码' $Types::Text).Current.BoundingRectangle
    Print-Window $h 'P1b-同步到手机-自己画的'
    foreach ($shot in 'P1-同步到手机', 'P1b-同步到手机-自己画的') {
      $scanned = python "$PSScriptRoot\scan.py" "$Shots\$shot.png" ([int]($words.X - $r.L) - 24 - 248) ([int]($words.Y - $r.T)) 248
      $right = "$scanned" -like "yuanque://pair?v=2&code=$code&name=*%3A$port"
      "$shot：$(if ($right) { '扫得出来' } else { "$($scanned | Select-Object -First 1)" })"
      if ($right) { break }
    }
  } until ($right -or $clock.Elapsed.TotalSeconds -gt 20)
  if ($right) { "扫出来了，用了 $([int]$clock.Elapsed.TotalMilliseconds) 毫秒：$("$scanned" -replace $code, '……')" }
  elseif ("$scanned" -eq '看不见') { '这台机器上截不到圆缺的窗口，跳过扫码这一项' }
  else { $scanned; Show-Tops; Bad '屏幕上的二维码没扫出来' }
}
if ((Ask-Endpoint GET '/v2/state').Status -ne 401) { throw '没配对也能拿到数据' }
$claimed = Ask-Endpoint POST '/v2/pair/claim' $null @{ code = $code; name = 'Pixel 9'; os = 'android' }
if ($claimed.Status -ne 200) { throw "配对没成：$($claimed.Status)" }
if ((Ask-Endpoint POST '/v2/pair/claim' $null @{ code = $code; name = 'x'; os = 'ios' }).Status -ne 410) { throw '配对码用过了还能再用' }
[void](Wait-For { Find-Element $h '断开“Pixel 9”' $Types::Button } '连上的手机')
$got = Ask-Endpoint GET '/v2/state' $claimed.Body.token
"手机拿到 $($got.Body.accounts.Count) 个账户、$($got.Body.readings.Count) 条读数、$($got.Body.usage.Count) 个钟头的用量，来自 $($got.Body.os)"
if (-not $got.Body.accounts -or -not $got.Body.readings) { throw '手机没拿到额度' }
Start-Sleep -Milliseconds 500
Save-Window $h 'P2-连上了一部手机'
Test-Layout $h '同步到手机，连上了一部手机'
Press $h '连一部手机'
[void](Wait-For { (Show-Texts $h) -match '用手机上的圆缺扫这个码' } '再连一部的二维码')
[void][W]::SetWindowPos($h, 0, 200, 80, 440, 860, 4); Start-Sleep -Milliseconds 700
Scroll-To $h '用手机上的圆缺扫这个码'
Save-Window $h 'P3-同步到手机-窄'
Test-Layout $h '同步到手机，窄窗口'
[void][W]::SetWindowPos($h, 0, 200, 80, 1100, 760, 4); Start-Sleep -Milliseconds 700
Press $h '断开“Pixel 9”'
[void](Wait-For { (Show-Texts $h) -match '断开“Pixel 9”？' } '断开前问一句')
Save-Window $h 'P4-断开手机'
Press $h '断开'
[void](Wait-For { -not (Find-Element $h '断开“Pixel 9”' $Types::Button) } '手机断开')
if ((Ask-Endpoint GET '/v2/state' $claimed.Body.token).Status -ne 401) { throw '断开后还能拿到数据' }

# ---- 深色、宽窗口、窄窗口 ----
$box = Wait-For { Find-Element $h '主题' $Types::ComboBox } '主题下拉框'
$box.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Expand()
Start-Sleep -Milliseconds 600
Save-Window $h '4-主题下拉框'
$dark = Wait-For { Find-Element $h '深色' $Types::ListItem } '深色选项'
$dark.GetCurrentPattern([System.Windows.Automation.SelectionItemPattern]::Pattern).Select()
$box.GetCurrentPattern([System.Windows.Automation.ExpandCollapsePattern]::Pattern).Collapse()
Save-Window $h '5-设置-深色'
Select-Page $h '用量'
Start-Sleep 1
Save-Window $h '6-用量-深色'
Select-Account $h 'Claude Code'
Save-Window $h '6b-账户-深色'
Select-Page $h '概览'
[void][W]::SetWindowPos($h, 0, 200, 80, 1240, 820, 4)
Save-Window $h '7-概览-深色-宽'
Test-Layout $h '概览，宽窗口'
Show-Bars $h
"深色下标题栏底色 $(Get-Pixel $h 400 8)，内容区底色 $(Get-Pixel $h 900 60)"
[void][W]::SetWindowPos($h, 0, 200, 80, 440, 860, 4)
Save-Window $h '8-概览-深色-窄'
Test-Layout $h '概览，窄窗口'
Select-Page-Narrow $h '用量'
Start-Sleep 1
Save-Window $h '8b-用量-窄'
Test-Layout $h '用量，窄窗口'
Select-Page-Narrow $h '设置'
Save-Window $h '8c-设置-窄'
Test-Layout $h '设置，窄窗口'
Select-Page-Narrow $h '概览'

# ---- 托盘 ----
$tray = [W]::FindWindowW('YuanqueTray', $null)
if ($tray -eq 0) { throw '没有托盘窗口' }
[void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
$panel = Wait-For { $p = [W]::FindWindowW('WinUIDesktopWin32WindowClass', '圆缺面板'); if ($p -ne 0 -and [W]::IsWindowVisible($p)) { $p } } '托盘面板'
Save-Window $panel '9-托盘面板-深色' 24
Test-Layout $panel '托盘面板'
Show-Bars $panel
[void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
[void](Wait-For { -not [W]::IsWindowVisible($panel) } '再点一次面板收起')
Start-Sleep -Milliseconds 500
[void][W]::PostMessageW($tray, 0x8001, (700 -shl 16) -bor 1500, 0x007B)
Start-Sleep -Milliseconds 1200
Save-Area 1180 440 420 320 '10-托盘菜单'
[System.Windows.Forms.SendKeys]::SendWait('{ESC}')

# ---- 关掉窗口后还在托盘里，再次启动会回到同一个 ----
[void][W]::PostMessageW($h, 0x0010, 0, 0)
[void](Wait-For { -not (Main-Window) } '窗口关闭')
Start-Sleep 2
Save-Screen '11-关闭后的通知'
if ($app.HasExited) { throw '关掉窗口后程序退出了' }
$second = Start-Process $Exe -PassThru
$h = Wait-For { Main-Window } '第二次启动把窗口叫回来'
if (-not $second.WaitForExit(15000)) { throw '第二个实例没有退出' }
Save-Window $h '12-重新打开'

# ---- 用量涨到 96%，应该提醒 ----
$status = '{"rate_limits":{"five_hour":{"used_percentage":96,"resets_at":' + $now.AddMinutes(86).ToUnixTimeSeconds() + '}}}'
$command = (Get-Content "$claude\settings.json" -Raw | ConvertFrom-Json).statusLine.command
"状态栏命令：$command"
"状态栏显示：" + ($status | & 'C:\Program Files\Git\bin\bash.exe' -c $command)
[void](Wait-For { (Show-Texts $h) -match '\b4%' } '界面跟着变成 4%')
Start-Sleep 2
Save-Screen '13-用量提醒'
# 系统登记的通知来源里应该有圆缺
Get-ChildItem HKCU:\Software\Classes\AppUserModelId -ErrorAction Ignore | ForEach-Object { $v = Get-ItemProperty $_.PSPath; "通知登记：$($_.PSChildName)，名字 $($v.DisplayName)，图标 $($v.IconUri)" }
foreach ($t in '新通知', 'New notification') { $n = [W]::FindWindowW('Windows.UI.Core.CoreWindow', $t); if ($n -ne 0) { "屏幕上的通知：$(Show-Texts $n)" } }
Save-Window $h '14-快用完'
Show-Bars $h
Get-Content "$data\alerts.json"

# ---- 退出 ----
"内存：{0:N0} MB" -f ((Get-Process -Id $app.Id).WorkingSet64 / 1MB)
[void][W]::PostMessageW($tray, 0x8001, (700 -shl 16) -bor 1500, 0x007B)
Start-Sleep -Milliseconds 800
$quit = Wait-For { Find-Element ([System.Windows.Automation.AutomationElement]::RootElement.Current.NativeWindowHandle) '退出' $Types::MenuItem } '菜单里的退出'
$quit.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
if (-not $app.WaitForExit(15000)) { throw '点了退出没有退出' }
if ($app.ExitCode -ne 0) { Get-Content "$data\last-error.txt" -ErrorAction Ignore; throw "退出码 $($app.ExitCode)" }

# ---- 开机启动的样子：只有托盘，没有窗口 ----
$app = Start-Process $Exe '--hidden' -PassThru
$tray = Wait-For { $t = [W]::FindWindowW('YuanqueTray', $null); if ($t -ne 0) { $t } } '后台启动后的托盘'
Start-Sleep 3
if (Main-Window) { throw '后台启动时弹出了窗口' }
[void][W]::PostMessageW($tray, 0x8001, 0, 0x0400)
[void](Wait-For { $p = [W]::FindWindowW('WinUIDesktopWin32WindowClass', '圆缺面板'); $p -ne 0 -and [W]::IsWindowVisible($p) } '后台启动后能打开面板')
Stop-Process $app; $app.WaitForExit()

# ---- 改过显示比例、没有重新登录：标题栏按钮要跟着变 ----
function Test-Scale([IntPtr]$h, [string]$When) {
  Start-Sleep 2
  $close = @('关闭', 'Close' | ForEach-Object { Find-Element $h $_ $Types::Button } | Where-Object { $_ })[0].Current.BoundingRectangle
  $item = (Find-Element $h '概览' $Types::ListItem).Current.BoundingRectangle
  $title = (Find-Element $h '圆缺' $Types::Text).Current.BoundingRectangle
  $r = [W+R]::new(); [void][W]::DwmGetWindowAttribute($h, 9, [ref]$r, 16)
  $scale = [W]::GetDpiForWindow($h) / 96
  "{0}：窗口 {1:P0}，系统 {2:P0}，关闭按钮 {3}x{4}，导航项 {5}x{6}，标题中线 {7}，按钮中线 {8}" -f $When, $scale, ([W]::GetDpiForSystem() / 96), $close.Width, $close.Height, $item.Width, $item.Height, ($title.Y + $title.Height / 2 - $r.T), ($close.Y + $close.Height / 2 - $r.T)
  $script:off = [Math]::Abs($close.Height - 32 * $scale) -gt 3 -or [Math]::Abs($close.Width - 46 * $scale) -gt 3
}
$app = Start-Process $Exe -PassThru
$h = Wait-For { Main-Window } '主窗口'
Test-Scale $h '原来的比例'
$wrong = @()
$no = [W]::Scale(150)
if ($no) { "这台机器换不了显示比例：$no" } else {
  Test-Scale $h '开着时换成 150%'; if ($off) { $wrong += '开着时换成 150%' }
  Save-Window $h '15-换成 150%'
  [void][W]::Scale(125); Test-Scale $h '开着时换成 125%'; if ($off) { $wrong += '开着时换成 125%' }
  Stop-Process $app; $app.WaitForExit()
  $app = Start-Process $Exe -PassThru
  $h = Wait-For { Main-Window } '主窗口'
  Test-Scale $h '125% 下重新打开'; if ($off) { $wrong += '125% 下重新打开' }
  Save-Window $h '16-125% 下重新打开'
  "换回来：$([W]::Scale(100))"
}
Stop-Process $app; $app.WaitForExit()
if ($wrong) { throw "标题栏按钮的大小不对：$($wrong -join '、')" }

# ---- 换成英文，再看一遍每一页，然后换回来 ----
$app = Start-Process $Exe -PassThru
$h = Wait-For { Main-Window } '主窗口'
[void][W]::SetWindowPos($h, 0, 200, 80, 1100, 760, 4); Start-Sleep -Milliseconds 700
Select-Page $h '设置'
Choose $h '语言' 'English'
Save-Window $h 'L1-选了英文'
Test-Layout $h '选了英文'
$old = $app.Id
Press $h '现在重新打开'
$Title = 'Yuanque'
$h = Wait-For { Main-Window } '重新打开后是英文的窗口'
$app = Get-Process Yuanque | Where-Object Id -ne $old | Select-Object -First 1
[void](Wait-For { Find-Element $h 'Open data folder' $Types::Button } '重新打开后还在设置页')
Choose $h 'Theme' 'Light'
Test-Both $h 'en6-设置'
# 重新打开后还开着，端口也没变
if ((Ask-Endpoint GET '/healthz').Status -ne 200) { throw '重新打开后没有接着听' }
Expand-Card $h 'Sync to phone'
[void](Wait-For { (Show-Texts $h) -match 'Scan this with Yuanque on your phone' } '英文的二维码')
Test-Both $h 'en6b-同步到手机' 'Scan this with Yuanque on your phone'
(Wait-For { Find-Toggle $h 'Sync to phone' } '英文的开关').Toggle()
[void](Wait-For { try { [void](Ask-Endpoint GET '/healthz') } catch { $true } } '关掉后不再听')
Select-Page $h 'Overview'
[void](Wait-For { (Show-Texts $h) -match 'Claude Code: .+ left|Claude Code is out' } '英文的结论')
Test-Both $h 'en7-概览'
"英文的结论：$((Show-Texts $h) -split ' \| ' | Select-Object -First 12)"
Select-Account $h 'Claude Code'
Test-Both $h 'en8-账户'
Press $h 'Remove this account'
Test-English $h 'en8b-移除账户' -Dialog
Press $h 'Cancel'
Start-Sleep 1
Select-Page $h 'Usage'; [void](Wait-For { (Show-Texts $h) -match 'M tokens' } '英文的用量')
Test-Both $h 'en9-用量'
Select-Page $h 'Add account'
[void](Wait-For { Find-Element $h 'Add key MiniMax' $Types::Button } '英文的添加账户')
Test-Both $h 'en10-添加账户'
Press $h 'Add key MiniMax'
[void](Wait-For { Find-Element $h 'International' $Types::RadioButton } '英文的填 Key')
Test-English $h 'en11-填 Key' -Dialog
Press $h 'Cancel'
[void](Wait-For { -not (Find-Element $h 'Save' $Types::Button) } '填 Key 的窗口关掉')
Press $h 'Sign in to another Claude Code account'
Test-English $h 'en12-起名字' -Dialog
Press $h 'Cancel'
Start-Sleep 1
Select-Page $h 'Settings'
Choose $h 'Language' '简体中文'
Press $h 'Reopen now'
$Title = '圆缺'; $old = $app.Id
$h = Wait-For { Main-Window } '换回中文'
$app = Get-Process Yuanque | Where-Object Id -ne $old | Select-Object -First 1
Stop-Process $app; $app.WaitForExit()

# ---- 卸载时还原 ----
Start-Process $Exe '--uninstall' -Wait
$after = Get-Content "$claude\settings.json" -Raw
"还原后的 settings.json：$after"
if ($after -match 'statusLine') { throw '状态栏没有还原' }
if (Test-Path "$data\last-error.txt") { Get-Content "$data\last-error.txt"; throw '运行中出过错' }
if ($Problems.Count) { $Problems; throw "布局有 $($Problems.Count) 处不对" }
'全部通过'
