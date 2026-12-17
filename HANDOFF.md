# HANDOFF — 포고 개체값 도우미 (pogo-iv-overlay)

> 이 문서는 **다른 AI(Gemini 등) 또는 개발자가 이 저장소를 이어받아 안전하게 수정**할 수 있도록
> 코드·데이터·릴리스 규칙을 실제 저장소 내용과 1:1로 대조해 정리한 인수인계 문서입니다.
>
> - 기준 커밋: `c6f9b26` (`feat: v2.2.2 (포켓몬 대표색 비교 기반 이로치 자동 인식)`, 2026-12-17)
> - 기준 버전: **v2.2.2 / versionCode 6**
> - 저장소: <https://github.com/LunchKim-kr/pogo-iv-overlay> (Public, 기본 브랜치 `main`)
> - v2.2.2 커밋 `c6f9b26`의 CI: run `49965556687` — **success** (테스트 → APK 빌드 → Release `latest-build` 갱신)
> - 이 문서를 추가한 커밋 `e665b14`/`288fff4`의 CI: run `50105393648` — **success**
>
> 이 문서를 고칠 때는 **반드시 코드를 먼저 읽고** 문서를 맞추세요. 문서와 코드가 어긋나면 코드가 진실입니다.

---

## 1. 프로젝트 개요

포켓몬 GO의 **평가하기(포켓몬을 조사한다)** 화면을 `MediaProjection`으로 캡처해
ML Kit OCR + 픽셀 분석으로 읽고, **개체값(IV)**·리그별 순위·메타 티어·쇼케이스 예상 점수·육성 추천을
게임 화면 위 **플로팅 오버레이 카드**로 보여 주는 비공식 Android 도우미 앱입니다.

### 1.1 현재 상태 (요약)

| 항목 | 값 |
| --- | --- |
| 앱 이름 | `포고 개체값 도우미` (`res/values/strings.xml` → `app_name`) |
| 패키지 / namespace / applicationId | `com.pogoivoverlay` |
| 현재 버전 | `versionName = "2.2.2"`, `versionCode = 6` (`app/build.gradle.kts`, 루트 `version.json`) |
| SDK | `minSdk 26`, `targetSdk 34`, `compileSdk 34` |
| 언어/툴체인 | Kotlin 1.9.24, AGP 8.5.2, Gradle 8.7, JDK 17 |
| 화면 구성 | Material `TabLayout` 2탭 — `오버레이` / `기록 · 비교` |
| 서명 | 고정 키 `app/pogo-shared.keystore` (debug 빌드에 사용) |
| 배포 | GitHub Actions → artifact + Release 태그 `latest-build`의 `app-debug.apk` |
| 자동 업데이트 | 앱이 `main` 브랜치의 `version.json` 확인 → Release APK 다운로드 → 시스템 설치 |
| 도감 데이터 | `assets/pokemon_db.json` — **1,754종/폼**, 도감번호 1~1025 |
| 기본 랭킹 데이터 | `assets/rankings_default.json` — 슈퍼 1,157 / 하이퍼 853 / 마스터 410종 (`updated: 2026-12-16`) |
| 단위 테스트 | **116개** (`app/src/test/java/com/pogoivoverlay/`, 10개 파일) |

### 1.2 핵심 기능 목록

1. **플로팅 IV 버튼**: 드래그 가능, **탭 = 캡처·분석**, **0.55초 길게 누르기 = 오버레이 종료**.
2. **결과 카드**: 이름·CP·IV 막대(공/방/체) + `−/+` 보정, 판정 헤드라인/이유, 리그별 개체값 순위·메타 순위,
   진화 후보, 폼 칩, `✨ 이로치` / `🖼️ 배경` 토글 칩, `🏆 쇼케이스` 줄(탭하면 키·몸무게 직접 입력).
3. **도감·이름 매칭**: 정확 일치 → 부분 포함 → 퍼지(Levenshtein), `✏️ 이름 변경` 검색 창.
4. **그림자 / 지역폼 / 이로치 / 특별배경** 판정(휴리스틱, 아래 5.5 참고).
5. **추천 기준선 설정**: 고개체 %, 배틀리그 개체값 순위, 배틀리그·레이드 최소 티어, 이로치·배경 보호.
6. **기록 · 비교**: 분석 시 자동 저장, 검색·정렬·다중 선택 가로 비교 표.
7. **PvPoke 랭킹 자동 갱신**(24시간) + **인앱 APK 자동 업데이트**(1시간 스로틀).

---

## 2. ⚠️ 릴리스·서명 규칙 (수정 전에 반드시 읽기)

이 프로젝트는 **Play 스토어가 아니라 GitHub Release로 직접 배포**합니다. 그래서 아래 규칙이 깨지면
기존 사용자의 앱이 **덮어쓰기 업데이트되지 않고**, 데이터(기록)가 남지 않은 채 삭제·재설치해야 합니다.

### 2.1 고정 서명 키 — 절대 삭제·교체 금지

- 파일: **`app/pogo-shared.keystore`** (RSA 2048, 유효기간 10,000일, alias `pogoshared`)
- `app/build.gradle.kts`의 `signingConfigs { create("shared") { ... } }`가 이 파일을 사용하고,
  **`buildTypes.debug.signingConfig = signingConfigs.getByName("shared")`** 로 debug 빌드에 적용됩니다.
- 이유: GitHub Actions 러너는 매 실행마다 새 임시 `debug.keystore`를 만들기 때문에, 고정 키가 없으면
  릴리스마다 서명이 달라져 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`이 납니다.
- 이 키는 **공개 저장소에 커밋된 공용 키**입니다(비밀 아님). 정식 스토어 배포로 갈 때만 별도 비공개
  release 키로 옮기고, 그때는 사용자에게 "삭제 후 재설치"를 안내해야 합니다.
- `buildTypes.release`에는 **`signingConfig`가 없습니다**. 즉 `assembleRelease`는 서명되지 않은 APK를 만듭니다.
  배포·자동 업데이트는 항상 **debug APK** 기준입니다. (release 서명을 붙이려면 새 키를 만들고
  기존 설치와의 호환 문제를 먼저 결정해야 합니다.)

### 2.2 버전 올리기 — 두 곳을 **반드시 함께** 수정

`versionCode`는 앱 업데이트 판단의 유일한 기준입니다. **내림/중복 금지, 반드시 증가**해야 합니다.

| 위치 | 수정할 값 |
| --- | --- |
| `app/build.gradle.kts` → `android.defaultConfig` | `versionCode = <N>`, `versionName = "<x.y.z>"` |
| 루트 `version.json` | `versionCode`, `versionName`, `notes`(+ 필요 시 `apkUrl`) |

현재 `version.json`:

```json
{
  "versionCode": 6,
  "versionName": "2.2.2",
  "apkUrl": "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk",
  "notes": "포켓몬 대표색 비교 기반 이로치 자동 인식 추가 (색상 차이 큰 종 대상)"
}
```

- `versionName`은 UI 표시용(`v2.2.2` 형태로 보임), `versionCode`만 업데이트 여부를 결정합니다.
- `notes`는 업데이트 다이얼로그 본문에 그대로 노출됩니다(한국어, 사용자에게 보이는 문장).
- 두 값이 어긋나면(예: gradle만 올림) **앱은 영원히 "최신 버전"으로 판단**합니다.

### 2.3 인앱 자동 업데이터 (`AppUpdater.kt`)

- 확인 URL(상수 `AppUpdater.VERSION_URL`):
  `https://raw.githubusercontent.com/LunchKim-kr/pogo-iv-overlay/main/version.json`
