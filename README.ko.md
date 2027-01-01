<p align="center"><img src="docs/images/logo.png" width="96" alt="Yuanque 아이콘: 조금 덜 찬 고리"></p>

<h1 align="center">Yuanque 圆缺</h1>

<p align="center"><b>AI 코딩 도구를 앞으로 얼마나 더 쓸 수 있는지 한눈에.</b></p>

<p align="center">Yuanque는 Claude Code, Codex 등 도구와 서비스 10가지의 남은 한도를 지켜보다가<br>지금 속도라면 몇 시에 다 쓰는지, 그동안 무엇으로 바꾸면 되는지 알려 줍니다.</p>

<p align="center"><a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a> · <a href="README.ja.md">日本語</a> · <b>한국어</b></p>

<p align="center"><a href="#무엇을-해-주나요">기능</a> · <a href="#다운로드와-설치">설치</a> · <a href="#데이터와-개인정보">개인정보</a> · <a href="#자주-묻는-질문">자주 묻는 질문</a> · <a href="CHANGELOG.md">변경 내역(영어)</a></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/overview-dark.webp">
    <img src="docs/images/overview-light.webp" width="860" alt="개요 화면. Claude Code는 1시간 2분 더 쓸 수 있고 17:40에 소진, 18:03에 초기화되며 그동안은 Codex로 바꾸면 됩니다. 아래에는 6시간 타임라인과 계정 카드 다섯 개가 있습니다.">
  </picture>
  <br><sub>“Claude Code 1시간 2분 남음. 17:40에 소진, 18:03에 초기화. 그동안은 Codex로.”<br>Windows 버전의 디자인 시안이며 숫자는 예시입니다. 첫 공개 버전이 나오면 실제 스크린샷으로 바꿉니다.</sub>
</p>

> [!NOTE]
> 앱 화면은 중국어 간체와 영어를 지원합니다. 한국어는 아직 지원하지 않습니다.

## 무엇을 해 주나요

‘22% 남음’이면 퇴근할 때까지 버틸 수 있을까요? 숫자만 봐서는 알기 어렵습니다. Yuanque는 계산까지 끝내고 결론을 말해 줍니다. **Claude Code는 1시간 2분 더 쓸 수 있습니다. 17:40에 다 쓰고 18:03에 초기화되니, 그동안은 Codex로 바꾸세요.**

- **언제 다 쓰는지 예측합니다.** 최근 사용 속도로 계산합니다. 빨리 쓰면 앞당겨지고, 멈추면 뒤로 밀립니다. 데이터가 부족하면 억지로 추측하지 않습니다.
- **다음에 쓸 도구를 알려 줍니다.** 앞으로 6시간 동안 어떤 도구를 쓸 수 있고 어디에 공백이 생기는지 타임라인 하나로 보여 줍니다.
- **다 쓰기 전에 알림을 보냅니다.** 약 1시간 남았을 때, 5% 남았을 때, 다 썼을 때 한 번씩 알립니다. 다 쓴 한도가 돌아와도 알려 줍니다.
- **평소에는 트레이나 메뉴 막대에 있습니다.** 아이콘은 남은 만큼 채워진 고리이고, 5%가 되면 빨갛게 바뀝니다. 누르면 모든 계정이 보입니다.
- **얼마나 썼는지도 보입니다.** 오늘, 7일, 30일 동안 쓴 토큰과 가장 바쁜 시간대, 한도를 다 쓴 횟수를 보여 줍니다. 지금은 Claude Code와 Codex만 집계합니다.
- **휴대폰에서도 볼 수 있습니다.** 컴퓨터에서 ‘Sync to phone’을 켜고 같은 Wi-Fi에 연결된 휴대폰으로 코드를 스캔하면 됩니다. 가입은 필요 없고 홈 화면 위젯도 있습니다. 밖에서도 보고 싶다면 서버를 직접 운영할 수 있습니다.
- **읽지 못하면 그대로 말합니다.** 오래된 숫자를 새것처럼 보여 주지 않습니다. 언제 읽은 숫자인지, 왜 못 읽었는지, 어디를 누르면 해결되는지 알려 줍니다.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/tray-dark.webp">
    <img src="docs/images/tray-light.webp" width="46%" alt="트레이 패널: 맨 위에 결론 한 줄, 그 아래에 계정별 남은 한도">
  </picture>
  &nbsp;
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/alert-dark.webp">
    <img src="docs/images/alert-light.webp" width="51%" alt="알림: Claude Code를 거의 다 썼습니다. 22% 남음, 지금 속도라면 17:40에 소진, 18:03에 초기화, 그동안은 Codex 사용 가능">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/usage-dark.webp">
    <img src="docs/images/usage-light.webp" width="860" alt="사용량 화면: 7일간 토큰 사용량, 한도를 다 쓴 횟수, 가장 바쁜 시간대, 날짜별 막대그래프">
  </picture>
  <br><sub>트레이 패널, 알림, 사용량 화면의 디자인 시안입니다. 숫자는 예시입니다.</sub>
