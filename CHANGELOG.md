# Changelog

**English** · [简体中文](CHANGELOG.zh-CN.md)

What changed in each version, newest first. Dates are in Singapore time.

Versions up to 2.0.0 are trial builds from before the first public release, so there is no public download for them. In 1.0.0 and 1.0.1 the app was called 余量 (Yuliang).

## [Unreleased]

### Added

- **Several accounts:** sign in to the same tool more than once, for work and personal say, and see each quota, trend and alert separately. The official programs handle the sign-in for Claude Code and Codex. For services that use a key, just add another one.
- **More services:** MiniMax, Grok, GitHub Copilot, the Kimi API and SiliconFlow. Each one is read the official way, but none has been tried with a real account yet.
- **English:** the app follows your system language, and you can change it in Settings. If you upgrade from a version that only had Chinese, it stays in Chinese.
- **Sync to phone (Windows, Mac, Linux):** turn it on in Settings, scan the code with a phone on the same Wi-Fi, and see this computer's quota there, with no server to set up. It's off by default, and you can disconnect any phone. The Android app can scan it: turn on Send from your computer on the Claude Code or Codex page. The transfer isn't encrypted yet.
- **Your own server:** connect with its address and a 10-character pairing code instead of copying a long token. Several accounts, token usage and the reasons a quota can't be read now sync too.
- **Linux:** a complete redesign in the style of GNOME, with the same overview, usage page, account pages and first-launch guide as on Windows. Claude Code no longer needs a status line change to be read, and the app can tell when you've switched provider with a tool like CC Switch.
- **Linux:** the package now supports Ubuntu 22.04, Debian 12 and later. Notifications, the tray icon and light or dark mode follow your desktop.
- **Android:** a complete redesign that doesn't need a computer. It opens on a list of services: pick one, get a key from its website, paste it, and the phone checks it on its own. It works with 21 services. Coding plans: GitHub Copilot, GLM, Kimi Code, MiniMax, Xiaomi MiMo, Ollama Cloud and NanoGPT. Balances: DeepSeek, OpenRouter, the Kimi API, SiliconFlow (international), StepFun, PPIO, Novita AI, Vercel AI Gateway, DeepInfra, Kilo and Poe. Also relay sites built on New API, APIYI and Firecrawl. You can search the list, and each page shows the exact address your key is sent to.
- **Android:** for prepaid balances, see how long they'll last at the pace of the last 7 days, and how much you've spent.
- **Android:** the overview is now made of cards. The most urgent account gets a full row, with when it runs out and what to use meanwhile. Every other account has a card of its own that shows what's left, and the whole card changes color when it's running out. Hold a card to drag it somewhere else. Tablets fit several in a row.
- **Android:** the overview leads with the most urgent thing: what runs out within a day, when, and what to use meanwhile. It says you're fine only when nothing is.
- **Android:** a desk display. Stand your phone on its charger and it shows when you'll run out in large type. You can also set it as the system screen saver. To protect the screen, it shifts a little every minute and dims at night.
- **Android:** paste a key and Yuanque tells which service it's for. It works that out on your phone, without trying the key anywhere, and asks you when it isn't sure.
- **Android:** Kilo signs in on its own website, no key needed. The page opens in your browser and asks for one permission, to read your balance. A sign-in lasts up to 90 days, and you're told before it ends.
- **Android:** trends for 12 hours, 7 days and 30 days, and an export to a spreadsheet file with no keys in it.
- **Android:** put your accounts in the order you like. Widgets and the desk display follow it.
- **Android:** a reminder before a plan renews, so you don't forget to cancel. You enter the date yourself, choose monthly or yearly renewal, and say how many days ahead to be told. It stays on your phone.
- **Android:** hold the app icon to refresh, add an account or open the desk display. With the fingerprint lock on, you still unlock first.
- **Android:** move to a new phone without entering every key again: set a password, export an encrypted backup, and restore it there. Yuanque doesn't keep the password, so the backup can't be opened without it.
- **Android:** you can ask for your fingerprint to open Yuanque, and hide balances. With the lock on, amounts in widgets, notifications and the screen saver are hidden too.
- **Android:** the overview tells you when a new version is out. It checks the version number on GitHub once a day, sends no data, and can be turned off.
- **Android:** weekly and monthly limits are split by day, so you see how much you can freely use today. Use more today and there's less tomorrow. You can leave out weekends.
- **Android:** choose your own alerts: an early one at the level you pick, plenty left before a reset, today's share used up, or a balance below an amount. You can also set quiet hours at night.
- **Android:** a network log shows when Yuanque connected to which address and whether it worked. It stays on your phone for 7 days, never includes keys, and can be cleared.
- **Android:** you get one alert when a key stops working. You can also allow background refresh with one tap, so checks keep running when your phone saves battery. It's optional.
- **Android:** Claude Code and Codex don't let other apps check limits from a phone. Their pages explain why and open the official usage page.
- **Android:** four home screen widgets that look like the cards in the app: quota cards, one account, the next 6 hours, and all accounts. They can show time left, percent left, or what you can use today, with the time the numbers were read and the reason when they can't be. There's a Quick Settings tile too.
- **Android:** when you're running low, tap Watch until reset and the countdown stays in your notifications. On Android 16 and later it's also on the lock screen and in the status bar.
- **Mac:** a new native app. The ring in the menu bar shows how long you have left, and a click lists every tool. The window has an overview, your usage and a trend for each account, and there are desktop widgets in three sizes.
- **iPhone:** see your quota in the app, in widgets, on the Lock Screen and in Control Center. Watch until reset counts down on the Lock Screen and in the Dynamic Island. Without an Apple developer account it only runs in the simulator on a Mac for now, and it hasn't been tried on a real iPhone.

