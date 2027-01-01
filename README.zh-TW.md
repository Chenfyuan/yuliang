<p align="center"><img src="docs/images/logo.png" width="96" alt="圓缺的圖示：一個沒畫滿的圓環"></p>

<h1 align="center">圓缺</h1>

<p align="center"><b>AI 寫程式工具的額度還能用多久，抬頭就知道。</b></p>

<p align="center">圓缺幫你盯著 Claude Code、Codex 等 10 種工具和服務的剩餘額度，<br>告訴你照現在的速度幾點用完，中間先換哪一個。</p>

<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <b>繁體中文</b> · <a href="README.ja.md">日本語</a> · <a href="README.ko.md">한국어</a></p>

<p align="center"><a href="#它能做什麼">功能</a> · <a href="#下載與安裝">安裝</a> · <a href="#資料與隱私">隱私</a> · <a href="#常見問題">常見問題</a> · <a href="CHANGELOG.zh-CN.md">更新說明（簡體）</a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.webp">
    <img src="docs/images/overview-light.webp" width="860" alt="總覽頁：Claude Code 還能用 1 小時 2 分，17:40 用完，18:03 重置，中間先換 Codex。下面是接下來 6 小時的時間軸和五個帳號的卡片。">
  </picture>
  <br><sub>Windows 版的設計圖，數字是範例。正式發布時會換成實際截圖。</sub>
</p>

> [!NOTE]
> App 的介面有簡體中文和英文，還沒有繁體中文。

## 它能做什麼

「還剩 22%」夠不夠撐到下班？光看這個數字看不出來。圓缺幫你算好，直接講結論：**Claude Code 還能用 1 小時 2 分，17:40 用完，18:03 重置，中間先換 Codex。**

- **算出幾點用完。** 依照你最近的使用速度估算，用得快就提前，停下來就往後延。資料不夠時不會亂猜。
- **告訴你先換哪一個。** 接下來 6 小時哪個工具還有額度、哪個會中斷，都畫在一條時間軸上。
- **快用完時提醒。** 大約剩 1 小時、只剩 5%、用完時各通知一次。用完的額度回來了，也會說一聲。
- **平常待在系統匣或選單列。** 圖示就是一個圓環，剩多少畫多少，剩 5% 時變紅。點開就能看到所有帳號。
- **看得到用了多少。** 今天、7 天、30 天用了多少 token，哪個時段最忙，用完過幾次。目前統計 Claude Code 和 Codex。
- **手機上也看得到。** 在電腦上打開「同步到手機」，連著同一個 Wi-Fi 的手機掃一下就行，不用註冊。桌面上還能放小工具。想在外面也看得到，可以自己架一個後端。
- **讀不到就直說。** 不拿舊數字充數：會寫明數字是幾點讀到的、為什麼讀不到、點哪裡可以解決。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/tray-dark.webp">
    <img src="docs/images/tray-light.webp" width="46%" alt="系統匣面板：一句話的結論，下面是每個帳號的剩餘額度">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/alert-dark.webp">
    <img src="docs/images/alert-light.webp" width="51%" alt="通知：Claude Code 快用完了，剩 22%，照現在的速度 17:40 用完，18:03 重置，中間可以先換 Codex">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/usage-dark.webp">
    <img src="docs/images/usage-light.webp" width="860" alt="用量頁：7 天的 token 用量、用完過幾次、最忙的時段，以及每天的長條圖">
  </picture>
  <br><sub>系統匣面板、通知和用量頁的設計圖，數字是範例。</sub>
</p>

## 支援的工具

| 工具 | 看得到什麼 | 怎麼讀 |
| --- | --- | --- |
| Claude Code | 5 小時額度、每週額度 | 官方終端機版自己的 `/usage` |
| Codex | 5 小時額度、每週額度 | 官方 Codex CLI，加上電腦裡的工作階段記錄 |
| Grok | 每週額度 | 官方終端機版的 `grok usage` |
| GitHub Copilot | 每月額度 | 官方終端機版 |
| Kiro | 每月額度 | 官方 `kiro-cli` 的 `/usage` |
| MiniMax | 5 小時額度、每週額度 | 官方 API，要填方案的訂閱金鑰 |
| Kimi API | 餘額 | 官方 API，要填金鑰 |
| SiliconFlow | 餘額 | 官方 API，要填金鑰 |
| OpenRouter | 餘額 | 官方 API，要填金鑰，而且這把金鑰要設過額度上限 |
| DeepSeek | 餘額 | 官方 API，要填金鑰 |