</p>

## 지원하는 도구

| 도구 | 볼 수 있는 것 | 읽는 방법 |
| --- | --- | --- |
| Claude Code | 5시간 한도, 주간 한도 | 공식 명령줄 버전의 `/usage` |
| Codex | 5시간 한도, 주간 한도 | 공식 Codex CLI와 컴퓨터에 있는 세션 로그 |
| Grok | 주간 한도 | 공식 명령줄 버전의 `grok usage` |
| GitHub Copilot | 월간 한도 | 공식 명령줄 버전 |
| Kiro | 월간 한도 | 공식 `kiro-cli`의 `/usage` |
| MiniMax | 5시간 한도, 주간 한도 | 공식 API. 요금제의 구독 키 필요 |
| Kimi API | 잔액 | 공식 API. API 키 필요 |
| SiliconFlow | 잔액 | 공식 API. API 키 필요 |
| OpenRouter | 잔액 | 공식 API. 사용 한도를 설정한 API 키 필요 |
| DeepSeek | 잔액 | 공식 API. API 키 필요 |

WSL에 설치한 Claude Code, Codex, Grok, GitHub Copilot, Kiro도 해당 Linux가 켜져 있으면 읽을 수 있습니다.

Claude Code와 Codex는 실제 계정으로 확인했습니다. 나머지는 아직이니, 읽히지 않으면 [이슈](../../issues)로 알려 주세요.

**여러 계정:** Claude Code, Codex와 키를 쓰는 서비스에는 회사용과 개인용처럼 계정을 여러 개 추가할 수 있습니다. 한도, 추이, 알림은 계정마다 따로 계산합니다.

## 지원하는 플랫폼

| 플랫폼 | 상태 | 참고 |
| --- | --- | --- |
| Windows | 완성, 아직 공개 전 | Windows 11 또는 Windows 10 버전 2004 이상, x64와 ARM64 |
| Mac | 완성, 아직 공개 전 | macOS 14 이상, Apple Silicon과 Intel 모두 지원. Apple 서명 없음 |
| Linux | 완성, 아직 공개 전 | Ubuntu 22.04, Debian 12 이상은 패키지, 다른 배포판은 jar, x64 |
| Android | 완성, 아직 공개 전 | Android 8 이상 |
| iPhone | 시뮬레이터용만 완성, 아직 공개 전 | Mac의 시뮬레이터에서만 열 수 있고, 실제 기기에는 아직 설치할 수 없음 |

지금까지 실제 컴퓨터에서 써 본 것은 Windows 버전뿐입니다. 나머지는 GitHub의 테스트 장비, 가상 머신, 시뮬레이터에서만 실행해 보았습니다. 이상한 점이 있으면 [이슈](../../issues)로 알려 주세요.

플랫폼마다 그 플랫폼의 디자인 지침을 따르며, 웹 페이지를 감싼 앱이 아닙니다. Windows 버전은 네이티브 WinUI 3, Mac과 iPhone 버전은 SwiftUI, Android 버전은 Jetpack Compose로 만들었습니다.

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/phones-dark.webp">
    <img src="docs/images/phones-light.webp" width="760" alt="iPhone 홈 화면, Android 홈 화면, iPhone 위젯 디자인 시안">
  </picture>
  <br><sub>iPhone, Android 앱과 위젯입니다. 디자인 시안이며 숫자는 예시입니다.</sub>
</p>

## 다운로드와 설치