## [2.0.0] - 2027-01-02

A new name and a fully redesigned Windows app. Open it and you know how long you have left and what to switch to.

### Added

- **The next six hours:** a timeline on the overview shows when each tool runs out and when it comes back.
- **Usage page:** tokens used today, over 7 days and over 30 days, your busiest hours, and how often you ran out. Covers Claude Code and Codex so far, counted entirely on your computer.
- **A page for each account:** see its trend, turn off its alerts, or hide it from the overview.
- **First launch:** the app finds the tools on your computer and gives you a button for any that still need a sign-in. You can also look around with sample data first.
- **Knows when you've switched provider:** after you move Claude Code to another provider with a tool like CC Switch, the app still asks for your official subscription's quota, and notes that your current chats aren't using it.

### Improved

- **Better-timed alerts:** the first alert used to come at 20% left. It now comes when you have about an hour left at your current pace, and it says when you'll run out.
- **Plan names:** cards show Pro, Max or Plus when the tool reports it.
- **Upgrading from 余量:** install over it. Your settings, history, API keys and Claude Code connection stay, and the old program is removed for you.

## [1.0.1] - 2027-01-02

People who only use the Claude desktop app can now see their Claude Code quota too.

### Added

- **A new way to read Claude Code:** the official command-line version reports the quota itself, every 5 minutes. It costs no quota, and you no longer have to change your status line.
- **Install and sign in with one button:** the home page offers it when an official tool is missing or signed out.

### Improved

- The home page explains why a tool has no numbers and lets you fix it there, instead of leaving a large empty area.

### Fixed

- Uneven margins, and title bar buttons in the wrong place at 125% and 150% display scaling.

## [1.0.0] - 2027-01-02

The first version you could install, then called 余量.

### Added

- **Quotas:** what's left in Claude Code, Codex and Kiro, when it resets, when you'll run out at your current pace, and what to switch to.
- **Balances:** add an API key to see your OpenRouter and DeepSeek balance.
- **Alerts:** one notification at 20% left, at 5%, when you run out, and when the quota is back.
- **Tray:** the icon is a ring that shows how much is left. Click it for everything. The app can start with Windows.
- **WSL:** reads tools installed inside WSL, and never wakes it up just to check.
- **Several devices:** run your own server and see the same numbers on all your computers.
- **Android and Linux:** early versions with the old design. New ones are in the works.
