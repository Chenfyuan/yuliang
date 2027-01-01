<p align="center"><img src="docs/images/logo.png" width="96" alt="Yuanque のアイコン。少し欠けた円のリング"></p>

<h1 align="center">Yuanque 圆缺</h1>

<p align="center"><b>AI コーディングツールの利用枠、あとどれくらい使えるかがひと目でわかる。</b></p>

<p align="center">Yuanque は Claude Code、Codex など 10 種類のツールとサービスの残り利用枠を見守り、<br>いまのペースで何時に使い切るか、その間はどれに切り替えればいいかを教えてくれます。</p>

<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a> · <b>日本語</b> · <a href="README.ko.md">한국어</a></p>

<p align="center"><a href="#できること">機能</a> · <a href="#ダウンロードとインストール">インストール</a> · <a href="#データとプライバシー">プライバシー</a> · <a href="#よくある質問">よくある質問</a> · <a href="CHANGELOG.md">変更履歴（英語）</a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.webp">
    <img src="docs/images/overview-light.webp" width="860" alt="概要ページ。Claude Code はあと 1 時間 2 分使えて、17:40 に使い切り、18:03 にリセット。その間は Codex に切り替え。下に 6 時間分のタイムラインと 5 つのアカウントのカード。">
  </picture>
  <br><sub>「Claude Code はあと 1 時間 2 分。17:40 に使い切り、18:03 にリセット。その間は Codex へ。」<br>Windows 版のデザイン画像で、数字はサンプルです。最初の一般公開時に実際のスクリーンショットへ差し替えます。</sub>
</p>

> [!NOTE]
> アプリの画面は簡体字中国語と英語に対応しています。日本語にはまだ対応していません。

## できること

「残り 22%」で夕方まで持つでしょうか。数字だけではわかりません。Yuanque は計算まで済ませて、答えを出します。**Claude Code はあと 1 時間 2 分。17:40 に使い切り、18:03 にリセットされるので、その間は Codex へ。**

- **使い切る時刻を予測。** 直近のペースから見積もります。速く使えば早まり、手を止めれば延びます。データが足りないときは無理に予測しません。
- **次に使うツールを提案。** これから 6 時間、どのツールが使えて、どれに空白ができるかを 1 本のタイムラインで表示します。
- **なくなる前に通知。** 残り約 1 時間、残り 5%、使い切ったときに 1 回ずつ。使い切った枠が戻ったときも知らせます。
- **ふだんはタスクトレイやメニューバーに。** アイコンは残量そのままのリングで、5% になると赤くなります。クリックすれば全アカウントを確認できます。
- **使った量もわかる。** 今日、7 日間、30 日間のトークン数、よく使う時間帯、使い切った回数。現在は Claude Code と Codex が対象です。
- **スマートフォンでも見られる。** PC で「Sync to phone」をオンにして、同じ Wi-Fi につないだスマートフォンでコードを読み取るだけ。会員登録は不要で、ホーム画面のウィジェットもあります。外出先でも見たい場合は、自前のサーバーを立てられます。
- **読み取れないときは、そう伝える。** 古い数字を最新のようには見せません。いつの数字か、なぜ読み取れないか、どこを押せば直るかを表示します。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/tray-dark.webp">
    <img src="docs/images/tray-light.webp" width="46%" alt="トレイのパネル。いちばん上に結論、その下に各アカウントの残り">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/alert-dark.webp">
    <img src="docs/images/alert-light.webp" width="51%" alt="通知。Claude Code がもうすぐなくなります。残り 22%、このペースだと 17:40 に使い切り、18:03 にリセット。その間は Codex が使えます">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/usage-dark.webp">
    <img src="docs/images/usage-light.webp" width="860" alt="使用量ページ。7 日間のトークン数、使い切った回数、よく使う時間帯、日ごとの棒グラフ">
  </picture>
  <br><sub>トレイのパネル、通知、使用量ページのデザイン画像です。数字はサンプルです。</sub>
</p>

## 対応ツール

| ツール | わかること | 読み取り方 |
| --- | --- | --- |
| Claude Code | 5 時間枠と週間枠 | 公式コマンドライン版の `/usage` |
| Codex | 5 時間枠と週間枠 | 公式の Codex CLI と、PC 内のセッションログ |
| Grok | 週間枠 | 公式コマンドライン版の `grok usage` |
| GitHub Copilot | 月間枠 | 公式コマンドライン版 |
| Kiro | 月間枠 | 公式 `kiro-cli` の `/usage` |
| MiniMax | 5 時間枠と週間枠 | 公式 API。プランのサブスクリプションキーが必要 |
| Kimi API | 残高 | 公式 API。API キーが必要 |
| SiliconFlow | 残高 | 公式 API。API キーが必要 |
| OpenRouter | 残高 | 公式 API。利用上限を設定した API キーが必要 |
| DeepSeek | 残高 | 公式 API。API キーが必要 |

