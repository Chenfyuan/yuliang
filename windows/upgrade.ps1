# 先装真的旧版，用一会儿，再装新的：设置、历史、Key 和开机启动要接过来，旧的程序要撤干净。
# Old 是余量 1.0.1，Last 是圆缺 2.0.0，都是已经发出去的。
param([Parameter(Mandatory)][string]$Old, [Parameter(Mandatory)][string]$Last, [Parameter(Mandatory)][string]$New, [string]$Shots = 'shots-upgrade')
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing, System.Windows.Forms, UIAutomationClient, UIAutomationTypes
$Shots = (New-Item -ItemType Directory -Force $Shots).FullName
$programs = "$env:LOCALAPPDATA\Programs"; $menu = "$env:APPDATA\Microsoft\Windows\Start Menu\Programs"
$app = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{6E1C6F5B-5C0B-4E0B-9B64-7B1D0C7E4A55}_is1'
$run = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$data = "$HOME\.yuliang"

function Save-Screen([string]$Name) {
  $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds; $bmp = [System.Drawing.Bitmap]::new($b.Width, $b.Height); $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.CopyFromScreen(0, 0, 0, 0, $bmp.Size); $bmp.Save("$Shots\$Name.png"); $g.Dispose(); $bmp.Dispose()
}
function Wait-For([scriptblock]$Test, [string]$What, [int]$Seconds = 40) {
  $end = (Get-Date).AddSeconds($Seconds)
  while ((Get-Date) -lt $end) { $r = & $Test; if ($r) { return $r }; Start-Sleep -Milliseconds 300 }
  Save-Screen 'failed'; throw "等不到：$What"
}
function Window-Of([string]$Process, [string]$Title) { Get-Process $Process -ErrorAction Ignore | Where-Object MainWindowTitle -eq $Title | Select-Object -First 1 }
function Texts-Of($Process) {
  $root = [System.Windows.Automation.AutomationElement]::FromHandle($Process.MainWindowHandle)
  ($root.FindAll([System.Windows.Automation.TreeScope]::Descendants, [System.Windows.Automation.Condition]::TrueCondition) | ForEach-Object { $_.Current.Name } | Where-Object { $_.Trim() }) -join ' | '
}
function Install([string]$Setup) { $p = Start-Process $Setup '/VERYSILENT /SUPPRESSMSGBOXES' -Wait -PassThru; if ($p.ExitCode) { throw "安装失败：$($p.ExitCode)" } }