> [!NOTE]
> 아직 공개된 설치 파일이 없습니다. 첫 공개 버전은 여기에 올라옵니다. 소식을 바로 받으려면 페이지 오른쪽 위의 **Watch**를 누르고 **Custom**을 고른 다음 **Releases**에 체크하세요.

<!-- 第一次公开发布后：删掉上面的 NOTE，再把这段注释的首尾两行去掉。步骤见 docs/开发.md
[**최신 버전 다운로드**](../../releases/latest)에서 사용하는 시스템에 맞는 파일을 고르세요.

| 시스템 | 파일 |
| --- | --- |
| Windows | `yuanque-windows-x64-버전-setup.exe` |
| Windows(Snapdragon) | `yuanque-windows-arm64-버전-setup.exe` |
| Mac | `yuanque-mac-universal-버전.dmg` |
| Ubuntu, Debian | `yuanque-linux-x64-버전.deb` |
| 다른 Linux | `yuanque-linux-x64-버전.jar` |
| Android | `yuanque-android-버전.apk` |
| iPhone 시뮬레이터 | `yuanque-ios-simulator-버전.zip` |
-->

Windows에서는 이렇게 설치합니다.

1. 설치 파일을 두 번 클릭합니다. 관리자 권한이나 별도의 런타임은 필요 없습니다.
2. 코드 서명이 없어서 ‘Windows의 PC 보호’ 창이 뜰 수 있습니다. **추가 정보**를 누른 다음 **실행**을 누르세요.
3. Yuanque를 열면 컴퓨터에 있는 도구를 알아서 찾습니다. 로그인이 필요한 도구에는 버튼이 나옵니다. 먼저 둘러보고 싶다면 **Try it with sample data**(예시 데이터로 보기)를 누르세요.

다른 플랫폼에 설치하는 방법, 제거 방법, 직접 운영하는 동기화 서버는 [설치 안내](安装说明.md)(중국어)에 있습니다.

## 데이터와 개인정보

Yuanque는 가입이 필요 없고, 통계 수집도 광고도 없으며, 저희가 운영하는 서버도 없습니다.

- **로그인은 공식 도구가 맡습니다.** 남은 한도는 Claude Code, Codex 같은 도구가 직접 알려 준 값입니다. Yuanque는 비밀번호를 볼 수 없고, 각 도구가 저장한 로그인 정보도 읽지 않습니다.
- **사용량은 내 컴퓨터에서 계산합니다.** 세션 로그에서 시간과 토큰 수만 셉니다. 대화 내용은 저장하지도, 업로드하지도 않습니다.
- **API 키는 운영체제에 맡깁니다.** Windows에서는 기본 암호화, Mac과 iPhone에서는 키체인, Android에서는 Keystore를 씁니다. Linux에서는 키링에 넣고, 키링이 없으면 본인만 읽을 수 있는 파일에 저장합니다. 키는 해당 서비스에만 보냅니다.
- **연결하는 곳이 거의 없습니다.** 키를 넣은 서비스의 공식 API, 그리고 주소를 넣었을 때의 내 동기화 서버가 전부입니다. 공식 도구가 스스로 하는 통신은 각 도구에 달려 있습니다.
- **휴대폰과 서버는 숫자만 받습니다.** 사용량, 시각, 요금제 이름, 컴퓨터 이름, 직접 붙인 이름이며 키와 대화는 들어가지 않습니다. ‘Sync to phone’은 처음에는 꺼져 있고, 코드를 스캔한 휴대폰만 읽을 수 있습니다. 로컬 네트워크를 쓰며 이 구간은 암호화되지 않습니다.