WSL に入れた Claude Code、Codex、Grok、GitHub Copilot、Kiro も、その Linux が起動中なら読み取れます。

Claude Code と Codex は実際のアカウントで確認済みです。ほかはまだなので、うまく読み取れないときは [issue](../../issues) で教えてください。

**複数アカウント：** Claude Code、Codex と、キーを使うサービスには、仕事用と個人用のように複数のアカウントを追加できます。残量、推移、通知はアカウントごとに分かれます。

## 対応プラットフォーム

| プラットフォーム | 状況 | 備考 |
| --- | --- | --- |
| Windows | 完成、一般公開はこれから | Windows 11、または Windows 10 バージョン 2004 以降。x64 と ARM64 |
| Mac | 完成、一般公開はこれから | macOS 14 以降。Apple シリコンと Intel の両方に対応。Apple の署名なし |
| Linux | 完成、一般公開はこれから | Ubuntu 22.04、Debian 12 以降はパッケージ、その他のディストリビューションは jar。x64 |
| Android | 完成、一般公開はこれから | Android 8 以降 |
| iPhone | シミュレーター版のみ完成、一般公開はこれから | Mac のシミュレーターで動きます。実機にはまだ入れられません |

実際の PC で使ったことがあるのは、いまのところ Windows 版だけです。ほかは GitHub のテスト用マシン、仮想マシン、シミュレーターでしか動かしていません。おかしな点があれば [issue](../../issues) で教えてください。

どのプラットフォームでも、それぞれのデザインガイドラインに沿って作っています。Web ページを包んだものではなく、Windows 版はネイティブの WinUI 3、Mac 版と iPhone 版は SwiftUI、Android 版は Jetpack Compose です。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phones-dark.webp">
    <img src="docs/images/phones-light.webp" width="760" alt="iPhone のホーム画面、Android のホーム画面、iPhone ウィジェットのデザイン画像">
  </picture>
  <br><sub>iPhone 版、Android 版とウィジェット。デザイン画像で、数字はサンプルです。</sub>
</p>

## ダウンロードとインストール

> [!NOTE]
> 一般公開のインストーラーはまだありません。最初の公開版はここに掲載します。公開を知りたい方は、ページ右上の **Watch** から **Custom** を選び、**Releases** にチェックを入れてください。

<!-- 第一次公开发布后：删掉上面的 NOTE，再把这段注释的首尾两行去掉。步骤见 docs/开发.md
[**最新版をダウンロード**](../../releases/latest)して、お使いの環境に合うファイルを選んでください。

| 環境 | ファイル |
| --- | --- |
| Windows | `yuanque-windows-x64-バージョン-setup.exe` |
| Windows（Snapdragon 搭載） | `yuanque-windows-arm64-バージョン-setup.exe` |
| Mac | `yuanque-mac-universal-バージョン.dmg` |
| Ubuntu、Debian | `yuanque-linux-x64-バージョン.deb` |
| その他の Linux | `yuanque-linux-x64-バージョン.jar` |
| Android | `yuanque-android-バージョン.apk` |
| iPhone シミュレーター | `yuanque-ios-simulator-バージョン.zip` |
-->

Windows 版の手順：

1. インストーラーをダブルクリックします。管理者権限も、追加のランタイムも不要です。
2. コード署名がないため、「Windows によって PC が保護されました」と表示されることがあります。**詳細情報**、**実行**の順に押してください。
3. Yuanque を開くと、PC 内のツールを自動で探します。ログインが必要なものにはボタンが出ます。まず雰囲気を見たいときは **Try it with sample data**（サンプルデータで試す）を押してください。

ほかのプラットフォームへのインストール、アンインストール、自前の同期サーバーについては[インストールガイド](安装说明.md)（中国語）をご覧ください。

## データとプライバシー

Yuanque に会員登録はありません。利用状況の収集も広告もなく、私たちのサーバーもありません。

- **ログインは公式ツールに任せます。** 残量は Claude Code や Codex などのツールが自分で報告したものです。Yuanque からパスワードは見えず、各ツールが保存している認証情報も読みません。
- **使用量は PC 内で集計します。** セッションログから数えるのは時刻とトークン数だけで、会話の内容は保存もアップロードもしません。
- **API キーは OS に預けます。** Windows では標準の暗号化、Mac と iPhone ではキーチェーン、Android では Keystore を使います。Linux ではキーリングに入れ、ないときは本人だけが読めるファイルに保存します。キーの送信先は、そのサービスだけです。
- **通信先はごくわずかです。** キーを登録したサービスの公式 API と、アドレスを入力した場合の自前の同期サーバーだけです。公式ツール自身の通信は、各ツールの動作によります。
- **スマートフォンとサーバーに届くのは数字だけです。** 使用量、時刻、プラン名、PC の名前、自分で付けた名前で、キーや会話は含みません。「Sync to phone」は最初はオフで、コードを読み取ったスマートフォンだけが読めます。通信は LAN 内で行われ、暗号化はされません。