裝在 WSL 裡的 Claude Code、Codex、Grok、GitHub Copilot 和 Kiro 也讀得到，只要那個 Linux 正開著。

Claude Code 和 Codex 已經用真實帳號試過。其他幾家還沒有，讀不出來的話，請[開個 issue](../../issues) 告訴我們。

**多個帳號：** Claude Code、Codex 和填金鑰的服務都能加多個帳號，例如公司的和自己的，額度、走勢和提醒分開算。

## 支援的平台

| 平台 | 進度 | 說明 |
| --- | --- | --- |
| Windows | 已完成，尚未公開發布 | Windows 11，或 Windows 10 2004 以上，x64 和 ARM64 |
| Mac | 已完成，尚未公開發布 | macOS 14 以上，Apple 晶片和 Intel 都能用。安裝檔沒有 Apple 簽章 |
| Linux | 已完成，尚未公開發布 | Ubuntu 22.04、Debian 12 以上有安裝檔，其他發行版用 jar，x64 |
| Android | 已完成，尚未公開發布 | Android 8 以上 |
| iPhone | 模擬器版已完成，尚未公開發布 | 只能在 Mac 的模擬器裡打開，暫時裝不到實機上 |

目前只有 Windows 版在真的電腦上用過。其他幾個只在 GitHub 的測試機器、虛擬機和模擬器上跑過，用起來不對勁的話，請[開個 issue](../../issues) 告訴我們。

每個平台都照它自己的設計規範來做，不是把網頁包成 App：Windows 版是原生的 WinUI 3，Mac 和 iPhone 版用 SwiftUI，Android 版用 Jetpack Compose。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phones-dark.webp">
    <img src="docs/images/phones-light.webp" width="760" alt="iPhone 首頁、Android 首頁和 iPhone 小工具的設計圖">
  </picture>
  <br><sub>iPhone 版、Android 版和桌面小工具。設計圖，數字是範例。</sub>
</p>

## 下載與安裝

> [!NOTE]
> 目前還沒有公開的安裝檔，第一個公開版本會放在這裡。想第一時間知道，可以點儲存庫右上角的 **Watch**，選 **Custom**，再勾選 **Releases**。

<!-- 第一次公开发布后：删掉上面的 NOTE，再把这段注释的首尾两行去掉。步骤见 docs/开发.md
[**下載最新版**](../../releases/latest)，依系統選檔案：

| 系統 | 檔案 |
| --- | --- |
| Windows | `yuanque-windows-x64-版本號-setup.exe` |
| Windows，Snapdragon 處理器 | `yuanque-windows-arm64-版本號-setup.exe` |
| Mac | `yuanque-mac-universal-版本號.dmg` |
| Ubuntu、Debian | `yuanque-linux-x64-版本號.deb` |
| 其他 Linux | `yuanque-linux-x64-版本號.jar` |
| Android | `yuanque-android-版本號.apk` |
| iPhone 模擬器 | `yuanque-ios-simulator-版本號.zip` |
-->

Windows 版這樣裝：

1. 按兩下安裝檔。不需要系統管理員權限，也不用另外裝執行環境。
2. 安裝檔沒有程式碼簽章，Windows 可能跳出藍色的「Windows 已保護您的電腦」。點 **其他資訊**，再點 **仍要執行**。
3. 打開圓缺，它會自己找電腦裡的工具。還沒登入的，會有按鈕帶著你做。想先看看樣子，點 **先用示例数据看看**。

更詳細的步驟、其他平台怎麼裝、怎麼解除安裝、怎麼自架同步後端，請看[安裝說明](安装说明.md)（簡體中文）。

## 資料與隱私

圓缺不用註冊，沒有統計、沒有廣告，也沒有我們的伺服器。

