; 余量的 Windows 安装包。只装给当前用户，不需要管理员权限。
; iscc /DArch=x64 installer.iss
; 同目录下要有 ChineseSimplified.isl，从 Inno Setup 官方仓库里取，见 .github/workflows/windows.yml
#ifndef Arch
  #define Arch "x64"
#endif
#ifndef Version
  #define Version "1.0.1"
#endif

[Setup]
AppId={{6E1C6F5B-5C0B-4E0B-9B64-7B1D0C7E4A55}
AppName=余量
AppVersion={#Version}
AppPublisher=余量
VersionInfoVersion={#Version}
DefaultDirName={localappdata}\Programs\Yuliang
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
OutputBaseFilename=yuliang-windows-{#Arch}-{#Version}-setup
SetupIconFile=Yuliang\Assets\yuliang.ico
UninstallDisplayIcon={app}\Yuliang.exe
UninstallDisplayName=余量
WizardStyle=modern
#ifdef Quick
; 只在检查升级时用，打得快
Compression=none
#else
Compression=lzma2/max
SolidCompression=yes
#endif
CloseApplications=no

[Languages]
Name: "zh"; MessagesFile: "ChineseSimplified.isl"

[Files]
Source: "dist\{#Arch}\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[Icons]
Name: "{autoprograms}\余量"; Filename: "{app}\Yuliang.exe"

[Run]
Filename: "{app}\Yuliang.exe"; Description: "打开余量"; Flags: nowait postinstall skipifsilent

[UninstallRun]
; 先退出正在运行的，再把 Claude Code 的状态栏和开机启动还原
Filename: "{sys}\taskkill.exe"; Parameters: "/f /im Yuliang.exe"; Flags: runhidden; RunOnceId: "Stop"
Filename: "{app}\Yuliang.exe"; Parameters: "--uninstall"; Flags: runhidden; RunOnceId: "CleanUp"

[Code]
{ 升级时先退出正在运行的旧版本，它常驻托盘，不退出就换不了文件。 }
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
begin
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/f /im Yuliang.exe', '', SW_HIDE, ewWaitUntilTerminated, Code);
  if Code = 0 then Sleep(1000);
  Result := '';
end;