何をどの頻度で読んでいるかは、[開発者向けメモ](docs/开发.md#数据从哪来)（中国語）にすべて書いてあります。

## よくある質問

<details>
<summary><b>残量を調べると、利用枠を消費しますか？</b></summary>

しません。確認のためにメッセージを送ることはありません。ただし Kiro では、確認のたびに空のセッションが 1 つ残ります。Yuanque が確認するのは 1 時間に 1 回です。気になる場合は、Kiro のアカウントページから削除してください。
</details>

<details>
<summary><b>Claude のデスクトップアプリや VS Code 拡張機能しか使っていません。それでも使えますか？</b></summary>

使えます。プランの利用枠は共通です。デスクトップアプリは残量を外部に公開していないため、公式のコマンドライン版 Claude Code を入れて、一度だけログインする必要があります。Yuanque のボタンから進められ、その後は開かなくてかまいません。この利用枠があるのは Claude のサブスクリプションだけで、API キーにはありません。
</details>

<details>
<summary><b>CC Switch などで別のプロバイダーに切り替えていても、サブスクリプションの残量は見られますか？</b></summary>

Yuanque はその設定を避けて、公式サブスクリプションの残量を確認します。あわせて、いまの会話ではその枠を使っていないことも表示します。確認できなかったときは前回の数字を残し、いつのものかを示します。
</details>

<details>
<summary><b>Yuanque の中で Claude にログインできないのはなぜですか？</b></summary>

Anthropic は、第三者のアプリが Claude のログインを提供することも、認証情報を集めることも認めていません（[Claude Code の法務ページ](https://code.claude.com/docs/en/legal-and-compliance)）。そのため、ログインは公式の Claude Code が行います。
</details>

<details>
<summary><b>Cursor など、対応していないツールがあるのはなぜですか？</b></summary>

Yuanque は、提供元が公式に用意した方法でしか残量を読みません。ブラウザーの Cookie を読むことも、ほかのアプリが保存したログイントークンを使うことも、非公開の Web API を呼ぶこともありません。個人向けの Cursor や Gemini CLI などは、この条件を満たす方法がまだ見つかっていません。見つかりしだい対応します。各サービスの状況は[機能一覧](docs/功能清单.md#这一轮不做的)（中国語）にあります。
</details>

<details>
<summary><b>数字は正確ですか？</b></summary>

残りのパーセントとリセット時刻は、各ツールが報告した値です。使い切る時刻は Yuanque が直近のペースから見積もったもので、ペースが変われば予測も変わります。
</details>

<details>
<summary><b>名前の意味は？</b></summary>

「圆缺」（ユエンチュエ）は月の満ち欠けのことです。利用枠も、満ちては欠け、また満ちます。
</details>

## 更新情報

**次のバージョン（未公開）：** Mac 版と iPhone 版が加わり、Linux 版と Android 版を一新しました。1 つのツールに複数のアカウントを追加でき、対応サービスが 5 つ増え、英語の画面も選べます。スマートフォンでコードを読み取れば、PC の残量を見られます。

**2.0.0（2027-01-02）：** 名前を変更し、Windows 版の画面を一新しました。6 時間のタイムライン、使用量ページ、アカウントごとのページが加わりました。

各バージョンの変更点は[変更履歴](CHANGELOG.md)（英語）をご覧ください。

## 開発に参加する

不具合や要望は [issue](../../issues) へどうぞ。英語か中国語だと助かります。Windows 版を自分でビルドするには、.NET 10 SDK を入れて次を実行します。

```powershell
dotnet publish windows/Yuanque -c Release -r win-x64 -p:Platform=x64 -o windows/dist/x64
```

コードの構成、テスト、ほかのプラットフォームのビルド方法は[開発者向けメモ](docs/开发.md)（中国語）にあります。

## ライセンスと商標

Yuanque は無料で使え、ソースコードも公開しています。ライセンスはまだ決まっていません。決まるまでは、コードの複製、改変、再配布の前に issue でひとこと相談してください。

Yuanque は独立したプロジェクトで、ここに挙げた各社とは関係がなく、承認も受けていません。製品名は各社の商標です。
