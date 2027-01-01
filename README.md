<p align="center"><img src="docs/images/logo.png" width="96" alt="Yuanque icon: a ring that is not quite full"></p>

<h1 align="center">Yuanque 圆缺</h1>

<p align="center"><b>Know how long your AI coding quota will last.</b></p>

<p align="center">Yuanque watches what you have left in Claude Code, Codex and eight other tools and services,<br>works out when you'll run out, and tells you which one to switch to.</p>

<p align="center"><b>English</b> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a> · <a href="README.ja.md">日本語</a> · <a href="README.ko.md">한국어</a></p>

<p align="center"><a href="#what-it-does">Features</a> · <a href="#download-and-install">Install</a> · <a href="#data-and-privacy">Privacy</a> · <a href="#faq">FAQ</a> · <a href="CHANGELOG.md">Changelog</a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.webp">
    <img src="docs/images/overview-light.webp" width="860" alt="Overview page. The headline says Claude Code has 1 hour 2 minutes left: it runs out at 17:40, resets at 18:03, and Codex can fill the gap. Below are a six-hour timeline and cards for five accounts.">
  </picture>
  <br><sub>“Claude Code: 1 h 2 min left. Runs out 17:40, resets 18:03. Use Codex in between.”<br>Design mockup of the Windows app with sample numbers. Real screenshots will replace it at the first public release.</sub>
</p>

## What it does

Is 22% enough to get you through the afternoon? The percentage won't say. Yuanque does the math and gives you the answer: **Claude Code has 1 h 2 min left. It runs out at 17:40 and resets at 18:03, so use Codex in between.**

- **Predicts when you'll run out.** The estimate follows your recent pace, so it moves closer when you work fast and further away when you stop. With too little data, it doesn't guess.
- **Tells you what to switch to.** A timeline of the next six hours shows which tools are available and which will have a gap.
- **Warns you in time.** You get one notification at about an hour left, one at 5%, and one when you're out. It also tells you when a quota you used up is back.
- **Lives in the tray or menu bar.** The icon is a ring that empties as you work and turns red at 5%. Click it to see every account.
- **Shows where the tokens went.** Totals for today, 7 days or 30 days, your busiest hours, and how often you ran out. Covers Claude Code and Codex so far.
- **Works on your phone too.** Turn on Sync to phone on your computer and scan the code with a phone on the same Wi-Fi. There's no account to create, and there are home screen widgets. To see it away from home, you can run your own server.
- **Says so when it can't read something.** Old numbers are never passed off as new. You see when they were read, what went wrong, and what to click to fix it.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/tray-dark.webp">
    <img src="docs/images/tray-light.webp" width="46%" alt="Tray panel: the headline on top, then what is left in each account">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/alert-dark.webp">
    <img src="docs/images/alert-light.webp" width="51%" alt="Notification: Claude Code is running low, 22% left, out at 17:40 at this pace, resets at 18:03, Codex can fill the gap">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/usage-dark.webp">
    <img src="docs/images/usage-light.webp" width="860" alt="Usage page: tokens over 7 days, how often you ran out, your busiest hours, and a bar chart by day">
  </picture>
  <br><sub>Design mockups of the tray panel, notifications and usage page, with sample numbers.</sub>
</p>

## Supported tools

| Tool | What you see | Where it comes from |
| --- | --- | --- |
| Claude Code | 5-hour and weekly limits | `/usage` in the official command-line version |
| Codex | 5-hour and weekly limits | The official Codex CLI, plus session logs on your computer |
| Grok | Weekly limit | `grok usage` in the official command-line version |
| GitHub Copilot | Monthly limit | The official command-line version |
| Kiro | Monthly limit | `/usage` in the official `kiro-cli` |
| MiniMax | 5-hour and weekly limits | Official API, with the subscription key from your plan |
| Kimi API | Balance | Official API, with your key |
| SiliconFlow | Balance | Official API, with your key |
| OpenRouter | Balance | Official API, with a key that has a credit limit set |
| DeepSeek | Balance | Official API, with your key |

Claude Code, Codex, Grok, GitHub Copilot and Kiro also work from inside WSL, as long as that Linux is running.

Claude Code and Codex have been tried with real accounts. The others haven't yet, so if one of them won't read, please [open an issue](../../issues).

**Several accounts:** add Claude Code, Codex or any service that uses a key more than once, for work and personal say. Each account has its own quota, trend and alerts.

## Platforms

| Platform | Status | Notes |
| --- | --- | --- |
| Windows | Built, not publicly released yet | Windows 11, or Windows 10 version 2004 and later, x64 and ARM64 |
| Mac | Built, not publicly released yet | macOS 14 and later, Apple silicon and Intel. The app isn't signed by Apple |
| Linux | Built, not publicly released yet | A package for Ubuntu 22.04, Debian 12 and later, a jar for other distros, x64 |
| Android | Built, not publicly released yet | Android 8 and later |
| iPhone | Simulator build only, not publicly released yet | Runs in the simulator on a Mac. It can't be installed on a real iPhone yet |

So far only the Windows app has been used on a real computer. The others have only run on GitHub's test machines, virtual machines and simulators, so if something looks off, please [open an issue](../../issues).

Each version follows its own platform's design guidelines, and none of them is a web page in a window. Windows uses native WinUI 3, Mac and iPhone use SwiftUI, and Android uses Jetpack Compose.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phones-dark.webp">
    <img src="docs/images/phones-light.webp" width="760" alt="Mockups of the iPhone home screen, the Android home screen and the iPhone widgets">
  </picture>
  <br><sub>The iPhone and Android apps and widgets. Design mockups with sample numbers.</sub>