- APK URL: `version.json`의 `apkUrl`을 사용합니다. `downloadUpdate()`에는 `apkUrl`이 비면 상수
  `AppUpdater.APK_URL`(`https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk`)을
  쓰는 폴백이 있지만, `parseManifest()`가 빈 `apkUrl`을 거부하므로 **실제로는 `apkUrl`이 항상 필요**합니다.
  → **`latest-build`는 Release "태그" 이름이고 `app-debug.apk`는 그 Release의 asset 이름**입니다
  (저장소 경로 `latest-build/app-debug.apk`가 아닙니다).
- `parseManifest()`는 `versionCode > 0`, 비어 있지 않은 `versionName`, `http(s)`로 시작하는 `apkUrl`이
  모두 있어야 유효로 봅니다. → **`apkUrl`을 빼면 업데이트 확인 자체가 실패**합니다.
- 동작 조건·제약:
  - 자동 확인은 **1시간에 1회**(`AUTO_CHECK_INTERVAL_MS = 3_600_000`, prefs `pogo_app_updater` / `last_check`).
  - 새 버전 판정은 `remoteVersionCode > installedVersionCode` (같으면 업데이트 없음).
  - 다운로드: 리디렉션(301/302/303/307/308, **교차 호스트 포함**) 최대 5회 추적,
    `cacheDir/updates/pogo-iv-overlay-update.apk`(+ `.part` 임시 파일),
    **1,000,000바이트 초과**해야 유효(`MIN_APK_BYTES`).
  - 설치: `FileProvider` authority **`com.pogoivoverlay.fileprovider`**
    (`res/xml/file_paths.xml`에 `cache-path name="updates" path="updates/"`),
    `REQUEST_INSTALL_PACKAGES` 권한이 없으면 설정 화면으로 보내고 `MainActivity.onResume()`에서 설치 재개.
  - 저장소가 **Public이어야** 로그인 없이 `version.json`·APK를 받습니다. Private으로 돌리면 자동 업데이트가 죽습니다.

### 2.4 CI/CD (`.github/workflows/build-apk.yml`)

- 트리거: `push` → `main`, `workflow_dispatch`
- 권한: `permissions: contents: write`
- 단계: Checkout → JDK 17(temurin) → Gradle 8.7(`gradle/actions/setup-gradle`) →
  **`gradle testDebugUnitTest`** → **`gradle assembleDebug`** → artifact `pogo-iv-overlay-apk` 업로드 →
  `softprops/action-gh-release@v2`로 태그 **`latest-build`** Release 생성/갱신
  (`overwrite_files: true`, `make_latest: true`, asset `app/build/outputs/apk/debug/app-debug.apk`)
- **테스트가 실패하면 APK가 배포되지 않습니다.** 즉 `main`을 건드리는 모든 커밋은 CI 그린이 전제입니다.
- 이 워크플로 파일 자체는 Pickle의 GitHub 연결 권한(`workflows` 없음)으로 푸시할 수 없습니다.
  워크플로를 바꿔야 하면 **사용자가 GitHub 웹에서** 커밋해야 합니다.

### 2.5 릴리스 체크리스트

```
[ ] 코드 수정 + 로컬(또는 CI) 단위 테스트 통과
[ ] app/build.gradle.kts: versionCode +1, versionName 갱신
[ ] version.json: 같은 versionCode/versionName, notes(사용자용 한국어 한 줄)
[ ] app/pogo-shared.keystore, 서명 설정 변경 없음 확인
[ ] main에 push → Actions 그린 확인
[ ] Release latest-build 의 app-debug.apk 가 새 빌드인지 확인
[ ] 기존 설치 위에 업데이트 설치되는지 확인(서명 동일)
```

---

## 3. 아키텍처 & 파일 맵

### 3.1 빌드·설정 파일

| 파일 | 역할 |
| --- | --- |
| `settings.gradle.kts` | `rootProject.name = "pogo-iv-overlay"`, `include(":app")`, `RepositoriesMode.FAIL_ON_PROJECT_REPOS` |
| `build.gradle.kts` (루트) | 플러그인 버전만 선언: AGP 8.5.2, Kotlin 1.9.24 |
| `gradle.properties` | `-Xmx2048m`, parallel/caching, AndroidX, `nonTransitiveRClass` |
| `app/build.gradle.kts` | 앱 모듈. `viewBinding = true`, 서명 설정, **`sourceSets.test.resources.srcDir("src/main/assets")`** |
| `app/proguard-rules.pro` | 현재 `isMinifyEnabled = false`라 실질 영향 없음 |
| `gradle/wrapper/gradle-wrapper.properties` | `gradle-8.7-bin.zip` |
| `.github/workflows/build-apk.yml` | 테스트 → APK → Release (2.4 참고) |
| `version.json` | 인앱 업데이트 매니페스트 (2.2 참고) |

**중요**: `app/build.gradle.kts`의 `sourceSets.test.resources.srcDir("src/main/assets")` 때문에
JVM 단위 테스트가 클래스패스에서 `pokemon_db.json` / `rankings_default.json`을 읽습니다
(`PokemonDatabase.ensureAutoLoaded()`). 이 한 줄을 지우면 **대부분의 도감 테스트가 즉시 깨집니다.**

의존성(요약): `core-ktx 1.13.1`, `appcompat 1.7.0`, `material 1.12.0`, `recyclerview 1.3.2`,
`mlkit text-recognition 16.0.1`, `mlkit text-recognition-korean 16.0.0`,
테스트: `junit 4.13.2`, `org.json:json 20231013`(Android `org.json` 대체).

### 3.2 Kotlin 소스 (모두 `app/src/main/java/com/pogoivoverlay/`)

`PokemonDatabase.kt`라는 파일은 **없습니다.** `PokemonDatabase`, `PokemonMeta`, `Evaluation` 등은
모두 **`PokemonEvaluator.kt` 안의 top-level 선언**입니다. 클래스 이름으로 파일을 찾다가 헤매지 마세요.

