<p align="center"><img src="docs/images/logo.png" width="96" alt="圆缺的图标：一个没画满的圆环"></p>

<h1 align="center">圆缺</h1>

<p align="center"><b>AI 编程工具的额度还能用多久，抬头就知道。</b></p>

<p align="center">圆缺替你盯着 Claude Code、Codex 等 10 种工具和服务的剩余额度，<br>告诉你照现在的速度几点用完，中间先换哪个。</p>

<p align="center"><a href="README.md">English</a> · <b>简体中文</b> · <a href="README.zh-TW.md">繁體中文</a> · <a href="README.ja.md">日本語</a> · <a href="README.ko.md">한국어</a></p>

<p align="center"><a href="#它能做什么">功能</a> · <a href="#下载和安装">安装</a> · <a href="#数据和隐私">隐私</a> · <a href="#常见问题">常见问题</a> · <a href="CHANGELOG.zh-CN.md">更新说明</a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.webp">
    <img src="docs/images/overview-light.webp" width="860" alt="概览页：Claude Code 还能用 1 小时 2 分，17:40 用完，18:03 重置，中间先换 Codex。下面是接下来 6 小时的时间线和五个账户的卡片。">
  </picture>
  <br><sub>Windows 版的设计图，数字是示例。公开发布时会换成真实截图。</sub>
</p>

## 它能做什么

“还剩 22%”够不够撑到下班？光看这个数字看不出来。圆缺替你算好，直接说结论：**Claude Code 还能用 1 小时 2 分，17:40 用完，18:03 重置，中间先换 Codex。**

- **算出几点用完。** 按你最近的使用速度估，用得快就提前，停下来就往后推。数据不够时不瞎猜。
- **告诉你先换哪个。** 接下来 6 小时里哪个工具有得用、哪个会断档，都画在一条时间线上。
- **快用完时提醒。** 还剩约 1 小时、只剩 5%、用完时各说一次。用完过的额度回来了，也说一声。
- **平时待在托盘或菜单栏里。** 图标就是一个圆环，剩多少画多少，剩 5% 时变红。点开就是所有账户。
- **看得到用了多少。** 今天、7 天、30 天用了多少 token，几点最忙，用完过几次。目前统计 Claude Code 和 Codex。
- **手机上也看得到。** 在电脑上打开“同步到手机”，连着同一个 Wi-Fi 的手机扫一下就行，不用注册。桌面上还能放小组件。想在外面也看得到，可以自己搭一个后端。
- **读不到就直说。** 不拿旧数字充数：会写明数字是几点读到的、为什么读不到、点哪里能解决。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/tray-dark.webp">
    <img src="docs/images/tray-light.webp" width="46%" alt="托盘面板：一句话结论，下面是每个账户的剩余额度">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/alert-dark.webp">
    <img src="docs/images/alert-light.webp" width="51%" alt="通知：Claude Code 快用完了，剩 22%，照现在的速度 17:40 用完，18:03 重置，中间可以先换 Codex">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/usage-dark.webp">
    <img src="docs/images/usage-light.webp" width="860" alt="用量页：7 天的 token 用量、用完过几次、最忙的时候，以及每天的柱状图">
  </picture>
  <br><sub>托盘面板、通知和用量页的设计图，数字是示例。</sub>
</p>

## 支持的工具

| 工具 | 能看到什么 | 怎么读 |
| --- | --- | --- |
| Claude Code | 5 小时额度、每周额度 | 官方终端版自己的 `/usage` |
| Codex | 5 小时额度、每周额度 | 官方 Codex CLI，加上本机的会话日志 |
| Grok | 每周额度 | 官方终端版的 `grok usage` |
| GitHub Copilot | 每月额度 | 官方终端版 |
| Kiro | 每月额度 | 官方 `kiro-cli` 的 `/usage` |
| MiniMax | 5 小时额度、每周额度 | 官方接口，要填套餐的订阅 Key |
| Kimi API | 余额 | 官方接口，要填 API Key |
| 硅基流动 | 余额 | 官方接口，要填 API Key |
| OpenRouter | 余额 | 官方接口，要填 API Key，这个 Key 要设过额度上限 |
| DeepSeek | 余额 | 官方接口，要填 API Key |

