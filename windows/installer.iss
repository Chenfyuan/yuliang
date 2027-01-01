; 圆缺的 Windows 安装包。只装给当前用户，不需要管理员权限。
; iscc /DArch=x64 installer.iss
; 同目录下要有 ChineseSimplified.isl，从 Inno Setup 官方仓库里取，见 .github/workflows/windows.yml
#ifndef Arch
  #define Arch "x64"
#endif
; 版本号只在仓库根目录的 VERSION 里写一次
#ifndef Version
  #define VersionFile FileOpen(AddBackslash(SourcePath) + "..\VERSION")
  #define Version Trim(FileRead(VersionFile))
  #expr FileClose(VersionFile)
#endif

[Setup]
AppId={{6E1C6F5B-5C0B-4E0B-9B64-7B1D0C7E4A55}
AppName={cm:Name}
AppVersion={#Version}
AppPublisher=Yuanque
VersionInfoVersion={#Version}
DefaultDirName={localappdata}\Programs\Yuanque
; 以前叫“余量”，装在 Programs\Yuliang 里。不沿用那个文件夹，不然新名字装在旧名字底下
UsePreviousAppDir=no
PrivilegesRequired=lowest
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
MinVersion=10.0.19041
#if Arch == "arm64"
ArchitecturesAllowed=arm64
ArchitecturesInstallIn64BitMode=arm64
#else
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
#endif
SourceDir=.
OutputDir=dist
OutputBaseFilename=yuanque-windows-{#Arch}-{#Version}-setup
SetupIconFile=Yuanque\Assets\yuanque.ico
UninstallDisplayIcon={app}\Yuanque.exe
UninstallDisplayName={cm:Name}
WizardStyle=modern
#ifdef Quick
; 只在检查升级时用，打得快
Compression=none
#else
Compression=lzma2/max
SolidCompression=yes
#endif
CloseApplications=no

; 系统是中文就用中文，其他一律英文，不另外弹窗问
ShowLanguageDialog=no

[Languages]
Name: "en"; MessagesFile: "compiler:Default.isl"
Name: "zh"; MessagesFile: "ChineseSimplified.isl"

[CustomMessages]
en.Name=Yuanque
zh.Name=圆缺
en.Open=Open Yuanque
zh.Open=打开圆缺

[InstallDelete]
; 接替“余量”：旧程序和它的开始菜单都撤掉。设置和历史在用户目录的 .yuliang 里，不动，圆缺接着用
Type: filesandordirs; Name: "{localappdata}\Programs\Yuliang"
Type: files; Name: "{autoprograms}\余量.lnk"
; 换了语言再装时，别留下另一个名字的快捷方式
Type: files; Name: "{autoprograms}\圆缺.lnk"; Languages: en
Type: files; Name: "{autoprograms}\Yuanque.lnk"; Languages: zh

[Files]
Source: "dist\{#Arch}\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{autoprograms}\{cm:Name}"; Filename: "{app}\Yuanque.exe"

[Run]
Filename: "{app}\Yuanque.exe"; Description: "{cm:Open}"; Flags: nowait postinstall skipifsilent

[UninstallRun]
; 先退出正在运行的，再把 Claude Code 的状态栏和开机启动还原
Filename: "{sys}\taskkill.exe"; Parameters: "/f /im Yuanque.exe"; Flags: runhidden; RunOnceId: "Stop"
Filename: "{app}\Yuanque.exe"; Parameters: "--uninstall"; Flags: runhidden; RunOnceId: "CleanUp"

[Code]
const
  Run = 'Software\Microsoft\Windows\CurrentVersion\Run';
  Approved = 'Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run';

{ 升级时先退出正在运行的旧版本，它常驻托盘，不退出就换不了文件。 }
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
  Closed: Boolean;
begin
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/f /im Yuanque.exe', '', SW_HIDE, ewWaitUntilTerminated, Code);
  Closed := Code = 0;
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/f /im Yuliang.exe', '', SW_HIDE, ewWaitUntilTerminated, Code);
  if Closed or (Code = 0) then Sleep(1000);
  Result := '';
end;

{ “余量”开着开机启动的，换成圆缺，在任务管理器里关掉过的也照样关着。 }
procedure CurStepChanged(CurStep: TSetupStep);
var
  Old: String;
  Flags: AnsiString;
begin
  if (CurStep <> ssPostInstall) or not RegQueryStringValue(HKCU, Run, 'Yuliang', Old) then Exit;
  RegWriteStringValue(HKCU, Run, 'Yuanque', '"' + ExpandConstant('{app}\Yuanque.exe') + '" --hidden');
  if RegQueryBinaryValue(HKCU, Approved, 'Yuliang', Flags) then RegWriteBinaryValue(HKCU, Approved, 'Yuanque', Flags);
  RegDeleteValue(HKCU, Run, 'Yuliang');
  RegDeleteValue(HKCU, Approved, 'Yuliang');
end;