| 파일 | 줄 수 | 책임 | Android 의존 | 단위 테스트 |
| --- | ---: | --- | --- | --- |
| `MainActivity.kt` | ~944 | 2탭 UI. 권한 안내·오버레이 시작/중지, 추천 기준선 UI, 기록 목록/검색/정렬/비교 다이얼로그, 업데이트 카드 | 예 | 간접(순수 로직은 각 클래스) |
| `OverlayService.kt` | ~1,330 | 포그라운드 서비스 + MediaProjection + `VirtualDisplay`/`ImageReader`, 플로팅 FAB·결과 카드·이름 선택 창·쇼케이스 입력 창, 캡처 파이프라인, 카드 상태/기록 갱신 | 예 | ✗ |
| `IvAnalyzer.kt` | ~407 | 캡처 1장 분석 오케스트레이션: ML Kit 한/영 OCR(전체 + 중상단 크롭), CP·타입·키·몸무게·사이즈 파싱, 막대/그림자/이로치 픽셀 호출, `Analysis` 반환 | 예(Bitmap/ML Kit) | ✗ |
| `VisualFeatureDetector.kt` | ~502 | 순수 픽셀·텍스트 판정: 그림자(보라 하늘+정화 버튼), 이로치(대표색 비교), OCR 키워드(이로치/배경/정화/그림자/지역폼), 한국어 타입 파싱 | ✗ | ✓ `VisualFeatureDetectorTest`(25) |
| `BarDetector.kt` | ~516 | 순수 픽셀 IV 막대 감지. 화이트 카드 3×5 셀 주 전략, 다크 카드 폴백 | ✗ | ✓ `BarDetectorTest`(5) |
| `PokemonEvaluator.kt` | ~1,062 | `PokemonMeta`, `MetaRankInfo`, `League`, `LeagueStat`, `CandidateResult`, **`PokemonDatabase`**(로딩/이름 매칭/폼/진화), `RecommendationType`, `Evaluation`, **`PokemonEvaluator`**(추천 로직) | 부분(`ensureLoaded(Context)`만) | ✓ `PokemonDatabaseTest`(22), `PokemonEvaluatorTest`(19) |
| `IvRankCalculator.kt` | ~178 | CPM 표(101개, Lv 1.0~51.0), CP 공식, 4,096 스프레드 Stat Product 순위·최적 레벨/CP | ✗ | ✓ `IvRankCalculatorTest`(6) |
| `ShowcaseCalculator.kt` | ~210 | 쇼케이스 점수식 + OCR에서 키/몸무게/사이즈 태그 파싱 | ✗ | ✓ `ShowcaseCalculatorTest`(11) |
| `EvaluatorSettings.kt` | ~199 | `EvaluatorConfig`(기준선 값) + `EvaluatorSettings`(SharedPreferences 저장/검증/요약) | 부분(`load/save/reset`) | ✓ `EvaluatorSettingsTest`(9) |
| `HistoryRepository.kt` | ~306 | `HistoryEntry` + `appraisal_history.json` 저장/갱신/삭제/JSON 직렬화 | 부분(`init(Context)`) | ✓ `HistoryRepositoryTest`(5) |
| `RankingUpdater.kt` | ~273 | PvPoke overall 랭킹 3개 리그 24시간 갱신·캐시·폴백, 순수 파서/빌더 | 부분 | ✓ `RankingUpdaterTest`(5) |
| `AppUpdater.kt` | ~361 | `version.json` 확인, APK 다운로드(리디렉션·검증), 설치 파일 경로 | 부분 | ✓ `AppUpdaterTest`(9) |

설계 원칙: **화면·서비스에 붙은 코드를 제외하면 Android 타입을 쓰지 않습니다.** 새 계산 로직을 넣을 때도
`android.*`를 import하지 않으면 JVM 테스트로 검증할 수 있습니다. `Context`가 필요한 부분은
`fun load(context: Context)`처럼 **얇은 경계 메서드**로 분리하고, 나머지는 순수 함수로 두는 패턴을 유지하세요.

### 3.3 레이아웃 (`app/src/main/res/layout/`)

| 파일 | 주요 뷰 id |
| --- | --- |
| `activity_main.xml` | `tabLayout`, `panelOverlay`, `panelHistory`, `btnOverlayPermission`, `btnStartOverlay`, `btnStopOverlay`, `statusOverlayPermission`, `statusService`, `tvRankingStatus`, `btnUpdateRankings`, `sbMinIv`, `tvThresholdIv`, `spPvpRank`, `tvThresholdPvpRankLabel`, `spPvpTier`, `spRaidTier`, `swProtectRare`, `tvThresholdSummary`, `btnResetThresholds`, `tvAppVersion`, `tvAppUpdateStatus`, `btnCheckUpdate`, `etHistorySearch`, `spHistorySort`, `tvHistorySummary`, `rvHistory`, `tvHistoryEmpty`, `btnCompare` |
| `view_overlay_button.xml` | `tvFabBadge` (플로팅 `IV` 원형 버튼) |
| `view_overlay_card.xml` | `dragHandle`, `btnClose`, `tvName`, `tvCp`, `tvIv`, `chipShiny`, `chipBackground`, `formChips`, `btnAtkMinus/tvAtk/btnAtkPlus`, `pbAtk`, (def/sta 동일), `tvVerdict`, `tvReason`, `tvShowcase`, `leagueBox`, `tvGreat`, `tvUltra`, `tvMaster`, `tvEvolutions`, `tvTierInfo`, `tvNote`, `btnReanalyze`, `btnEditName`, `btnHistory`, `btnCloseCard`, `btnOverlayOff` |
| `view_name_picker.xml` | `etNameSearch`, `tvPickerHint`, `lvNames`, `btnPickerClose` |
| `view_showcase_input.xml` | `etShowcaseHeight`, `etShowcaseWeight`, `chipSizeNone/Xs/Xl/Xxl`, `tvShowcaseInputPreview`, `btnShowcaseCancel`, `btnShowcaseApply` |
| `item_history.xml` | `cbSelect`, `historyBody`, `tvHistoryName`, `tvHistorySub`, `tvHistoryTags`, `tvHistoryRanks`, `btnDeleteHistory` |
| `item_picker_name.xml` | `tvPickerKo`, `tvPickerEn` |

기타 리소스: `res/values/strings.xml`(약 152개 문자열, **모든 사용자 노출 문구는 여기**), `colors.xml`
(`bar_orange`, `bar_pink` 등), `themes.xml`, `drawable/bg_*.xml`(카드·칩·비교 셀 배경),
`mipmap-anydpi-v26/ic_launcher*.xml`(adaptive icon), `xml/file_paths.xml`(FileProvider).

### 3.4 `AndroidManifest.xml`

- 권한: `SYSTEM_ALERT_WINDOW`, `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES`
- `MainActivity` (`exported=true`, `launchMode="singleTop"`) — `EXTRA_OPEN_TAB`로 기록 탭 바로 열기
- `OverlayService` (`exported=false`, `foregroundServiceType="mediaProjection"`)
- `androidx.core.content.FileProvider` authority `${applicationId}.fileprovider`

### 3.5 데이터 자산

#### `assets/pokemon_db.json` — 도감 + 종족값 + 쇼케이스 기준값

JSON **배열**, 원소 **1,754개**. 모든 원소가 아래 키를 전부 갖습니다(선택 키는 504개만).

