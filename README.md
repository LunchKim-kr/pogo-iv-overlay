# 포고 개체값 도우미 (pogo-iv-overlay)

포켓몬 GO의 **‘평가하기(포켓몬을 조사한다)’** 화면을 화면 캡처로 읽어,
개체값(IV: 공격·방어·체력 0~15), 리그별 개체값 순위·PvPoke 메타 순위, 진화 후보와
육성 추천을 게임 화면 위 플로팅 카드로 보여 주는 Android 앱입니다. (v2.2.0)

## 주요 기능

- **플로팅 IV 버튼**: 다른 앱 위에 표시되는 드래그 가능한 `IV` 원형 버튼
  - **짧게 탭**: 화면을 한 장 캡처해 분석
  - **길게 누르기(0.55초)**: 오버레이 종료 (`오버레이를 종료했어요` 토스트)
  - 결과 카드의 **오버레이 끄기** 버튼, 알림의 **중지** 액션으로도 종료 가능
- **전체 포켓몬 도감 (1,754종)**: PvPoke `gamemaster/pokemon.json`의 모든 종/폼(그림자·메가·지역폼 포함)에
  PokéAPI 한국어 이름, 영어 이름, 종족값, 진화 정보, **종 기준 키·몸무게(쇼케이스 계산용)**를 번들 (`assets/pokemon_db.json`)
- **✨ 이로치 · 🖼️ 특별배경 · 지역폼 구분 (v2.2.0)**:
  - 이로치: 화면 위쪽(10~45%)에서 금빛 별빛 픽셀 덩어리를 찾고, OCR에 `이로치`/`Shiny`/`✨`가 보이면 그쪽을 우선.
    결과 카드의 **`✨ 이로치`** 칩으로 언제든 켜고 끌 수 있음(자동 추정이 틀려도 1탭 보정)
  - 특별배경: 상단 하늘 띠(세로 8~28%, 좌우 가장자리·가운데 포켓몬 제외)의 에지 에너지·색 군집·밝기 분산으로
    일반 그라데이션 하늘과 장소 카드형 특별배경을 구분. **`🖼️ 배경`** 칩으로 켜고 끌 수 있음
  - 지역폼: 게임이 `식스테일`처럼 기본 이름만 보여 줘도 결과 카드에 **`일반 / 알로라 / 가라르 / 히스이 / 팔데아 / 그림자`**
    폼 칩이 자동으로 생겨 1탭으로 전환(같은 도감 번호에 폼이 여러 개일 때만). 화면에 지역명이 보이면 자동 선택
  - 이로치·특별배경은 **추천 기준선**에서 보호가 켜져 있으면(기본 ON) 절대 `박사행`을 권하지 않고
    **`✨ 이로치 / 배경 보관 추천`**으로 안내
  - 저장된 기록과 **선택 비교** 표에 `✨ 이로치 · 🖼️ 배경 · 폼`이 함께 표시
- **🏆 쇼케이스 예상 점수 (v2.2.0)**: 평가 화면에서 읽은 키(`0.85m`)·몸무게(`12.34kg`)·사이즈 배지(`XXS/XS/XL/XXL`)로
  `800×(키/기준키) + 150×(몸무게/기준몸무게) + 50×(개체값/45) + XXL보너스 178`을 계산해 카드에 표시.
  가려졌으면 **카드를 탭해 직접 입력**할 수 있고, 기록에도 점수가 저장돼 쇼케이스 후보를 비교할 수 있음