# ---- 余量 1.0.1 ----
Install $Old
"先装的是 $((Get-ItemProperty $app).DisplayName) $((Get-ItemProperty $app).DisplayVersion)"
if (-not (Test-Path "$programs\Yuliang\Yuliang.exe") -or -not (Test-Path "$menu\余量.lnk")) { throw '余量没装上' }
Invoke-Item "$menu\余量.lnk"
[void](Wait-For { Window-Of 'Yuliang' '余量' } '余量的窗口')
# 用过的样子：改过设置，攒了历史，开着开机启动，但在任务管理器里关掉了
'{"alerts":false,"kiro":false}' | Set-Content "$data\config.json"
$at = [DateTimeOffset]::UtcNow
$line = @{ provider = 'CODEX'; window = 'WEEK'; observedAt = $at.AddMinutes(-3).ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'"); source = 'CODEX_APP_SERVER'; usedPercent = 36; resetsAt = $at.AddDays(3).ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'") } | ConvertTo-Json -Compress
Add-Content "$data\history.jsonl" $line
Set-ItemProperty $run 'Yuliang' "`"$programs\Yuliang\Yuliang.exe`" --hidden"
$approved = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run'
[void](New-Item -Force $approved); Set-ItemProperty $approved 'Yuliang' ([byte[]](3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)) -Type Binary
Save-Screen '1-余量还开着'

# ---- 余量开着的时候直接装圆缺 ----
Install $New
if (Get-Process Yuliang, Yuanque -ErrorAction Ignore) { throw '升级时没有退出旧的' }
$now = Get-ItemProperty $app; "升级后是 $($now.DisplayName) $($now.DisplayVersion)"
if ($now.DisplayName -ne '圆缺' -or $now.DisplayVersion -ne (Get-Item "$programs\Yuanque\Yuanque.exe").VersionInfo.ProductVersion.Split('+')[0]) { throw '升级后的名字或版本号不对' }
if (Test-Path "$programs\Yuliang") { throw "旧的程序文件夹还在：$(Get-ChildItem "$programs\Yuliang" | Select-Object -First 5)" }
if (Test-Path "$menu\余量.lnk") { throw '开始菜单里还有余量' }
$same = @(Get-ChildItem 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall' | Where-Object { (Get-ItemProperty $_.PSPath).DisplayName -in '余量', '圆缺' })
if ($same.Count -ne 1) { throw "已安装的应用里有 $($same.Count) 个" }
$keys = Get-ItemProperty $run
"开机启动项：$($keys.Yuanque)"
if ($keys.PSObject.Properties.Name -contains 'Yuliang' -or $keys.Yuanque -ne "`"$programs\Yuanque\Yuanque.exe`" --hidden") { throw '开机启动没有接过来' }
if ((Get-ItemProperty $approved).Yuanque[0] -ne 3) { throw '任务管理器里关掉的开机启动又被打开了' }

Invoke-Item "$menu\圆缺.lnk"
$window = Wait-For { Window-Of 'Yuanque' '圆缺' } '从开始菜单打开圆缺'
$texts = Wait-For { $t = Texts-Of $window; if ($t -match '64%') { $t } } '以前的历史'
if ($texts -match '额度还能用多久，一眼看到') { throw '用过余量的人不该再看一遍介绍页' }
if (Test-Path "$HOME\.yuanque") { throw '不该另开一个数据文件夹' }
if (-not (Select-String -Quiet '"alerts":\s*false' "$data\config.json")) { throw '升级把设置弄丢了' }
Start-Sleep 1; Save-Screen '2-升级后的圆缺'

# ---- 再装一次同一版，然后卸掉 ----
Install $New
Invoke-Item "$menu\圆缺.lnk"; [void](Wait-For { Window-Of 'Yuanque' '圆缺' } '重装后打开圆缺')
Start-Process "$programs\Yuanque\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES' -Wait
[void](Wait-For { -not (Test-Path "$programs\Yuanque\Yuanque.exe") } '卸干净')
if (Get-Process Yuanque -ErrorAction Ignore) { throw '卸载后还在运行' }
if ((Get-ItemProperty $run).PSObject.Properties.Name -contains 'Yuanque') { throw '卸载后开机启动还在' }
if (-not (Test-Path "$data\config.json")) { throw '卸载不该删掉用户的历史和设置' }

Rename-Item $data "$data.old"

# ---- 圆缺 2.0.0：每个工具只有一个账户，Key 按服务的名字存，只有中文 ----
$data = "$HOME\.yuanque"
Install $Last
"先装的是 $((Get-ItemProperty $app).DisplayName) $((Get-ItemProperty $app).DisplayVersion)"
[void](New-Item -ItemType Directory -Force $data)
'{"alerts":false,"kiro":false,"deepSeek":false,"muted":["CODEX"]}' | Set-Content "$data\config.json"
'{"welcomed":true}' | Set-Content "$data\window.json"
Set-Content "$data\history.jsonl" $line
ConvertTo-SecureString 'sk-or-not-a-real-key' -AsPlainText -Force | ConvertFrom-SecureString | Set-Content "$data\openrouter-key.dpapi"
Invoke-Item "$menu\圆缺.lnk"
$window = Wait-For { Window-Of 'Yuanque' '圆缺' } '2.0.0 的窗口'
[void](Wait-For { (Texts-Of $window) -match '64%' } '2.0.0 里的历史')
Save-Screen '4-圆缺 2.0.0'
Install $New
if (Get-Process Yuanque -ErrorAction Ignore) { throw '升级时没有退出 2.0.0' }
$now = Get-ItemProperty $app; "升级后是 $($now.DisplayName) $($now.DisplayVersion)"
if ($now.DisplayName -ne '圆缺') { throw '从只有中文的 2.0.0 升级，名字不该变成英文' }
Invoke-Item "$menu\圆缺.lnk"
$window = Wait-For { Window-Of 'Yuanque' '圆缺' } '升级后还是中文的窗口'
[void](Wait-For { (Texts-Of $window) -match '64%' } '2.0.0 攒下的历史')
$config = Get-Content "$data\config.json" -Raw | ConvertFrom-Json
"升级后的账户：$(($config.accounts | ForEach-Object provider) -join '、')，不提醒的：$($config.muted | ConvertTo-Json -Compress)"
$router = $config.accounts | Where-Object provider -eq 'OPENROUTER'
if (-not $router -or -not (Test-Path "$data\key-$($router.id).dpapi") -or (Test-Path "$data\openrouter-key.dpapi")) { throw '2.0.0 里填的 Key 没有接过来' }
if ($config.accounts.provider -contains 'KIRO' -or $config.accounts.provider -contains 'DEEPSEEK') { throw '2.0.0 里移除过的工具又回来了' }
if ($config.accounts.provider -notcontains 'CODEX' -or $config.alerts -ne $false -or "$($config.muted | ConvertTo-Json)" -notmatch 'CODEX') { throw '2.0.0 的设置没有接过来' }
Start-Sleep 1; Save-Screen '5-从 2.0.0 升级后'
Start-Process "$programs\Yuanque\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES' -Wait
[void](Wait-For { -not (Test-Path "$programs\Yuanque\Yuanque.exe") } '从 2.0.0 升级的也卸干净')

# ---- 没装过的电脑：系统是英文，安装包和界面都是英文 ----
if ((Get-WinUserLanguageList)[0].LanguageTag -notlike 'zh*') {
  Rename-Item $data "$data.old"
  Install $New
  $name = (Get-ItemProperty $app).DisplayName; "新装的是 $name"
  if ($name -ne 'Yuanque') { throw '英文系统上安装包没有用英文' }
  Invoke-Item "$menu\Yuanque.lnk"
  [void](Wait-For { Window-Of 'Yuanque' 'Yuanque' } '英文的窗口')
  Start-Sleep 2; Save-Screen '3-英文系统上新装的'
  Start-Process "$programs\Yuanque\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES' -Wait
  [void](Wait-For { -not (Test-Path "$programs\Yuanque\Yuanque.exe") } '又卸干净')
  if (Test-Path "$menu\Yuanque.lnk") { throw '开始菜单里还留着快捷方式' }
}
'升级和卸载都正常'