| 필드 | 타입 | 의미 / 사용처 |
| --- | --- | --- |
| `speciesId` | string | PvPoke `speciesId` (예: `bulbasaur`, `ninetales_alolan`, `charizard_mega_x`, `giratina_origin`). **PK**, 폼·랭킹·진화 연결 키 |
| `dex` | int | 도감 번호 1~1025 |
| `ko` | string | 한국어 표시 이름(폼 포함: `알로라 나인테일`, `그림자 이상해씨`, `메가 리자몽 X`) |
| `baseKo` | string | 폼 접두어를 뺀 기본 한국어 이름(폼 탐색·그림자 이름 조합용) |
| `en` | string | 영어 이름(PvPoke 표기) |
| `types` | string[] | PvPoke 타입 id (`grass`, `poison`, `dark` …). **지역폼 자동 선택**에 사용 |
| `atk` / `def` / `sta` | int | 종족값 |
| `baseHeight` | double | 종 기준 키(m) — 쇼케이스 `800 × (개체키/기준키)` |
| `baseWeight` | double | 종 기준 몸무게(kg) — `150 × (개체몸무게/기준몸무게)` |
| `familyId` | string\|null | PvPoke 진화 계열 id |
| `parent` | string\|null | 진화 부모 `speciesId`(일부 계열은 parent→child로만 연결) |
| `evolutions` | string[] | 직접 진화 대상 `speciesId` 목록. `evolutionCandidates()`가 BFS로 확장 |
| `tags` | string[] | `legendary`, `mythical`, `ultrabeast`, `starter`, `shadoweligible` 등 |
| `shadow` | bool | 그림자 폼 여부 (**483개**) |
| `mega` | bool | 메가/원시 여부 (**64개**) |
| `defaultForm` | bool | 기본 폼 여부 (**1,003개**) — 이름 매칭 우선순위·폼 칩 기준 |
| `baseAliasPriority` | int | 이름 충돌 시 우선순위(작을수록 우선) |
| `aliases` | string[] | 추가 검색 별칭 |
| `nRgb` | int (0xRRGGBB) | PokéAPI 일반 스프라이트 대표색 — **504개만** |
| `sRgb` | int (0xRRGGBB) | PokéAPI 이로치 스프라이트 대표색 — **504개만** |
| `shinyDistinct` | bool | 일반/이로치 대표색 차이가 커서 색 비교를 허용하는 종 — **504개만** |

예시(첫 원소):

```json
{
  "speciesId": "bulbasaur", "dex": 1, "ko": "이상해씨", "baseKo": "이상해씨",
  "en": "Bulbasaur", "types": ["grass", "poison"],
  "atk": 118, "def": 111, "sta": 128,
  "baseHeight": 0.7, "baseWeight": 6.9,
  "familyId": "FAMILY_BULBASAUR", "parent": null, "evolutions": ["ivysaur"],
  "tags": ["starter", "shadoweligible"],
  "shadow": false, "mega": false, "defaultForm": true,
  "baseAliasPriority": 0, "aliases": []
}
```

> **주의**: 이 JSON을 만드는 **생성 스크립트는 저장소에 없습니다.** 데이터는 PvPoke
> `gamemaster/pokemon.json` + PokéAPI(한국어 이름, 스프라이트 대표색)에서 외부에서 만들어 커밋된 것입니다.
> 도감을 갱신하려면 같은 스키마를 유지한 채 재생성하고, 아래 불변식을 깨지 않는지 확인하세요.
>
> - `speciesId` 중복 없음, `dex` 1~1025 전부 존재
> - `baseAtk/baseDef/baseSta > 0`
> - `ko`, `baseKo`, `en` 비어 있지 않음
> - `nRgb`/`sRgb`/`shinyDistinct`는 **셋이 함께** 있거나 함께 없어야 함
> - 그림자 폼 이름은 `"그림자 " + baseKo` 규칙, 지역폼은 `"알로라 " + baseKo` 규칙을 따름
>   (이 규칙이 `formOptions()`, `shadowFormOf()`의 문자열 조합과 직접 연결됨)

#### `assets/rankings_default.json` — 번들 기본 랭킹

```json
{
  "updated": "2026-12-16",
  "source": "PvPoke overall rankings (pvpoke.com)",
  "leagues": {
    "1500":  { "melmetal": { "rank": 1, "score": 94.1, "rating": 427 }, "...": {} },
    "2500":  { "...": {} },
    "10000": { "...": {} }
  }
}
```

- 키 `"1500"`(슈퍼) 1,157종, `"2500"`(하이퍼) 853종, `"10000"`(마스터) 410종.
- 각 항목은 `rank`, `score`, `rating`만 유지합니다. `tier`는 저장하지 않고 **점수에서 파생**
  (`MetaRankInfo.tierForScore`: ≥90 S, ≥80 A, ≥70 B, ≥60 C, 그 미만 D).
- `RankingUpdater`가 내려받는 캐시 파일도 **같은 스키마**에 `lastUpdated`(epoch ms),
  `updated`, `updatedAt`(ISO UTC)를 더한 형태입니다.

### 3.6 단위 테스트 (`app/src/test/java/com/pogoivoverlay/`) — 총 116개

| 파일 | @Test 수 | 검증 대상 |
| --- | ---: | --- |
| `PokemonDatabaseTest.kt` | 22 | 1,754종 로딩, 도감 1~1025 완전성, 종족값, 한/영 이름·폼·메가·오리진 매칭, 정규화, 퍼지 매칭, 진화 후보, 폼/타입 매칭 |
| `PokemonEvaluatorTest.kt` | 19 | 추천 분기(100%/PvP/레이드/박사행), 기준선 반영, 이로치·배경 보호, 진화 후보 반영 |
| `VisualFeatureDetectorTest.kt` | 25 | 그림자 픽셀 판정(보라 하늘·정화/강화 버튼), 이로치 대표색 판정, OCR 키워드, 타입 파싱 |
| `BarDetectorTest.kt` | 5 | 화이트 카드 3×5 셀, 15 핑크, 폴백, 실패 시 `detected=false` |
| `AppUpdaterTest.kt` | 9 | 매니페스트 파싱, 버전 비교, 1시간 스로틀, 리디렉션 해석, APK 크기 검증 |
| `EvaluatorSettingsTest.kt` | 9 | 기본값, sanitize/clamp, 티어 통과 규칙, describe/summary, map 직렬화 |
| `ShowcaseCalculatorTest.kt` | 11 | 점수식, XXL 보너스, OCR 파싱(키/몸무게/사이즈), 불완전 입력 |
| `IvRankCalculatorTest.kt` | 6 | CP 공식, CPM, 순위/퍼센트, Rank1, 마스터 CP |
| `HistoryRepositoryTest.kt` | 5 | JSON 왕복, NULL 처리, 태그 라인, buildEntry 매핑 |
| `RankingUpdaterTest.kt` | 5 | 랭킹 파서, 캐시 JSON 빌더, 24시간 due 판정 |

테스트를 고칠 때: 데이터 개수(1,754)나 특정 종의 종족값을 하드코딩한 테스트가 있으므로
`pokemon_db.json`을 갱신하면 **`PokemonDatabaseTest`를 함께 갱신**해야 합니다.

---

## 4. 실행 흐름 (사용자 관점)

1. 앱 실행 → `PokemonDatabase.ensureLoaded()`, `HistoryRepository.init()`, `EvaluatorSettings.load()`,
   `RankingUpdater.updateIfDue(force=false)`, `AppUpdater.checkForUpdate(force=false)` (1시간 스로틀).
2. `다른 앱 위에 표시` 권한(`Settings.ACTION_MANAGE_OVERLAY_PERMISSION`) 허용.
3. `화면 캡처 허용 후 오버레이 시작` → `MediaProjectionManager.createScreenCaptureIntent()` →
   `resultCode`/`data`를 `OverlayService`로 전달.
4. 서비스: `startAsForeground()`(Android 14+는 `getMediaProjection()` **이전에** 필수) →
   `getMediaProjection()` → `registerCallback()` → `createVirtualDisplay()` → `showFab()`.
5. 포켓몬 GO 평가 화면에서 FAB 탭 → 캡처·분석 → 결과 카드 + 기록 자동 저장.
6. `−/+`·이름 변경·폼 칩·이로치/배경 칩·쇼케이스 입력 → 카드 재계산 + **같은 기록 갱신**.
7. 종료: FAB 길게 누르기(0.55초) / 카드 `오버레이 끄기` / 알림 `중지`.

