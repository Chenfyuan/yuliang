# 圆缺

看 Claude Code、Codex、Kiro 还能用多久，快用完时告诉你该换哪个。

- **Windows：** 原生 WinUI 3（C#，Windows App SDK），在 `windows` 目录。
- **Mac、Linux、安卓和后端：** Kotlin Multiplatform + Compose Multiplatform。现在还是旧名字“余量”和旧界面，新界面已经设计好，接下来跟上。

| 模块 | 内容 |
| --- | --- |
| `windows/Yuanque` | Windows 版界面：概览、账户、用量、设置、托盘、通知 |
| `windows/Yuanque.Core` | Windows 版的额度计算、采集和用量统计，不依赖 Windows，在 Linux 上也能测 |
| `shared` | 数据模型、用完时间预测、换工具建议、提醒、各家格式的解析、后端客户端 |
| `ui` | 各端共用的界面（素线） |
| `desktop` | Mac 和 Linux 电脑版：托盘、窗口、采集 |
| `android` | 手机 App 和两种桌面小组件 |
| `server` | 后端：Ktor + SQLite，只存数字 |

```powershell
# Windows 版，要 .NET 10 SDK，不用装 Visual Studio
dotnet test windows/Yuanque.Core.Tests
dotnet publish windows/Yuanque -c Release -r win-x64 -p:Platform=x64 -o windows/dist/x64
iscc /DArch=x64 windows/installer.iss    # 安装包，要 Inno Setup 6 和它的简体中文，见 windows.yml
windows/check.ps1 -Exe windows/dist/x64/Yuanque.exe   # 实际跑一遍并截图
```

```bash
./gradlew :desktop:run                 # 跑 Mac 或 Linux 版
YULIANG_SAMPLE=1 ./gradlew :desktop:run # 用样例数据
./gradlew :shared:jvmTest :server:test :desktop:test :android:testDebugUnitTest
./gradlew :desktop:packageDmg          # Mac 安装包，只能在 Mac 上打
./gradlew :desktop:portableJar :android:assembleRelease :server:distZip
```

安装和使用见 [安装说明.md](安装说明.md)。

## 数据从哪来

- **Claude Code：** Windows 版让官方终端版执行 `claude -p "/usage"`，读里面的 `usage_report`（文档标着实验性，要 2.1.273 以上），不消耗额度；也可以接官方状态栏脚本收到的 `rate_limits`，其他电脑版只用后一种。登录由 Claude Code 自己完成。官方条款不允许第三方做 Claude 账号登录，也不允许收集登录令牌，所以不走别的路。
- **Codex：** `codex app-server` 的 `account/rateLimits/read`，加上 `~/.codex/sessions` 里的 `token_count` 事件。
- **Kiro：** `kiro-cli` 的 `/usage` 输出。不是稳定接口，格式一变就认不出，界面会直说。
- **OpenRouter、DeepSeek：** 官方余额接口。
- **用量页：** 从 `~/.claude/projects` 和 `~/.codex/sessions` 里的会话日志数 token，只取时间和数量，在本机算完，不上传。

后端只收到用量数字，没有令牌、对话或文件路径。
