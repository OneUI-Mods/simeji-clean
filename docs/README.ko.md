# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | **한국어** | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

Simeji Clean은 키보드를 열 때 자동으로 표시되는 캠페인 팝업(변환 조사 게임 등)과 Google Play 스토어 검색창에서 Simeji가 표시하는 광고 패널을 숨기는 Xposed 모듈입니다.

일반 키, 스킨, 변환 후보와 사용자가 직접 여는 이모지·스티커·이모티콘 패널은 그대로 사용할 수 있습니다.

Android 12 이상(`minSdk 31`) · Android 16 대상(`targetSdk 36`) · `arm64-v8a`

## 기능

- **광고 및 캠페인 숨기기** 스위치로 필터링을 켜고 끌 수 있습니다. 설정은 Vector에 저장되며 Simeji Clean을 닫아 두어도 Simeji에 자동으로 적용됩니다.
- **시크릿 입력 및 보조 사용자의 학습 중지** — 기본값은 켜짐이며 광고 설정과 별개입니다. 학습 금지를 요청하는 입력란과 보안 폴더, 업무 프로필 등 사용자 0 이외의 프로필에서 학습, 기록 저장 및 클라우드 변환을 중지합니다. 기기 내 변환은 계속 사용할 수 있습니다.
- 상태 카드의 아이콘과 메시지로 준비 완료, 광고 차단, 후킹 미확인, 미지원 버전, 충돌 보호 작동을 확인할 수 있습니다.
- **Simeji 다시 불러오기** 버튼은 Simeji만 재시작합니다. 사용 중이던 키보드가 Simeji이면 재시작 후 다시 선택되며, 다른 키보드를 사용 중이었다면 선택을 변경하지 않습니다.
- 모든 화면에 Material 3 배색을 통일 적용하고 시스템 라이트/다크 모드를 따릅니다. 지원 기기에서 앱 내 **Material You**를 켜면 배경화면 색상에 맞춘 다이내믹 컬러가 적용되며, 끄거나 미지원 기기에서는 기본 블루 테마를 사용합니다.
- 전체 화면 **오픈소스 라이선스** 화면(`LicensesActivity`)에서 본 앱의 MIT License와 포함·참조 라이브러리의 라이선스 전문을 한곳에서 검색하고 본문과 저작권 표기를 복사할 수 있습니다.

## 지원 언어

앱 UI와 README 모두 **10개 언어**를 지원합니다.

- 일본어, 영어, 한국어, 중국어 간체, 중국어 번체, 러시아어, 포르투갈어(브라질), 인도네시아어, 튀르키예어, 스페인어

기본값은 시스템 언어를 따릅니다. Android 13 이상 OS의 **앱별 언어** 설정(`localeConfig`)을 지원하며 앱 내에서 바로 언어 설정 화면을 열 수 있습니다.

## 필요 환경

- Android 12 이상(`minSdk 31`)의 64비트 Arm 기기(`arm64-v8a`, 대상 Android 16 / `targetSdk 36`).
- modern libxposed API 102를 지원하는 Vector 등의 환경. legacy API 82는 지원하지 않습니다.
- Simeji(`com.adamrocker.android.input.simeji`). 실기기 분석 기준은 23.7(`versionCode 968`)이며, [초기 실기기 테스트 기록](testing.md)은 23.6.1(`versionCode 966`) 기준입니다.

일반 비루팅 기기에 APK만 설치해서는 동작하지 않습니다. Simeji Clean이 시작 시 요청하는 루트 권한(`su`)은 다시 불러오기 버튼 전용이며, 허용하지 않아도 설정과 후킹은 정상 작동합니다.

## 설치 방법