---

## 5. 핵심 파이프라인 (코드 수준)

### 5.1 화면 캡처 → 분석

`OverlayService` (Android 의존 구간)

- `onFabTapped()` — `pendingCapture`(AtomicBoolean)로 중복 방지 → `closePicker()`/`closeShowcaseInput()` →
  `scheduleCaptureTimeout()` → 캡처 스레드에서 `drainImages(reader)`(묵은 프레임 폐기) →
  메인 스레드에서 **FAB `INVISIBLE`, 카드 `GONE`** → **140ms 대기** → `acquireAndAnalyze(reader, 0)`.
  (오버레이가 캡처 화면에 찍히지 않게 하려는 장치이며, 뷰를 숨기면 새 프레임이 생깁니다.)
- `acquireAndAnalyze()` — `reader.acquireLatestImage()`가 null이면 **60ms 간격 최대 25회 재시도**,
  `imageToBitmap()`(`rowStride` 패딩 제거) → `IvAnalyzer.analyze(bitmap)` → bitmap recycle →
  메인 스레드에서 타임아웃 해제, `restoreOverlayVisibility()`, `showResult(analysis)`.
- `createVirtualDisplay()` — 화면 전체 크기, `PixelFormat.RGBA_8888`, `maxImages = 2`,
  `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, 콜백 스레드는 캡처 `HandlerThread`.
  `onConfigurationChanged()`에서 **VirtualDisplay를 재생성**(회전 대응).
- `screenSize()` — API 30+는 `maximumWindowMetrics.bounds`, 그 미만은 `defaultDisplay.getRealMetrics()`.

### 5.2 OCR (`IvAnalyzer`)

- 인식기 2개: `KoreanTextRecognizerOptions` + `TextRecognizerOptions.DEFAULT_OPTIONS`(라틴).
  초기화 실패해도 앱은 동작(둘 중 되는 것만 사용).
- **두 번 인식**: ① 전체 화면 ② **중상단 크롭(y = 25%~65%, 1.6배 확대)**.
  크롭 결과의 `boundingBox.top`은 `top + round(t / 1.6)`로 원본 좌표로 되돌립니다.
- 크롭 라인을 **먼저**, 전체 라인을 뒤에 합칩니다(작은 이름이 묻히지 않게).
- `Tasks.await(..., 15, TimeUnit.SECONDS)`, 실패/모델 없음/오프라인은 조용히 무시.
- 반환: `IvAnalyzer.Analysis` — `fullText`, `pokemonName`, `meta`, `cp`, `atk/def/sta`,
  `barsDetected`, `barsFound`, `ocrOk`, `isShiny`, `shinyFromOcr`, `shinyFromColor`, `shinyConfidence`,
  `hasBackground`, `backgroundConfidence`, `isShadow`, `shadowFromOcr`, `shadowConfidence`,
  `typeIds`, `heightM`, `weightKg`, `sizeTag`, `formHint`, `showcase`, `visualNote`.

### 5.3 값 파싱

| 값 | 방법 | 규칙 |
| --- | --- | --- |
| CP | `parseCp()` | `CP[:.]?` 정규식 → 느슨한 정규식 → 상단 24% 이내 줄의 첫 숫자. `O/o→0`, `l/I→1` 보정, **10~6500**만 인정, 날짜/시각 패턴 제외 |
| 타입 | `parseTypes()` → `VisualFeatureDetector.typesInLines()` | 화면 세로 **38%~62%** 줄 우선, 실패 시 슬래시·파이프·가운뎃점이 든 줄을 보조로 사용. 줄 전체가 타입 이름 1~2개일 때만 인정 |
| 지역폼 단서 | `VisualFeatureDetector.regionFormIn()` | `알로라/가라르/히스이/팔데아`(+영문) |
| 키 | `ShowcaseCalculator.parseHeight()` | `0.85m`, `0,85 m`, `미터` 등, 0.1~20.0 |
| 몸무게 | `parseWeight()` | `12.34kg` 등, 0.1~999.9 |
| 사이즈 | `parseSizeTag()` | `XXS/XS/XL/XXL` 단어 경계, 강한 신호 우선(XXL>XL>XS>XXS) |

### 5.4 종/폼 매칭 (`PokemonDatabase`)

- 초기화: `ensureLoaded(context)`(앱/서비스 시작) 또는 JVM 테스트용 `ensureAutoLoaded()`(클래스패스 리소스).
  `loadFromJson(dbJson, rankingsJson, fromCache)`가 인덱스(`byId`, `byDex`, `byParent`)와
  `matchKeys`(정규화 이름 + 우선순위 + 한글 여부)를 만듭니다.
- `normalizeName()` — 소문자화, `그림자/정화된/정화/shadow/purified` 제거, 문자·숫자만 남김.
- `findByNameLines(lines, formHint, typeIds, shadow)` — 3단계:
  1. **정확 일치**(줄 전체 == 이름/별칭)
  2. **부분 포함**(`CP3456망나뇽`, `망나뇽 수컷`) — 가장 긴 키 우선
  3. **퍼지 Levenshtein**(`망나룡` → `망나뇽`) — 길이 차 ±2 버킷, 허용 거리 1~2,
     `UI_NOISE`(평가/공격/방어/체력/사탕…) 단어 포함 줄 제외, 숫자 포함 줄 제외
- 폼 보정 순서: `formHint`(지역폼) → `matchFormByTypes()`(화면 타입과 정확히 일치하는 같은 `dex` 폼) →
  `shadowFormOf()`(그림자).
- `formOptions()` — 같은 `dex`의 일반/알로라/가라르/히스이/팔데아/그림자 후보를 카드 폼 칩용으로 수집.
- `evolutionCandidates()` — `evolutions` + `parent` 관계 BFS, 수집된 종의 메가/원시 폼 추가,
  스캔한 종이 항상 첫 번째.
- `search(query, limit=60/80)` — 이름 선택 창용. 빈 검색어면 기본 폼을 도감번호 순으로.

### 5.5 시각 특징 판정 (`VisualFeatureDetector`)

**모두 휴리스틱이며, 임계값은 실기기 스크린샷을 보고 조정된 값입니다.** 좌표는 화면 비율(%)입니다.

#### 그림자 — `detectShadow(pixels, w, h, ocrShadow)`
- OCR에 `정화`/`그림자`/`Shadow`가 있으면 즉시 `confidence 1.0`으로 그림자.
- 픽셀: ① 상단 좌우 모서리 하늘이 **짙은 보라/남색**
  (`b > r && b > g+25 && r < 80 && g < 50 && b in 55..150`) 비율 **≥ 0.40**
  (좌: x 0~22%, y 6~22% / 우: x 78~100%, y 12~22% — 오른쪽 위 즐겨찾기 별 회피)
  ② 동작 버튼 자리(x 18~40%, y 58~67%)에 **분홍/살구 정화 버튼** ≥ 0.08 또는
  **연두 강화 버튼이 없음**(< 0.08).
- `visualShadow = purpleSky && (salmonButton || !greenButton)`, confidence 0.95(정화 버튼 동반) / 0.75.
- 목적: 쌔비냥 같은 **일반 악 타입**(어두운 갈색 하늘 + 주황 지평선 + 초록 강화 버튼)을 그림자로 오인하지 않기.

#### 이로치 — 두 갈래
1. **OCR 우선**: `shinyKeywordIn()` = `이로치`/`반짝`/`shiny`/`✨` → `shinyFromOcr=true`, confidence 1.0.
2. **대표색 비교**(v2.2.2): `detectShinyByColor(pixels, w, h, meta, isShadow)`
   - 즉시 포기: 그림자 화면(보라 오라가 스프라이트를 물들임), `meta == null`,
     `shinyDistinct != true`, `nRgb`/`sRgb` 없음, 두 기준색 거리 < 50.
   - 하늘 배경색을 상단 좌우(x 5~15%, 85~95%, y 10~20%)에서 24단위 bin으로 수집.
   - 스프라이트 영역: **x 38~62%, y 17~33%**(CP 호 안쪽), 2px 간격 샘플링.
   - 제외 픽셀: 거의 흰색(`min ≥ 205` & 채도 낮음), 거의 검정(`max ≤ 45`), 하늘과 유사한 bin.
   - 판정: 전경 ≥220px, 가중 색거리에서 이로치 쪽이 **46 이상** 더 가까운 비율 ≥ **0.45**,
     이로치 기준색에 절대적으로 가까운(RGB ≤60 또는 색도 ≤0.13) 비율 ≥ **0.40**,
     일반 쪽 우세 비율 ≤ **0.18** → 그때만 true(색 추정 confidence 0.65).
   - 대상은 **504종**(색 차이가 뚜렷한 종)뿐. Gengar·Zapdos·Pikachu·Bulbasaur 처럼 이로치 색이 거의 같은 종은
     데이터에서 아예 빠져 있어 **자동으로 켜지지 않습니다**(카드 칩으로 수동 표시).

#### 특별배경 — `specialBackgroundKeywordIn()`
- OCR에 `스페셜배경`/`특별배경`/`special background`가 있을 때만 true. **픽셀 추정 없음**(v2.2.1에서 제거).

#### 막대 — `BarDetector.detect(pixels, w, h)`
- 호출 전 `IvAnalyzer.detectBars()`가 폭 **600px**로 축소.
- 주 전략(화이트 카드): 스캔 y 42~97%, x 2~90%. 막대 몸통 run(길이 16~70% 폭, 채움 ≥78%)을 찾고
  양옆이 순백(`≥242`)인 행만 사용 → 3개 밴드로 그룹화 → 좌우 정렬·간격이 일정한 삼중항 선택 →
  각 밴드를 3등분한 5칸(총 15칸) 중심에서 3×3 평균색 샘플링.
- 색: 채움 주황/금 `#EE9A23`, `#F3A530`, IV 15는 코랄핑크 `#E16472`, `#DE596A`, 빈 칸 회색.
- 폴백(다크 카드/구 UI): 주황/핑크 run 길이를 인접 회색 트랙으로 외삽해 `round(fill/full*15)`.
- 결과: `Result(atk, def, sta, detected, barsFound, method)` — `method`는 `"whitecard"`/`"darkcard"`/`"none"`.

