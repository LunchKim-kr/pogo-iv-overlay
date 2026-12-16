# 포고 개체값 도우미 (pogo-iv-overlay)

포켓몬 GO의 **‘평가하기(포켓몬을 조사한다)’** 화면을 화면 캡처로 읽어,
개체값(IV: 공격·방어·체력 0~15)과 육성 추천을 게임 화면 위 플로팅 카드로 보여 주는 Android 앱입니다.

## 주요 기능

- **플로팅 IV 버튼**: 다른 앱 위에 표시되는 드래그 가능한 `IV` 원형 버튼
- **원탭 분석**: 버튼을 누르면 화면을 한 장 캡처해 분석
  - **ML Kit 텍스트 인식(한국어 + 라틴)**: 포켓몬 이름과 `CP` 숫자 추출
  - **픽셀 기반 막대 분석**: 평가하기 카드의 공격/방어/체력 막대(주황 `#EE9A23`/`#F3A530`, 15-IV 분홍/빨강 `#E16472`/`#DE596A`, 회색 트랙)를 샘플링해 0~15 추정
- **플로팅 결과 카드**: 이름 · CP · 개체값 합계/퍼센트 · 추천 한 줄 · 이유 표시
  - 공격/방어/체력 **− / + 보정 버튼**으로 화면 비율이 달라 막대 인식이 어긋나도 즉시 재계산
- **내장 메타 DB(약 100종)**: 한국어/영어 이름, 종족값(공격/방어/체력), 레이드 · 슈퍼리그 · 하이퍼리그 · 마스터리그 티어
- **추천 문구**
  - `✨ 100% / 고개체 보관`
  - `🌟 보관 추천 (레이드 / 마스터리그)`
  - `⚔️ 배틀리그 유망주 (슈퍼 / 하이퍼리그)`
  - `🔄 사탕 / 교환 / 박사행 추천`
- DB에 없는 포켓몬도 개체값 비율과 공격/방어/체력 분포만으로 일반 추천을 제공합니다.

## 사용 방법

1. 앱에서 **‘다른 앱 위에 표시’ 권한 허용**을 누르고 설정에서 허용합니다.
2. **‘화면 캡처 허용 후 오버레이 시작’**을 누르고, Android 화면 캡처 동의 창에서 **‘지금 시작’**을 선택합니다.
3. 포켓몬 GO에서 포켓몬의 **평가하기(조사한다)** 화면을 띄웁니다.
4. 화면의 플로팅 **IV** 버튼을 탭하면 잠시 버튼과 카드가 숨겨진 뒤(캡처 화면에 남지 않도록) 결과 카드가 나타납니다.
5. 막대 값이 실제와 다르면 카드의 **− / +** 버튼으로 보정하세요. 추천이 즉시 다시 계산됩니다.

> Android 14(API 34) 이상에서는 화면 캡처 권한 동의를 실행할 때마다 새로 받아야 하며,
> 서비스는 `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)`을 `getMediaProjection()`보다 먼저 호출하고,
> `MediaProjection.Callback`을 `createVirtualDisplay()` 전에 등록합니다.

## 빌드

### GitHub Actions (자동 빌드)

`main` 브랜치에 push하거나 Actions 탭에서 `Build Debug APK`를 수동 실행(`workflow_dispatch`)하면:

1. 단위 테스트(`gradle testDebugUnitTest`) 실행
2. debug APK 빌드(`gradle assembleDebug`)
3. artifact **`pogo-iv-overlay-apk`** 업로드 (`app-debug.apk`)
4. GitHub Release 태그 **`latest-build`** 생성/갱신 및 `app-debug.apk` 첨부

다운로드 경로:
- Actions 실행 페이지의 Artifacts → `pogo-iv-overlay-apk`
- Releases → `latest-build` → `app-debug.apk`

### 로컬 빌드

요구 사항: JDK 17, Android SDK(compileSdk 34, build-tools 34.0.0)

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # 단위 테스트
```

## 기술 스택

- Kotlin 1.9.24 · Android Gradle Plugin 8.5.2 · Gradle 8.7
- compileSdk 34 · minSdk 26 · targetSdk 34
- `androidx.core:core-ktx:1.13.1`, `androidx.appcompat:appcompat:1.7.0`, `com.google.android.material:material:1.12.0`
- `com.google.mlkit:text-recognition:16.0.1`, `com.google.mlkit:text-recognition-korean:16.0.0`

## 프로젝트 구조

```
pogo-iv-overlay/
├─ .github/workflows/build-apk.yml     # GitHub Actions: 테스트 → APK 빌드 → artifact/Release
├─ settings.gradle.kts · build.gradle.kts · gradle.properties
├─ gradle/wrapper/gradle-wrapper.properties (gradle-8.7-bin.zip)
└─ app/
   ├─ build.gradle.kts · proguard-rules.pro
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  ├─ java/com/pogoivoverlay/
      │  │  ├─ MainActivity.kt        # 권한 안내 · 화면 캡처 동의 · 서비스 시작/중지
      │  │  ├─ OverlayService.kt      # MediaProjection + 플로팅 버튼/카드 + 캡처/분석 흐름
      │  │  ├─ IvAnalyzer.kt          # ML Kit OCR(한/영) + CP/이름 파싱 + 막대 감지 연결
      │  │  ├─ BarDetector.kt         # 순수 Kotlin 픽셀 기반 IV 막대 감지(화이트 카드 + 다크 카드 폴백)
      │  │  └─ PokemonEvaluator.kt    # 메타 DB(약 100종) + 개체값/티어 평가 로직
      │  └─ res/                      # layout, drawable, values, mipmap(adaptive icon)
      └─ test/java/com/pogoivoverlay/ # BarDetector / PokemonEvaluator JVM 단위 테스트
```

## 개인정보 · 주의사항

- 화면 캡처 이미지는 **기기 안에서만** 분석되며 저장되거나 외부로 전송되지 않습니다.
- 이 앱은 Niantic · Scopely · The Pokémon Company와 관련 없는 **비공식 도우미 앱**입니다.
- 게임 서비스의 이용 약관을 지켜 사용하세요. 화면 캡처 기반 자동화 도구 사용은 이용 약관 위반으로 간주될 수 있으므로, 사용에 따른 책임은 사용자 본인에게 있습니다.
- 막대 인식은 화면 해상도·비율·게임 UI 업데이트에 따라 값이 어긋날 수 있으므로 카드의 − / + 보정 버튼으로 확인하세요.