1. [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 또는 [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases)에서 서명된 릴리스 APK를 설치하고 **Simeji Clean을 한 번 엽니다**.
2. Vector에서 Simeji Clean을 활성화하고 적용 범위에 **Simeji만** 추가합니다. Play 스토어, SystemUI, Android 시스템 및 기타 입력 대상 앱은 추가할 필요가 없습니다.
3. Simeji를 다시 불러온 뒤 Play 스토어 검색창을 엽니다. 기기 재부팅이나 소프트 재부팅은 필요하지 않습니다.
4. Simeji Clean의 상태 카드를 확인하고 키보드 위에 흰색 광고 패널이 나타나지 않는지 확인합니다.

처음 설치하거나 업데이트한 뒤 Simeji Clean을 열면 Simeji에서 실행 중인 모듈에 최신 상태를 요청합니다. 키보드를 열지 않아도 상태를 확인할 수 있습니다.

## v0.2.0에서 이전

v0.2.1부터 앱 ID는 v0.1 계열과 동일한 `net.ryuya_dev.simejiclean`입니다. v0.2.0과는 별도 앱으로 설치되므로 다시 설정해야 합니다.

1. Vector에서 v0.2.0(`dev.ryuya.simejiclean`)을 비활성화합니다.
2. 새 APK를 설치해 연 뒤 Vector에서 새 버전을 활성화하고 Simeji만 적용 범위에 지정합니다.
3. Simeji를 다시 불러와 동작을 확인한 후 구버전을 제거합니다.

## 중지 및 복구

두 기능을 모두 중지하려면 두 스위치를 모두 끄세요. Vector에서 모듈을 비활성화하고 Simeji를 다시 불러와도 중지됩니다. 시스템 파티션, Simeji APK, 기존 광고 설정은 수정하지 않습니다.

충돌 보호(`StartupGuard`)는 이전 실행 시각, 프로세스, 종료 사유 및 중요도를 대조해 후킹 초기화·동작 중 발생한 Java/네이티브 충돌을 판별합니다. 단시간 내에 해당 충돌이 3회 연속 발생하면 다음 실행에서 후킹을 일시 중지합니다. 일반적인 강제 종료나 정상 처리된 미지원 탐색 실패는 횟수에 포함하지 않습니다. OS 전체 부트루프를 완벽히 방지할 수는 없습니다.

Simeji Clean 또는 Simeji를 업데이트하면 보호 상태가 자동으로 초기화됩니다. 수동으로 재개하려면 앱에서 **충돌 보호 해제**를 탭한 뒤 Simeji를 다시 불러오세요.

## 호환성, 제약 및 개인정보

- **동적 분석** — `PopupDiscovery`는 dexlib2(`org.smali:dexlib2:2.5.2`)로 Simeji APK를 분석해 레이아웃 참조, 타입, 코드 특징, 호출 관계로부터 후킹 대상을 특정합니다. 동일한 APK에서는 캐시를 재사용하고 업데이트 시 재분석합니다.
- **호환성** — 설정을 읽고 후크를 설치한 후 보호가 시작됩니다. Simeji 업데이트로 기호 기록이나 클라우드 변환 등 선택적 후크 대상을 찾지 못하면 해당 동작은 그대로 유지됩니다.
- **부팅 시 동작** — `ConfigStorage` 설정·상태, `PopupDiscovery` 캐시, `StartupGuard` 보호 상태는 재부팅 후 최초 잠금 해제 전(Direct Boot)에도 사용할 수 있는 기기 암호화(DE) 저장소에 보관합니다.
- **대상 프로세스** — 후킹은 Simeji 키보드(IME) 본체 프로세스로만 한정하며, 비-IME 보조 프로세스 및 무관한 패키지에서는 즉시 분리됩니다.
- **개인정보** — Play 스토어는 패키지 이름으로, 시크릿 입력은 IME 플래그와 사용자 정보로 판별합니다. 입력이나 후보를 기록하지 않습니다. 지원되는 클라우드 변환 요청을 건너뛰며 모든 네트워크 트래픽을 차단하지는 않습니다. 네트워크 권한이 필요 없습니다.

## 개발 및 라이선스

**0.2.19** (`versionCode 27`) — 키보드를 열 때까지 후크가 미확인 상태로 표시되던 문제를 수정했습니다.

릴리스 APK는 ABI를 `arm64-v8a`로 제한하고 R8으로 코드와 리소스를 축소합니다. `localeFilters`로 지원하는 10개 로캘(`en`, `ja`, `ko`, `b+zh+Hans`, `b+zh+Hant`, `ru`, `pt-rBR`, `in`, `tr`, `es`)만 남기고 불필요한 메타데이터를 제외해 APK 크기와 Simeji 프로세스 내 DEX 메모리 사용량을 줄였습니다.

본 앱은 [MIT License](../LICENSE)로 공개됩니다. 서명 키와 서드파티 APK는 저장소에 포함되어 있지 않습니다.

[개발 및 분석](development.md) · [빌드 환경](build-environment.md) · [서명된 릴리스 패키징](releasing.md)

## 개발 후원하기

이 프로젝트가 도움이 되었다면 [GitHub Sponsors](https://github.com/sponsors/ryuya0124)를 통해 개발을 후원해 주세요.

[![개발 후원하기](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