### 5.6 평가 (`PokemonEvaluator.evaluate`)

입력: `meta`, `atk/def/sta`(0~15로 clamp), `config = EvaluatorSettings.current()`, `isShiny`, `hasBackground`.
출력: `Evaluation`(`headline`, `reason`, `tierLine`, `type`, `great/ultra/master`, `candidates`, `isShiny`,
`hasBackground`, `formLabel`, `ivPercent`…).

- 후보 = `evolutionCandidates(meta)` 전체에 대해 리그별 `LeagueStat` 생성
  (슈퍼/하이퍼는 `IvRankCalculator.rankForCap`, 마스터는 IV%만 + `PokemonDatabase.ranking`).
- `pickBest()` — PvPoke 랭킹이 있는 후보 중 `티어 → 메타 rank → 개체값 %` 순으로 최선, 없으면 개체값 % 우선.
- 레이드 티어는 **종족값 공격**에서 파생: ≥270 S, ≥240 A, ≥210 B, ≥180 C, 그 미만 D.
- 분기 순서(위에서 먼저 맞는 것이 채택됨):

| 순서 | 조건 | 결과 타입 / 헤드라인 |
| --- | --- | --- |
| 1 | `total == 45` | `PERFECT` — `✨ 100% / 고개체 보관` |
| 2 | `pvpTop`(슈퍼/하이퍼 중 **티어+개체값 순위** 모두 통과) **이고** `pvpSpread`(저공고방체) **이고** `!(masterTop && masterSpread)` | `PVP` — `⚔️ 배틀리그 유망주` |
| 3 | `raidTop` 또는 `masterTop` 이고 레이드 스프레드 조건 | `RAID_MASTER` — `🌟 보관 추천` |
| 4 | 기준을 S/A로 올렸을 때 B티어 + 고개체(서브 딜러) | `RAID_MASTER`(사유 문구만 다름) |
| 5 | 그 외 | `TRANSFER` — `🔄 사탕 / 교환 / 박사행 추천` |

- 스프레드 정의: `lowAttack = atk ≤ 5`, `strongBulk = def ≥ 12 && sta ≥ 12`,
  `pvpSpread = (lowAttack && def+sta ≥ 22) || (atk ≤ 8 && strongBulk)`,
  `raidSpread = total ≥ 37 || (atk ≥ 13 && total ≥ 33)`,
  `masterSpread = atk ≥ 13 && def ≥ 12 && sta ≥ 12`.
- `protectRare()` — `config.protectShinyAndBackground`가 켜져 있고 `isShiny || hasBackground`이며
  결과가 `TRANSFER`일 때만 `SHINY_BACKGROUND`(`✨ 이로치 / 배경 보관 추천`)로 바꿉니다.
  **다른 추천은 건드리지 않습니다.**
- `meta == null`이면 `evaluateUnknown()`이 이름·리그 정보 없이 개체값 스프레드만으로 판정합니다.

#### 기준선 (`EvaluatorSettings` / `EvaluatorConfig`)

| 키(SharedPreferences `evaluator_settings`) | 기본값 | 선택지 |
| --- | --- | --- |
| `minHighIvPercent` | **82** | 앱 UI는 70~100 **1% 단위 슬라이더**(`sbMinIv`). `HIGH_IV_OPTIONS` 상수(70/75/80/82/85/87/90/91/95/96/98/100)는 현재 UI에서 쓰이지 않음 |
| `maxPvpRank` | **100** | 20 / 50 / 100 / 200 / 300 / 500 |
| `minPvpMetaTier` | **"B"** | S / A / B / C / `"ALL"` |
| `minRaidTier` | **"B"** | 동일 |
| `protectShinyAndBackground` | **true** | bool |

- 티어 통과 규칙: `null` 또는 `"D"`는 **항상 불통과**, `"ALL"`은 모두 통과, 그 외 `tierRank(tier) ≤ tierRank(min)`.
- `sanitize()`가 모든 입력을 보정합니다(퍼센트 70~100, 순위는 목록에서 가장 가까운 값, 티어는 허용 목록).
- `EvaluatorSettings.current()`는 **프로세스 전역 캐시**입니다. `MainActivity`에서 저장하면 즉시 갱신되고,
  `OverlayService.onCreate()`에서 `load()`합니다.

### 5.7 쇼케이스 (`ShowcaseCalculator`)