装在 WSL 里的 Claude Code、Codex、Grok、GitHub Copilot 和 Kiro 也能读，只要那个 Linux 正开着。

Claude Code 和 Codex 已经用真实账号试过。其他几家还没有，读不出来的话，请[开个 issue](../../issues) 告诉我们。

**几个账户：** Claude Code、Codex 和填 Key 的服务都能加几个账户，比如公司的和自己的，额度、走势和提醒分开算。

## 支持的平台

| 平台 | 进度 | 说明 |
| --- | --- | --- |
| Windows | 已做好，还没公开发布 | Windows 11，或 Windows 10 2004 以上，x64 和 ARM64 |
| Mac | 已做好，还没公开发布 | macOS 14 以上，苹果芯片和 Intel 都能用。安装包没有苹果签名 |
| Linux | 已做好，还没公开发布 | Ubuntu 22.04、Debian 12 以上有安装包，别的发行版用 jar，x64 |
| 安卓 | 已做好，还没公开发布 | Android 8 以上 |
| iPhone | 模拟器版已做好，还没公开发布 | 只能在 Mac 的模拟器里打开，暂时装不到真机上 |

目前只有 Windows 版在真的电脑上用过。其他几个只在 GitHub 的测试机器、虚拟机和模拟器上跑过，用着不对劲的话，请[开个 issue](../../issues) 告诉我们。

每个平台都照它自己的设计规范来做，不是套壳网页：Windows 版是原生的 WinUI 3，Mac 和 iPhone 版用 SwiftUI，安卓版用 Jetpack Compose。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phones-dark.webp">
    <img src="docs/images/phones-light.webp" width="760" alt="iPhone 首页、安卓首页和 iPhone 桌面小组件的设计图">
  </picture>
  <br><sub>iPhone 版、安卓版和桌面小组件。设计图，数字是示例。</sub>
</p>

## 下载和安装

> [!NOTE]
> 还没有公开的安装包，第一个公开版本会放在这里。想第一时间知道，可以点仓库右上角的 **Watch**，选 **Custom**，再勾上 **Releases**。

<!-- 第一次公开发布后：删掉上面的 NOTE，再把这段注释的首尾两行去掉。步骤见 docs/开发.md
[**下载最新版**](../../releases/latest)，按系统选文件：

| 系统 | 文件 |
| --- | --- |
| Windows | `yuanque-windows-x64-版本号-setup.exe` |
| Windows，骁龙处理器 | `yuanque-windows-arm64-版本号-setup.exe` |
| Mac | `yuanque-mac-universal-版本号.dmg` |
| Ubuntu、Debian | `yuanque-linux-x64-版本号.deb` |
| 其他 Linux | `yuanque-linux-x64-版本号.jar` |
| 安卓 | `yuanque-android-版本号.apk` |
| iPhone 模拟器 | `yuanque-ios-simulator-版本号.zip` |
-->

Windows 版这样装：

1. 双击安装包。不需要管理员权限，也不用另装运行库。
2. 安装包没有代码签名，Windows 可能弹出蓝色的“Windows 已保护你的电脑”。点 **更多信息**，再点 **仍要运行**。
3. 打开圆缺，它会自己找电脑上的工具。还差登录的，按钮会带着你做。想先看看样子，点 **先用示例数据看看**。

更细的步骤、其他平台怎么装、怎么卸载、怎么自己搭同步后端，见[安装说明](安装说明.md)。

## 数据和隐私

圆缺不用注册，没有统计和广告，也没有我们的服务器。