</p>

## Download and install

> [!NOTE]
> There is no public download yet. The first release will be linked here. To hear about it, click **Watch** at the top of this page, choose **Custom**, and tick **Releases**.

<!-- 第一次公开发布后：删掉上面的 NOTE，再把这段注释的首尾两行去掉。步骤见 docs/开发.md
[**Download the latest version**](../../releases/latest) and pick the file for your system:

| System | File |
| --- | --- |
| Windows | `yuanque-windows-x64-VERSION-setup.exe` |
| Windows on Snapdragon | `yuanque-windows-arm64-VERSION-setup.exe` |
| Mac | `yuanque-mac-universal-VERSION.dmg` |
| Ubuntu, Debian | `yuanque-linux-x64-VERSION.deb` |
| Other Linux | `yuanque-linux-x64-VERSION.jar` |
| Android | `yuanque-android-VERSION.apk` |
| iPhone simulator | `yuanque-ios-simulator-VERSION.zip` |
-->

On Windows:

1. Run the installer. It needs no administrator rights and no extra runtime.
2. The installer isn't code-signed, so Windows may show “Windows protected your PC”. Click **More info**, then **Run anyway**.
3. Open Yuanque. It finds the tools on your computer and gives you a button for any that still need a sign-in. To look around first, click **Try it with sample data**.

The [install guide](安装说明.md) covers the other platforms, uninstalling and running your own sync server. It's in Chinese.

## Data and privacy

Yuanque has no sign-up, no analytics, no ads and no servers of ours.

- **Signing in stays with the official tools.** Claude Code, Codex and the rest report their own limits. Yuanque never sees your password and doesn't read the credentials they store.
- **Usage is counted on your computer.** Only times and token counts are taken from the session logs. Your conversations are neither kept nor uploaded.
- **API keys are kept by your system.** Windows encrypts them, Mac and iPhone put them in the keychain, and Android uses its Keystore. Linux uses your keyring, or a file only you can read if there isn't one. Each key is sent only to the service it belongs to.
- **It connects to very little.** If you add a key, it calls that service's official API. If you enter the address of your own sync server, it connects there. The official tools make their own connections as usual.
- **Phones and your server only get numbers.** That means usage, times, plan names, computer names and the names you gave, never keys or conversations. Sync to phone is off by default, and only phones that scanned your code can read from it. It uses your local network, and that link isn't encrypted.

The [developer notes](docs/开发.md#数据从哪来) list exactly what is read and how often, in Chinese.

## FAQ

<details>
<summary><b>Does checking my quota use any of it?</b></summary>

No. Checking sends no messages. One thing to know: every check leaves an empty session behind in Kiro, and Yuanque checks once an hour. If that bothers you, remove Kiro on its account page.
</details>

<details>
<summary><b>I only use the Claude desktop app or the VS Code extension. Will it work?</b></summary>

Yes. Your plan has one quota across all of them. The desktop app doesn't report it to other programs, so you need to install the official command-line Claude Code and sign in once. Yuanque has a button for that, and you never have to open it again. Only Claude subscriptions have this kind of quota. API keys don't.
</details>

<details>
<summary><b>I switched Claude Code to another provider with CC Switch. Can I still see my subscription?</b></summary>

Yuanque goes around that setting to ask for your official subscription's quota, and notes that your current chats aren't using it. If it can't get an answer, it keeps the last numbers and shows when they were read.
</details>

<details>
<summary><b>Why can't I sign in to Claude inside Yuanque?</b></summary>

Anthropic doesn't allow third-party apps to offer Claude sign-in or to collect those credentials. See [Claude Code's legal page](https://code.claude.com/docs/en/legal-and-compliance). That's why the official Claude Code handles it.
</details>

<details>
<summary><b>Why isn't Cursor, or some other tool, on the list?</b></summary>

Yuanque only reads quotas in ways the vendor officially provides. It doesn't read browser cookies, borrow login tokens saved by other programs, or call undocumented web APIs. For individual Cursor plans, Gemini CLI and a few others, we haven't found a way that meets that rule yet. When there is one, we'll add it. The [feature list](docs/功能清单.md#这一轮不做的) (in Chinese) says where each one stands.
</details>

<details>
<summary><b>How accurate are the numbers?</b></summary>

The percentages and reset times come from the tools themselves. The time you'll run out is Yuanque's estimate from your recent pace, so it changes as your pace does.
</details>

<details>
<summary><b>What does the name mean?</b></summary>

*Yuánquē* (圆缺) describes the moon growing full and waning again. Your quota does the same.
</details>

## What's new

**Next version (not released yet):** New Mac and iPhone apps, and a full redesign on Linux and Android. You can add several accounts for one tool, there are five more services and an English interface, and your phone can scan a code to see your computer's quota.

**2.0.0 (2027-01-02):** New name, a fully redesigned Windows app, a six-hour timeline, a usage page, and a page for each account.

The [changelog](CHANGELOG.md) covers every version.

## Contributing

Found a bug or missing a feature? [Open an issue](../../issues) in English or Chinese. To build the Windows app yourself, install the .NET 10 SDK and run:

```powershell
dotnet publish windows/Yuanque -c Release -r win-x64 -p:Platform=x64 -o windows/dist/x64
```

The [developer notes](docs/开发.md) explain the code layout, tests and the other platforms, in Chinese.

## License and trademarks

Yuanque is free to use and its source code is public. No license has been chosen yet. Until there is one, please open an issue and ask before you copy, modify or redistribute the code.

Yuanque is an independent project. It isn't affiliated with or endorsed by any of the companies mentioned here. Product names are trademarks of their owners.