무엇을 얼마나 자주 읽는지는 [개발 문서](docs/开发.md#数据从哪来)(중국어)에 모두 적어 두었습니다.

## 자주 묻는 질문

<details>
<summary><b>한도를 확인하면 한도가 줄어드나요?</b></summary>

아니요. 확인할 때 메시지를 보내지 않습니다. 다만 Kiro는 확인할 때마다 빈 세션이 하나씩 남고, Yuanque는 한 시간에 한 번 확인합니다. 신경 쓰인다면 Kiro 계정 화면에서 제거하세요.
</details>

<details>
<summary><b>Claude 데스크톱 앱이나 VS Code 확장만 쓰는데, 그래도 되나요?</b></summary>

됩니다. 요금제 한도는 모두 같이 씁니다. 데스크톱 앱은 한도를 외부에 알려 주지 않기 때문에, 공식 명령줄 버전 Claude Code를 설치하고 한 번 로그인해야 합니다. Yuanque에 있는 버튼으로 할 수 있고, 그 뒤로는 열 필요가 없습니다. 이런 한도는 Claude 구독에만 있고 API 키에는 없습니다.
</details>

<details>
<summary><b>CC Switch 같은 도구로 다른 공급자로 바꿨는데, 구독 한도를 볼 수 있나요?</b></summary>

Yuanque는 그 설정을 거치지 않고 공식 구독의 한도를 확인하며, 지금 대화는 그 한도를 쓰지 않는다고 함께 표시합니다. 확인하지 못하면 마지막 숫자를 남겨 두고 언제 읽은 값인지 보여 줍니다.
</details>

<details>
<summary><b>왜 Yuanque 안에서 Claude에 로그인할 수 없나요?</b></summary>

Anthropic은 타사 앱이 Claude 로그인을 제공하거나 로그인 정보를 수집하는 것을 허용하지 않습니다([Claude Code 법률 안내](https://code.claude.com/docs/en/legal-and-compliance)). 그래서 로그인은 공식 Claude Code가 처리합니다.
</details>

<details>
<summary><b>Cursor나 다른 도구는 왜 없나요?</b></summary>

Yuanque는 제공 회사가 공식으로 마련한 방법으로만 한도를 읽습니다. 브라우저 쿠키를 읽거나, 다른 프로그램이 저장한 로그인 토큰을 가져다 쓰거나, 공개되지 않은 웹 API를 호출하지 않습니다. 개인용 Cursor와 Gemini CLI 등은 이 기준에 맞는 방법을 아직 찾지 못했습니다. 방법이 생기면 추가하겠습니다. 서비스별 진행 상황은 [기능 목록](docs/功能清单.md#这一轮不做的)(중국어)에 있습니다.
</details>

<details>
<summary><b>숫자는 정확한가요?</b></summary>

남은 비율과 초기화 시각은 각 도구가 알려 준 값입니다. 다 쓰는 시각은 Yuanque가 최근 속도로 추정한 것이라, 속도가 달라지면 함께 바뀝니다.
</details>

<details>
<summary><b>이름은 무슨 뜻인가요?</b></summary>

‘圆缺’(위안취에)는 달이 차고 기우는 것을 뜻합니다. 한도도 그렇게 찼다가 기울고, 다시 찹니다.
</details>

## 새로운 점

**다음 버전(아직 공개 전):** Mac과 iPhone 버전이 생기고, Linux와 Android 버전을 전부 새로 만들었습니다. 도구 하나에 계정을 여러 개 추가할 수 있고, 서비스 다섯 가지와 영어 화면이 추가되었으며, 휴대폰으로 코드를 스캔하면 컴퓨터의 한도를 볼 수 있습니다.

**2.0.0 (2027-01-02):** 이름을 바꾸고 Windows 버전 화면을 전부 새로 만들었습니다. 6시간 타임라인, 사용량 화면, 계정별 화면이 생겼습니다.

버전별 변경 사항은 [변경 내역](CHANGELOG.md)(영어)에 있습니다.

## 함께 만들기

문제를 발견했거나 원하는 기능이 있으면 [이슈](../../issues)를 남겨 주세요. 영어나 중국어로 써 주시면 좋습니다. Windows 버전을 직접 빌드하려면 .NET 10 SDK를 설치하고 다음을 실행하세요.

```powershell
dotnet publish windows/Yuanque -c Release -r win-x64 -p:Platform=x64 -o windows/dist/x64
```

코드 구조, 테스트, 다른 플랫폼 빌드 방법은 [개발 문서](docs/开发.md)(중국어)에 있습니다.

## 라이선스와 상표

Yuanque는 무료로 쓸 수 있고 소스 코드도 공개되어 있습니다. 라이선스는 아직 정하지 않았습니다. 정해지기 전에는 코드를 복제, 수정, 재배포하기 전에 이슈로 먼저 물어봐 주세요.

Yuanque는 독립적으로 만드는 프로젝트이며 여기에 나온 회사들과 관련이 없고 이들의 승인을 받지도 않았습니다. 제품 이름은 각 회사의 상표입니다.