```
키 점수      = 800 × (개체 키 / baseHeight)
몸무게 점수  = 150 × (개체 몸무게 / baseWeight)
개체값 점수  = 50 × ((atk+def+sta) / 45)
XXL 보너스   = 178 (사이즈 태그가 XXL일 때만)
총점         = 위 합
```

- 키나 몸무게를 모르면 해당 항목 0, `Breakdown.complete = false` → 카드에는 `최소 …점`으로 표시.
- 카드의 `tvShowcase`를 탭하면 `view_showcase_input.xml` 창이 떠 키/몸무게/사이즈를 직접 입력·미리보기 후 적용.
- 적용 시 `curHeightM/curWeightKg/curSizeTag`가 갱신되고, `showcaseScore`는 **완전할 때만** 기록에 저장.

### 5.8 결과 카드 & 기록

- `showResult()` — 분석값을 `cur*` 필드에 저장 → `ensureCard()` → `updateCardUi()` → **자동 저장**
  (`HistoryRepository.add(buildEntry(...))`), `curHistoryId` 기억.
- 이후 `−/+`, 이름 변경, 폼 칩, 이로치/배경 칩, 쇼케이스 적용 → `updateCardUi()` + `updateCurrentHistory()`
  (같은 `id`·같은 `timestamp`로 **갱신**, 새 기록을 만들지 않음).
- `nextHistoryId()` = `max(System.currentTimeMillis(), 기존 최대 id + 1)`.
- 카드 하단 `tvNote`에는 OCR 실패/미인식 종/자동 추정(색·배경·그림자)/막대 신뢰도/현재 기준선 요약/
  "기록에 자동 저장됨"이 줄 단위로 쌓입니다. **디버깅할 때 가장 먼저 볼 곳**입니다.
- 기록 저장소: `filesDir/appraisal_history.json` (최신이 앞). 원자적 쓰기(`.tmp` → rename).
  `HistoryEntry` 필드는 `great/ultra`의 순위·%·최적 Lv/CP·메타 rank·티어·진화 후보 종,
  `master*`, `raidTier`, `isShiny`, `hasBackground`, `formLabel`, `showcaseScore`.

### 5.9 PvPoke 랭킹 자동 갱신 (`RankingUpdater`)

- 원본(인증 불필요, PvPoke master 브랜치 overall/all):
  `https://raw.githubusercontent.com/pvpoke/pvpoke/master/src/data/rankings/all/overall/rankings-{1500,2500,10000}.json`
- 24시간마다(`isDue`) 시도, 캐시 `filesDir/pvpoke_rankings_cache.json`, prefs `pogo_ranking_updater`
  (`last_attempt`, `last_message`). 실패해도 `assets/rankings_default.json`으로 계속 동작.
- 성공 시 `PokemonDatabase.loadRankingsJson(json, fromCache = true)`로 **즉시 핫스왑**.
- `PokemonDatabase.rankingUpdatedLabel()` / `isRankingFromCache()`가 UI 상태 표시에 쓰입니다.

---

## 6. 저장되는 상태 (수정 시 지워지면 안 되는 것)

| 위치 | 내용 | 정의 |
| --- | --- | --- |
| `filesDir/appraisal_history.json` | 분석 기록 | `HistoryRepository` |
| `filesDir/pvpoke_rankings_cache.json` | 내려받은 PvPoke 랭킹 | `RankingUpdater.CACHE_FILE` |
| `cacheDir/updates/pogo-iv-overlay-update.apk` | 다운로드한 업데이트 APK | `AppUpdater.updateFile()` |
| SharedPreferences `evaluator_settings` | 추천 기준선 5개 값 | `EvaluatorSettings` |
| SharedPreferences `pogo_app_updater` | `last_check`(업데이트 확인 시각) | `AppUpdater.PREFS` |
| SharedPreferences `pogo_ranking_updater` | `last_attempt`, `last_message` | `RankingUpdater.PREFS` |

앱 데이터 삭제/패키지 변경(`applicationId`) 시 **기록이 모두 사라집니다.** `applicationId`를 바꾸면
기존 사용자와 완전히 다른 앱이 되어 업데이트도 불가능합니다.

---

## 7. 알려진 한계 (수정 전에 이해할 것)

1. **픽셀 휴리스틱**: 그림자(하늘 색 + 버튼 색), 이로치(대표색), 막대(카드 레이아웃)는 모두 좌표·색 임계값 기반입니다.
   게임 UI가 바뀌거나 해상도/비율이 크게 다르면 오작동합니다. 임계값을 만질 때는
   `VisualFeatureDetectorTest`/`BarDetectorTest`의 **합성 픽셀 테스트를 함께 갱신**하고,
   되도록 실기기 스크린샷으로 확인하세요. (이 환경에서는 실기기 검증이 불가능합니다.)
2. **이로치 색 추정의 적용 범위**: `shinyDistinct = true`인 **504종만**. 색이 비슷한 이로치는 자동 감지하지 않으며,
   조명·배경에 따라 틀릴 수 있어 카드에 "색상으로 이로치 추정"이라고 **솔직히 표시**합니다.
   그림자 화면은 항상 제외됩니다.
3. **특별배경**: OCR 문구가 있을 때만. 게임이 문구를 노출하지 않으면 자동으로 켜지지 않습니다(칩으로 수동).
4. **막대 인식**: 해상도·UI 변경에 취약. 사용자는 카드 `−/+`로 보정할 수 있고, 보정값이 기록에 반영됩니다.
5. **OCR**: ML Kit 한국어 모델은 **Google Play 서비스가 있는 기기에서 첫 사용 시 내려받습니다.** 오프라인 첫 실행,
   커스텀 별명, 특수 폼 이름은 실패할 수 있어 `✏️ 이름 변경` 경로가 있습니다.
6. **쇼케이스 점수는 예상치**입니다(공식 점수 아님). 종 기준 키·몸무게와 표준식 기반.
7. **IV 순위**는 레벨 50 상한 Stat Product 기준이며 실제 배틀 성능(기술·매치업)과 다를 수 있습니다.
8. **인앱 설치**는 이 개발 환경에서 검증할 수 없습니다(권한 화면·패키지 설치). 서명 일치가 전제입니다.
9. **데이터 생성 스크립트 부재**: `pokemon_db.json`, `rankings_default.json`을 만든 코드가 저장소에 없습니다.
10. **게임 약관**: 화면 캡처 기반 자동화는 이용 약관 위반으로 간주될 수 있습니다. 앱은 비공식 도구이며
    README·Release 본문에도 이 고지가 들어 있습니다. 이 고지를 삭제하지 마세요.

---

## 8. 안전한 수정 가이드

### 8.1 무엇을 어디서 고치나