- **登入交給官方工具。** 額度是 Claude Code、Codex 這些工具自己報出來的。圓缺看不到你的密碼，也不讀取它們存的登入憑證。
- **用量在你的電腦上算。** 只從工作階段記錄裡數時間和 token，對話內容不保存，也不上傳。
- **金鑰交給系統保管。** Windows 上用系統內建的加密，Mac 和 iPhone 上放進鑰匙圈，Android 上用 Keystore，Linux 上放進金鑰圈，沒有金鑰圈時存成只有你能讀的檔案。每把金鑰只送到它自己那一家服務。
- **連線只有這幾處。** 填了哪一家的金鑰，就只連那一家的官方 API；填了位址，才連你自己架的同步後端。官方工具自己怎麼連線，由它們決定。
- **手機和後端只收到數字。** 也就是用量、時間、方案名稱、電腦名稱和你取的名字，沒有金鑰和對話。「同步到手機」預設是關的，只有掃過碼的手機能來讀，走的是區域網路，這一段沒有加密。

每一項實際讀了什麼、多久讀一次，寫在[開發說明](docs/开发.md#数据从哪来)裡（簡體中文）。

## 常見問題

<details>
<summary><b>查額度會用掉額度嗎？</b></summary>

不會，查的時候不會送出訊息。有一點要留意：Kiro 每查一次，會在它那邊留下一個空的工作階段，圓缺每小時查一次。介意的話，在 Kiro 的帳號頁裡移除它。
</details>

<details>
<summary><b>我只用 Claude 桌面 App 或 VS Code 擴充功能，看得到額度嗎？</b></summary>

看得到，方案額度是同一份。桌面 App 不會對外報額度，所以要裝一次官方的 Claude Code 終端機版並登入，圓缺裡有按鈕帶著做，之後不用再打開它。只有 Claude 訂閱有這種額度，用 API 金鑰的沒有。
</details>

<details>
<summary><b>我用 CC Switch 之類換到別的供應商，還看得到訂閱額度嗎？</b></summary>

圓缺會繞過那份設定，去問你官方訂閱的額度，同時寫明現在的對話不會用到它。真的問不到時，會留著上次的數字，並寫明是幾點讀到的。
</details>

<details>
<summary><b>為什麼不能直接在圓缺裡登入 Claude 帳號？</b></summary>

Anthropic 不允許第三方應用程式提供 Claude 帳號登入，也不允許收集登入憑證，請看 [Claude Code 的法律與合規頁](https://code.claude.com/docs/en/legal-and-compliance)。所以登入由官方的 Claude Code 自己完成。
</details>

<details>
<summary><b>為什麼沒有 Cursor，或者別的某個工具？</b></summary>

圓缺只用官方提供的讀法：不讀瀏覽器 Cookie，不拿別的程式存的登入權杖，也不用沒公開的網頁介面。Cursor 個人版、Gemini CLI 這些，我們還沒找到符合這個原則的辦法。有了就會加，每一家查到哪一步，寫在[功能清單](docs/功能清单.md#这一轮不做的)裡（簡體中文）。
</details>

<details>
<summary><b>這些數字準嗎？</b></summary>

剩餘百分比和重置時間是各家工具自己報的。「幾點用完」是圓缺依照最近的速度估的，你用得快慢變了，它也會跟著變。
</details>

<details>
<summary><b>為什麼叫圓缺？</b></summary>

額度像月亮，圓了又缺，缺了又圓。
</details>

## 更新說明

**下一版（尚未發布）：** 加了 Mac 版和 iPhone 版，Linux 版和 Android 版全部重做。同一個工具可以有多個帳號，多了五家服務和英文介面，手機掃碼就能看電腦上的額度。

**2.0.0（2027-01-02）：** 改名圓缺，Windows 版介面全部重做，加了 6 小時時間軸、用量頁和每個帳號自己的頁面。

每個版本改了什麼，請看[更新說明](CHANGELOG.zh-CN.md)（簡體中文）。

## 一起做

遇到問題或想要某個功能，[開個 issue](../../issues) 就行，中文英文都可以。想自己編譯，裝好 .NET 10 SDK 後執行：

```powershell
dotnet publish windows/Yuanque -c Release -r win-x64 -p:Platform=x64 -o windows/dist/x64
```

程式碼怎麼分、怎麼測試、其他平台怎麼編譯，請看[開發說明](docs/开发.md)（簡體中文）。

## 授權與商標

圓缺免費使用，原始碼公開。授權條款還沒有定，在定下來之前，要複製、修改或再散布這些程式碼，請先開個 issue 問一聲。

圓缺是獨立開發的，和文中提到的各家公司都沒有關係，也沒有得到它們的認可。文中的產品名稱是各自公司的商標。