- **登录归官方工具管。** 额度是 Claude Code、Codex 这些工具自己报出来的。圆缺看不到你的密码，也不读取它们存的登录凭据。
- **用量在本机算。** 只从会话日志里数时间和 token，对话内容不保存，也不上传。
- **Key 交给系统保管。** Windows 上用系统自带的加密，Mac 和 iPhone 上放进钥匙串，安卓上用 Keystore，Linux 上放进密钥环，没有密钥环时存成只有你能读的文件。每个 Key 只发给它自己那家服务。
- **联网只有这几处。** 填了哪家的 Key，就只连那家的官方接口；填了地址，才连你自己搭的同步后端。官方工具自己怎么联网，归它们管。
- **手机和后端只收到数字。** 也就是用量、时间、套餐名、电脑名和你起的名字，没有 Key 和对话。“同步到手机”默认是关的，只有扫过码的手机能来读，走的是局域网，这一段没有加密。

每一项具体读了什么、多久读一次，写在[开发说明](docs/开发.md#数据从哪来)里。

## 常见问题

<details>
<summary><b>查额度会花掉额度吗？</b></summary>

不会，查的时候不发消息。有一处要留意：Kiro 每查一次会在它那边留下一条空会话，圆缺一小时查一次。介意的话，在 Kiro 的账户页里移除它。
</details>

<details>
<summary><b>我只用 Claude 桌面 App 或 VS Code 插件，能看到额度吗？</b></summary>

能，套餐额度是同一份。桌面 App 不对外报额度，所以要装一次官方的 Claude Code 终端版并登录，圆缺里有按钮带着做，以后不用打开它。只有 Claude 订阅有这种额度，用 API Key 的没有。
</details>

<details>
<summary><b>我用 CC Switch 之类换到了别的供应商，还看得到订阅额度吗？</b></summary>

圆缺会绕开那份设置，去问你官方订阅的额度，同时写明现在的对话不花它。真问不到时，会留着上次的数字，写明是几点读到的。
</details>

<details>
<summary><b>为什么不能直接在圆缺里登录 Claude 账号？</b></summary>

Anthropic 不允许第三方应用提供 Claude 账号登录，也不允许收集登录凭据，见 [Claude Code 的法律与合规页](https://code.claude.com/docs/en/legal-and-compliance)。所以登录由官方的 Claude Code 自己完成。
</details>

<details>
<summary><b>为什么没有 Cursor，或者别的某个工具？</b></summary>

圆缺只用官方给出来的读法：不读浏览器 Cookie，不拿别的程序存的登录令牌，也不用没公开的网页接口。Cursor 个人版、Gemini CLI 这些，我们还没找到符合这一条的办法。有了就会加，每一家查到哪一步，写在[功能清单](docs/功能清单.md#这一轮不做的)里。
</details>

<details>
<summary><b>这些数字准吗？</b></summary>

剩余百分比和重置时间是各家工具自己报的。“几点用完”是圆缺按最近的速度估的，你用得快慢变了，它也跟着变。
</details>

<details>
<summary><b>为什么叫圆缺？</b></summary>

额度像月亮，圆了又缺，缺了又圆。
</details>

## 更新说明

**下一版（还没发布）：** 加了 Mac 版和 iPhone 版，Linux 版和安卓版全部重做。同一个工具可以有几个账户，多了五家服务和英文界面，手机扫码就能看电脑上的额度。

**2.0.0（2027-01-02）：** 改名圆缺，Windows 版界面全部重做，加了 6 小时时间线、用量页和每个账户自己的页面。

每个版本改了什么，见[更新说明](CHANGELOG.zh-CN.md)。

## 一起做

遇到问题或者想要某个功能，[开个 issue](../../issues) 就行，中文英文都可以。想自己编译，装好 .NET 10 SDK 后运行：

```powershell
dotnet publish windows/Yuanque -c Release -r win-x64 -p:Platform=x64 -o windows/dist/x64
```

代码怎么分、怎么测试、其他平台怎么编译，见[开发说明](docs/开发.md)。

## 许可和商标

圆缺免费使用，源代码公开。许可证还没有定，在定下来之前，复制、修改或再发布这些代码，请先开个 issue 问一声。

圆缺是独立开发的，和文中提到的各家公司都没有关系，也没有得到它们的认可。文中的产品名称是各自公司的商标。