| 하려는 일 | 고칠 곳 | 함께 볼 것 |
| --- | --- | --- |
| 추천 문구/판정 로직 | `PokemonEvaluator.evaluate()` | `PokemonEvaluatorTest`, `EvaluatorSettings` 기본값 |
| 기준선 항목 추가 | `EvaluatorConfig` + `EvaluatorSettings`(키/기본값/sanitize/toMap/fromMap/describe) + `activity_main.xml`/`MainActivity` UI | `EvaluatorSettingsTest`, `HistoryEntry`에는 영향 없음 |
| 새 리그 추가 | `League` enum + `PokemonDatabase.LEAGUE_*` + `Evaluation`/`LeagueStat`/`HistoryEntry` + `leagueLine()`/비교 표 | `rankings_default.json`에 리그 키 필요, 테스트 다수 수정 |
| 도감 필드 추가 | `PokemonMeta` + `PokemonDatabase.loadFromJson()` + `pokemon_db.json` | `PokemonDatabaseTest` |
| 이름 매칭 개선 | `PokemonDatabase.normalizeName()/findByNameLinesExact()/UI_NOISE` | `PokemonDatabaseTest`(퍼지·정규화 케이스) |
| 그림자/이로치 임계값 | `VisualFeatureDetector` 상수 | `VisualFeatureDetectorTest` |
| 막대 감지 | `BarDetector` 스캔 비율·색 상수 | `BarDetectorTest` |
| 카드 UI 요소 | `view_overlay_card.xml` + `OverlayService.updateCardUi()` | viewBinding id 이름 일치 |
| 기록 항목 추가 | `HistoryEntry` + `toJson/parseJson` + `buildEntry()` + `item_history.xml`/비교 표 | `HistoryRepositoryTest`(JSON 왕복) |
| 업데이트 정책 | `AppUpdater` 상수(스로틀/최소 크기/URL) | `AppUpdaterTest` |

### 8.2 절대 하지 말 것

- `app/pogo-shared.keystore` 삭제·재생성, `signingConfigs`/`debug.signingConfig` 제거.
- `versionCode`를 올리지 않고 릴리스(사용자에게 "새 버전"이 영원히 안 뜸).
- `app/build.gradle.kts`와 `version.json`의 버전을 서로 다르게 두기.
- `applicationId`/`namespace` 변경(기존 설치·기록과 단절).
- `pokemon_db.json` 스키마를 코드와 다르게 바꾸기(로딩은 `opt*`라 조용히 기본값으로 채워져 **버그가 숨습니다**).
- 저장소를 Private으로 전환(자동 업데이트·무인증 다운로드 실패).
- 테스트를 깨뜨린 채 `main`에 푸시(CI가 APK 배포를 막음).

### 8.3 검증 명령

```bash
# 단위 테스트 (JDK 17 + Android SDK compileSdk 34 필요)
./gradlew testDebugUnitTest

# APK 빌드
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk

# Lint
./gradlew lintDebug

# HTML 리포트
# app/build/reports/tests/testDebugUnitTest/index.html
```

CI는 `./gradlew`가 아니라 `gradle`(setup-gradle이 설치)을 쓰지만 명령 자체는 동일합니다.
v2.2.2 커밋 `c6f9b26`의 CI(run `49965556687`)와 이 문서를 추가한 커밋의 CI(run `50105393648`)는 모두
**테스트·빌드 성공**입니다. ("현재 최신 run 번호"는 바뀌므로 문서에 고정하지 마세요.)

### 8.4 자주 하는 실수

- `PokemonDatabase.kt`를 찾음 → 없습니다. `PokemonEvaluator.kt` 안에 있습니다.
- `PokemonDatabase`가 매번 파일을 읽는다고 가정 → **한 번만 로드**하고 `loaded` 플래그로 재사용합니다
  (랭킹만 `loadRankingsJson`으로 교체 가능).
- `HistoryRepository`를 `init()` 없이 사용 → 파일 경로가 null이라 저장이 조용히 무시됩니다.
- 순수 로직 클래스에 `android.util.Log`/`Context`를 넣음 → JVM 테스트가 컴파일 단계에서 깨집니다.
- 카드의 `tvNote`/`visualNote`를 "디버그 출력"으로 착각 → 실제로 **사용자에게 보이는 안내**입니다.
- 다이얼로그/토스트 문구를 코드에 직접 넣음 → 기존 패턴은 `strings.xml`입니다.

---

## 9. 빠른 참조 (상수)

| 상수 | 값 | 위치 |
| --- | --- | --- |
| `MAX_RANK` | 4096 | `IvRankCalculator` |
| `CPM` | 101개, Lv 1.0(0.094)~51.0(0.8453), 0.5 단위 | `IvRankCalculator` |
| `RANK_MAX_LEVEL` | 50.0 | `IvRankCalculator` |
| 쇼케이스 가중치 | 800 / 150 / 50 / XXL 178 | `ShowcaseCalculator` |
| 그림자 임계값 | 보라 하늘 ≥0.40, 정화 버튼 ≥0.08, 강화 버튼 ≥0.08(배제) | `VisualFeatureDetector` |
| 이로치 색 임계값 | margin 46, 전경 ≥220, 이로치 우세 ≥0.45, 절대 근접 ≥0.40, 일반 우세 ≤0.18, 기준색 거리 ≥50 | `VisualFeatureDetector` |
| 막대 축소 폭 | 600px (그림자·이로치 480px) | `IvAnalyzer` |
| OCR 크롭 | y 25~65%, 1.6배 | `IvAnalyzer` |
| CP 유효 범위 | 10~6500 | `IvAnalyzer.parseCp` |
| 업데이트 스로틀 | 1시간 | `AppUpdater.AUTO_CHECK_INTERVAL_MS` |
| 최소 APK 크기 | 1,000,000 bytes | `AppUpdater.MIN_APK_BYTES` |
| 리디렉션 최대 | 5회 | `AppUpdater.MAX_REDIRECTS` |
| 랭킹 갱신 주기 | 24시간 | `RankingUpdater.DAY_MS` |
| FAB 길게 누르기 | 550ms | `OverlayService.makeDraggable` |
| 캡처 숨김 대기 | 140ms, 재시도 25×60ms | `OverlayService` |
| 결과 카드 폭 | 최대 360dp | `OverlayService.ensureCard` |

---

## 10. 인수인계 요약 (TL;DR)

- **앱**: `com.pogoivoverlay`, v2.2.2(code 6), Kotlin/AGP 8.5.2/Gradle 8.7/JDK 17, minSdk 26/target 34.
- **구조**: `MainActivity`(설정·기록) + `OverlayService`(캡처·오버레이) + `IvAnalyzer`(오케스트레이션)
  + 순수 로직 6개(`VisualFeatureDetector`, `BarDetector`, `IvRankCalculator`, `ShowcaseCalculator`,
  `EvaluatorSettings`, `HistoryRepository`, `RankingUpdater`, `AppUpdater`의 순수 부분)
  + `PokemonEvaluator.kt`(`PokemonDatabase` 포함).
- **데이터**: `assets/pokemon_db.json`(1,754종/폼, `types`/`baseHeight`/`baseWeight`/`nRgb`/`sRgb`/`shinyDistinct`),
  `assets/rankings_default.json`(PvPoke 3리그).
- **릴리스**: 고정 키 `app/pogo-shared.keystore` 유지, **`versionCode`·`versionName`을 `app/build.gradle.kts`와
  루트 `version.json` 두 곳에 함께** 올리고 `main` 푸시 → CI가 테스트·APK·Release `latest-build` 갱신.
- **검증**: `./gradlew testDebugUnitTest` (116개), CI 그린 확인.
- **주의**: 모든 인식은 휴리스틱이며, 사용자가 카드에서 `−/+`·이름 변경·폼/이로치/배경 칩·쇼케이스 입력으로
  **직접 정정**할 수 있게 설계되어 있습니다. 새 기능도 이 "자동 + 1탭 정정" 패턴을 유지하세요.