- **추천 기준선 설정 (v2.2.0)**: 앱의 **추천 기준선 설정** 카드에서
  고개체 기준(70~100%, 기본 82%) · 배틀리그 개체값 순위(#20~#500, 기본 #100) ·
  배틀리그 메타 최소 티어(S/A/B/C/전체, 기본 B) · 레이드 최소 티어(기본 B) ·
  이로치·특별배경 보호(기본 ON)를 바꾸고 **기본값 복원** 가능. 바꾼 기준은 결과 카드·이유 문구에 바로 반영
- **인식률 개선 OCR**:
  - 전체 화면 + **중상단 크롭 영역(y 25%~65%, 1.6배 확대)** 양쪽에 ML Kit 한국어·라틴 인식 실행
  - OCR 줄 정규화(`♂`, `♀`, `★`, `그림자`, `정화`, `Shadow`, `Purified`, 공백/문장부호 제거) 후
    전체 한/영 이름에 대해 **정확 일치 → 부분 포함 → 퍼지(Levenshtein)** 매칭
  - **✏️ 이름 변경**: 커스텀 별명으로 이름이 안 잡혀도 검색 가능한 이름 선택 창에서 2탭으로 종을 골라 즉시 재계산
- **리그별 정밀 분석**:
  - 정확한 Pokémon GO CPM 표(레벨 1.0~51.0, 0.5 단위)와 **Stat Product IV 순위(#1~#4096, Rank 1 대비 %)**,
    최적 레벨·CP 계산 (레벨 50 기준, 표준 PvP IV 계산)
  - **슈퍼리그(CP ≤ 1500) / 하이퍼리그(CP ≤ 2500) / 마스터리그(무제한, IV%)**
  - **진화·메가 후보까지 함께 평가** (예: 미뇽 → 신뇽 → 망나뇽, 리자몽 → 메가리자몽 X/Y)
  - 카드에 리그별 `개체값 순위(#XX, %) · Lv/CP · 메타 순위(#XX, S~D티어)`와 진화 후보 요약 표시
- **기록 · 비교**:
  - 분석할 때마다 `filesDir/appraisal_history.json`에 자동 저장, − / + 보정·이름 변경 시 같은 기록 갱신
  - Material 3 탭 `오버레이` | `기록 · 비교`
  - 이름 검색, 정렬(최신순 / 개체값% / 슈퍼리그 순위 / 하이퍼리그 순위), 체크박스 다중 선택,
    **선택 비교 (N마리)** → 가로 스크롤 표에서 CP·공/방/체·IV%·슈퍼/하이퍼 순위와 최적 CP·마스터/레이드 티어를
    나란히 비교하고 각 행의 최고값을 강조
  - 결과 카드의 **📋 기록/비교** 버튼으로 바로 기록 탭 열기
- **PvPoke 순위 자동 업데이트**:
  - 앱/서비스 시작 시 24시간마다 백그라운드로 PvPoke overall 랭킹(`rankings-1500/2500/10000.json`)을 내려받아
    `filesDir/pvpoke_rankings_cache.json`에 `speciesId·score·rating·rank`만 캐시
  - 오프라인이면 기본 내장 `assets/rankings_default.json` 사용
  - 앱의 **PvPoke 순위 데이터** 카드에서 기준일·상태 확인 및 **순위 데이터 지금 업데이트** 버튼 제공
- **인앱 자동 업데이트**:
  - 앱 시작 시 1시간에 1회 `version.json`(main 브랜치)을 확인해 새 `versionCode`가 있으면
    `새 버전 업데이트` 다이얼로그(`[나중에] [업데이트]`)를 표시
  - GitHub Release `latest-build`의 `app-debug.apk`를 리디렉션(301/302, 교차 호스트 포함)을 따라
    `cacheDir/updates/pogo-iv-overlay-update.apk`로 다운로드(진행률 표시, 1,000,000바이트 이상 검증)
  - Android 8.0+ `알 수 없는 앱 설치` 권한이 없으면 설정 화면으로 안내하고, 권한 허용 후 `onResume`에서 설치 재개
  - `FileProvider`(`com.pogoivoverlay.fileprovider`)로 시스템 패키지 설치 화면 실행
  - 앱의 **앱 업데이트** 카드에서 현재 버전(`v2.1.0`) 확인 및 **앱 업데이트 확인** 버튼 제공
- **고정 서명 키**: `app/pogo-shared.keystore`(RSA 2048, 10000일)를 `debug` 빌드에 사용해
  GitHub Actions 빌드마다 서명이 바뀌지 않으므로 설치된 앱 위에 업데이트 설치가 가능
- **내장 메타 DB & 추천 문구**:
  - `✨ 100% / 고개체 보관`
  - `🌟 보관 추천 (레이드 / 마스터리그)`
  - `⚔️ 배틀리그 유망주 (슈퍼 / 하이퍼리그)`
  - `✨ 이로치 / 배경 보관 추천` (이로치·특별배경 보호)
  - `🔄 사탕 / 교환 / 박사행 추천`

## 사용 방법

1. 앱에서 **‘다른 앱 위에 표시’ 권한 허용**을 누르고 설정에서 허용합니다.
2. **‘화면 캡처 허용 후 오버레이 시작’**을 누르고, Android 화면 캡처 동의 창에서 **‘지금 시작’**을 선택합니다.
3. 포켓몬 GO에서 포켓몬의 **평가하기(조사한다)** 화면을 띄웁니다.
4. 화면의 플로팅 **IV** 버튼을 탭하면 잠시 버튼과 카드가 숨겨진 뒤(캡처 화면에 남지 않도록) 결과 카드가 나타납니다.
5. 막대 값이 실제와 다르면 카드의 **− / +** 버튼으로 보정하세요. 리그 순위와 추천이 즉시 다시 계산됩니다.
6. 이름이 다르게 인식되면 **✏️ 이름 변경**에서 종을 검색해 선택하세요. 바로 재계산되고 기록도 갱신됩니다.
7. **📋 기록/비교** 또는 앱의 **기록 · 비교** 탭에서 저장된 기록을 검색·정렬·다중 선택해 나란히 비교할 수 있습니다.
8. 오버레이를 끄려면 IV 버튼을 **길게 누르거나** 카드의 **오버레이 끄기**(또는 알림의 **중지**)를 누릅니다.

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
./gradlew testDebugUnitTest    # 단위 테스트
./gradlew assembleDebug        # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug            # Android Lint
```

## 기술 스택

- Kotlin 1.9.24 · Android Gradle Plugin 8.5.2 · Gradle 8.7
- compileSdk 34 · minSdk 26 · targetSdk 34
- `androidx.core:core-ktx:1.13.1`, `androidx.appcompat:appcompat:1.7.0`, `com.google.android.material:material:1.12.0`, `androidx.recyclerview:recyclerview:1.3.2`
- `com.google.mlkit:text-recognition:16.0.1`, `com.google.mlkit:text-recognition-korean:16.0.0`
- 데이터: PvPoke gamemaster/rankings (GitHub raw) + PokéAPI 한국어 종 이름

## 프로젝트 구조

```
pogo-iv-overlay/
├─ .github/workflows/build-apk.yml     # GitHub Actions: 테스트 → APK 빌드 → artifact/Release
├─ version.json                         # 인앱 업데이트 확인용 버전 매니페스트 (versionCode/versionName/apkUrl/notes)
├─ settings.gradle.kts · build.gradle.kts · gradle.properties
├─ gradle/wrapper/gradle-wrapper.properties (gradle-8.7-bin.zip)
└─ app/
   ├─ build.gradle.kts · proguard-rules.pro · pogo-shared.keystore  # 고정 debug 서명 키 (CI·인앱 업데이트 일관성용)
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  ├─ assets/
      │  │  ├─ pokemon_db.json          # 전체 도감 1,754종 (한/영 이름·종족값·진화·태그)
      │  │  └─ rankings_default.json    # PvPoke 기본 랭킹 (1500/2500/10000)
      │  ├─ java/com/pogoivoverlay/
      │  │  ├─ MainActivity.kt          # 탭(오버레이 | 기록 · 비교), 권한/시작/중지, 기록 목록·비교 다이얼로그
      │  │  ├─ OverlayService.kt        # MediaProjection + 플로팅 버튼/카드, 이름 선택 창, 길게 눌러 종료
      │  │  ├─ IvAnalyzer.kt            # ML Kit OCR(전체+중상단 크롭, 한/영) + CP/키·몸무게/사이즈 파싱 + 막대·시각 특징
      │  │  ├─ VisualFeatureDetector.kt # 이로치 별빛·특별배경 픽셀 휴리스틱 (순수 Kotlin)
      │  │  ├─ ShowcaseCalculator.kt    # 쇼케이스 예상 점수 계산 + 키/몸무게/사이즈 OCR 파싱 (순수 Kotlin)
      │  │  ├─ EvaluatorSettings.kt     # 추천 기준선(고개체%·PvP 순위/티어·레이드 티어·이로치 보호) 저장/요약
      │  │  ├─ BarDetector.kt           # 순수 Kotlin 픽셀 기반 IV 막대 감지(화이트 카드 + 다크 카드 폴백)
      │  │  ├─ PokemonEvaluator.kt      # 도감 로딩/이름 정규화·퍼지 매칭/진화 후보/평가 로직
      │  │  ├─ IvRankCalculator.kt      # CPM 표 + Stat Product IV 순위 계산 (순수 Kotlin)
      │  │  ├─ HistoryRepository.kt     # appraisal_history.json 저장/갱신/삭제
      │  │  ├─ RankingUpdater.kt        # 24시간 자동 PvPoke 랭킹 다운로드/캐시/폴백
      │  │  └─ AppUpdater.kt            # 인앱 APK 업데이트 확인·다운로드(리디렉션 추적)·설치 권한 처리
      │  ├─ res/xml/file_paths.xml      # FileProvider 캐시 경로 (updates/)
      │  └─ res/                        # layout, drawable, values, mipmap(adaptive icon)
      └─ test/java/com/pogoivoverlay/   # BarDetector / IvRank / 도감 / 기록 / 랭킹 업데이터 / 쇼케이스 / 기준선 / 시각 특징 JVM 테스트
```

## 개인정보 · 주의사항

- 화면 캡처 이미지는 **기기 안에서만** 분석되며 저장되거나 외부로 전송되지 않습니다.
- 순위 업데이트 시 PvPoke의 공개 GitHub 원본(`raw.githubusercontent.com/pvpoke/pvpoke`)에서 랭킹 JSON만 내려받습니다.
- 앱 업데이트 확인 시 저장소의 `version.json`을 읽고, 업데이트를 선택한 경우에만 GitHub Release의 APK를 내려받습니다.
- 이 앱은 Niantic · Scopely · The Pokémon Company와 관련 없는 **비공식 도우미 앱**입니다.
- 게임 서비스의 이용 약관을 지켜 사용하세요. 화면 캡처 기반 자동화 도구 사용은 이용 약관 위반으로 간주될 수 있으므로, 사용에 따른 책임은 사용자 본인에게 있습니다.
- 막대 인식은 화면 해상도·비율·게임 UI 업데이트에 따라 값이 어긋날 수 있으므로 카드의 − / + 보정 버튼으로 확인하세요.
- 이로치·특별배경 판정은 **픽셀 휴리스틱(추정)**이라 게임 UI·배경에 따라 틀릴 수 있습니다. 카드의 `✨ 이로치` / `🖼️ 배경` 칩으로 바로 정정하세요.
- 쇼케이스 점수는 게임 공식 점수가 아닌 **예상치**입니다(종 기준 키·몸무게와 표준식 기반).
- IV 순위는 표준 레벨 50 상한 기준의 Stat Product 순위이며, 실제 배틀 성능은 기술·매치업에 따라 달라질 수 있습니다.
