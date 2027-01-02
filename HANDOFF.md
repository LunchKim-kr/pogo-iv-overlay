# HANDOFF — 포고 개체값 도우미 (pogo-iv-overlay)

> 이 문서는 **다른 AI(Gemini 등) 또는 개발자가 이 저장소를 이어받아 안전하게 수정**할 수 있도록
> 코드·데이터·릴리스 규칙을 실제 저장소 내용과 1:1로 대조해 정리한 인수인계 문서입니다.
>
> - 기준 커밋: `2136177` (`fix: v3.2.0 CI 단위 테스트 수정`, 2026-12-30)
> - 기준 버전: **v3.5.0 / versionCode 12**
> - 저장소: <https://github.com/LunchKim-kr/pogo-iv-overlay> (Public, 기본 브랜치 `main`)
> - 주요 이력:
>   - `c6f9b26` — v2.2.2 (포켓몬 대표색 비교 기반 이로치 자동 인식)
>   - `82e179a` / `6630650` — v3.0.0 대규모 개편 (정밀 판정·CP 함정·레거시 진화 보류·다이맥스/정화 인식·IV 버튼/창 이동 버그 수정·3탭 UI·종별 정리·육성 비용·닉네임/박사행 복사)
>   - `c686449` — v3.1.0 (저장된 포켓몬 자동 인식 배너 + 스캔 카드 보관함 비교 표시)
>   - `0ec3554` / `2136177` — v3.2.0 (갤럭시 폴드 2·3분할 자동 감지/수동 영역 지정, 반짝반짝 인식·모래 50% 할인, 20년 이전 포획 인식·보호, 보관함 저장순 정렬)
>   - **v3.3.0** (그림자·다이맥스 상호배타 분리·사용자 수정 자동 보존, 의상 포켓몬 인식/보호, 파이리·리자드 등 진화체 인식 개선, 분할화면 CP 2.2x 업스케일·고대비 OCR 강화, 메가진화 보유 개체 분류 및 메가 폼 칩)
>   - **v3.4.0** (막대 신뢰도와 확인 전 저장 보류, 그림자/맥스 불확실 상태, CP 후보 비교·일치 확인, CP/기록 직접 수정, 진단 파일 공유)
>   - **v3.5.0** (전체 화면 분할 오탐 수정, 별명과 무관한 종 추정 `SpeciesInferer`, CP·HP·키·몸무게 오독 복구)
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
| 현재 버전 | `versionName = "3.5.0"`, `versionCode = 12` (`app/build.gradle.kts`, 루트 `version.json`) |
| SDK | `minSdk 26`, `targetSdk 34`, `compileSdk 34` |
| 언어/툴체인 | Kotlin 1.9.24, AGP 8.5.2, Gradle 8.7, JDK 17 |
| 화면 구성 | Material `TabLayout` 3탭 — `홈` / `보관함 · 비교` / `설정` |
| 서명 | 고정 키 `app/pogo-shared.keystore` (debug 빌드에 사용) |
| 배포 | GitHub Actions → artifact + Release 태그 `latest-build`의 `app-debug.apk` |
| 자동 업데이트 | 앱이 `main` 브랜치의 `version.json` 확인 → Release APK 다운로드 → 시스템 설치 |
| 도감 데이터 | `assets/pokemon_db.json` — **1,754종/폼**, 도감번호 1~1025 |
| 기본 랭킹 데이터 | `assets/rankings_default.json` — 슈퍼 1,157 / 하이퍼 853 / 마스터 410종 (`updated: 2026-12-16`) |
| 레거시 데이터 | `LegacyMoveDatabase.kt` — **71종** 특전기술·진화 보류 안내 내장 |
| 단위 테스트 | **181개** (`app/src/test/java/com/pogoivoverlay/`) |

### 1.2 핵심 기능 목록

1. **플로팅 IV 버튼**: 드래그·위치 기억, **캡처 직후 즉시 복구**(`…` 분석 표시), 길게 눌러 종료는 기본 OFF(설정에서 1초 롱프레스 ON).
2. **결과 카드**: 루트 뷰 드래그 이동·위치 기억, **미니/펼치기** 연속 스캔 모드, 닉네임 1탭 복사(`망나뇽98⑮⑭⑮` / `마릴리#31슈`), 5종 특수 칩(`✨ 이로치` / `🖼️ 배경` / `⚡ 다이맥스` / `🔥 거다이` / `💫 정화`) + 폼 칩, IV 바(`−/+`), **경고 박스**(정화 금지·정화 100% 불가·CP 상한 함정·레거시 진화 보류), **보관함 비교 박스**, 육성 비용(별의모래/사탕/XL), 쇼케이스 줄.
3. **저장된 포켓몬 자동 인식 배너 (v3.1.0)**: 오버레이 실행 중 1.2초 주기로 화면 변화가 있을 때만 **상단 CP 초경량 OCR** → 저장된 CP 일치 시 중앙 이름 OCR → 일치하면 화면 하단에 역할 배너(`👑 1군` / `⚔️ 슈퍼 1등` / `🗑️ 박사행` 등) 자동 표시 (드래그·위치 기억·탭 시 보관함 이동·설정 ON/OFF).
4. **정밀 판정 엔진 (v3.0.0)**: 공격 15 + 96~100% 최우선 육성, 89% 이하 일반 개체 박사행, 배틀리그 순위+실제 스탯 효율+CP 상한 함정 감별+저공격 우선(XL 종 예외), 그림자 공격 +20% 보정 및 정화 경고, 특전기술 진화 보류 안내.
5. **시각·OCR 인식**: 도감·이름 퍼지 매칭(`✏️ 이름 변경`), 지역폼(타입/키워드), 그림자(보라 하늘+정화 버튼+`화풀이`+측면 보라 오라 보조), 정화(`정화된`/`은혜갚기`), 다이맥스/거다이맥스(OCR+마젠타 맥스 배경), 이로치(OCR/대표색 비교, 설정 ON/OFF), 스페셜/로케이션 배경(OCR).
6. **보관함 · 종별 정리**: 중복 스캔 자동 병합(`addOrMerge`), `종별 정리`(진화계열 묶기/2마리+ 필터, 자동 역할 부여, **박사행 CP 검색어 복사**, 박사행 일괄 삭제) 및 `전체 목록`(정렬·체크 선택 가로 비교 표).
7. **설정 탭 통합**: 판정 기준선(고개체%·PvP 순위·PvP 효율%·티어·특수개체 보호), 오버레이/인식 옵션(자동 배너·미니 카드·색상 이로치·롱프레스 종료·위치 초기화), PvPoke 랭킹 갱신(24시간), 인앱 APK 업데이트(1시간 스로틀).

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
  "versionCode": 12,
  "versionName": "3.5.0",
  "apkUrl": "https://github.com/LunchKim-kr/pogo-iv-overlay/releases/download/latest-build/app-debug.apk",
  "notes": "v3.4.0: 막대를 확실히 읽지 못하면 자동 저장하지 않고 확인 요청(박사행·일괄 삭제에서도 제외), 어둡거나 노란 화면의 막대 인식 보강, 그림자·다이맥스가 애매하면 카드에서 선택, CP 직접 수정과 보관함 기록 수정, 고친 CP·개체값을 재스캔 때 그대로 복원, 박사행 검색어를 종별로 분리, 펼친 폴드 분할화면 분석 개선, 진단 파일 공유 추가"
}
```

- `versionName`은 UI 표시용(`v3.1.0` 형태로 보임), `versionCode`만 업데이트 여부를 결정합니다.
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
| `MainActivity.kt` | 1,175 | 3탭 UI(`홈`/`보관함 · 비교`/`설정`). 권한·시작/중지, 종별 정리/박사행 복사·삭제, 전체 목록/선택 비교 표, 기준선·옵션·업데이트 | 예 | 간접 |
| `OverlayService.kt` | 1,865 | 포그라운드 서비스 + MediaProjection + `VirtualDisplay`/`ImageReader`, FAB(즉시 복구)·결과 카드(루트 드래그·미니 모드·경고/보관함 비교)·**자동 인식 배너**(1.2초 감시)·이름/쇼케이스 입력 창, `overlay_ui_prefs` 위치 기억 | 예 | ✗ |
| `IvAnalyzer.kt` | 492 | 캡처 1장 분석 + **초경량 상단 OCR(`quickScanIdentity`)**: ML Kit 한/영 OCR, 480px 축소 버퍼 1회 생성 재사용(그림자/정화/맥스/이로치), CP·타입·키/몸무게·사이즈 파싱 | 예(Bitmap/ML Kit) | ✗ |
| `VisualFeatureDetector.kt` | 647 | 순수 픽셀·텍스트 판정: 그림자(보라 하늘+정화 버튼+측면 오라+`화풀이`), 정화(`정화된`/`은혜갚기`), 다이맥스/거다이맥스(OCR+마젠타 배경), 이로치 대표색, 특별/로케이션 배경, 한국어 타입 | ✗ | ✓ `VisualFeatureDetectorTest`(25) |
| `CpReader.kt` | - | 여러 OCR 패스의 CP 후보 수집·순위, 최대 HP 파싱, 종·CP·IV·HP 일치 확인(경고만, 값을 만들어 내지 않음) | ✗ | ✓ `CpReaderTest` |
| `DiagnosticExporter.kt` | - | 마지막 스캔의 가린 그림 + 측정값 zip(사용자가 공유를 누를 때만 생성, OCR 원문 미포함) | 예 | ✗ |
| `ScreenRegionDetector.kt` | - | 갤럭시 폴드 2·3분할 경계선 재귀 탐지, 수동 영역(`NormalizedRect`), 자기 앱 UI 배제 | ✗ | ✓ `ScreenRegionDetectorTest`(3) |
| `BarDetector.kt` | 516 | 순수 픽셀 IV 막대 감지. 화이트 카드 3×5 셀 주 전략(분할 창 비율 여유 확대), 다크 카드 폴백 | ✗ | ✓ `BarDetectorTest`(5) |
| `PokemonEvaluator.kt` | 1,170 | `PokemonMeta`, `MetaRankInfo`, `League`, `LeagueStat`, `CandidateResult`, **`PokemonDatabase`**(로딩/매칭/폼/진화), `RecommendationType`, `Evaluation`, **`PokemonEvaluator`**(정밀 판정·CP 함정·그림자 보정·특수개체 보호·레거시 안내) | 부분(`ensureLoaded(Context)`만) | ✓ `PokemonDatabaseTest`(22), `PokemonEvaluatorTest`(12) |
| `IvRankCalculator.kt` | 200 | CPM 표(101개, Lv 1.0~51.0), CP 공식, 4,096 스프레드 Stat Product 순위·최적 레벨/CP·**CP 상한 함정(`isCpCapTrap`)**·**XL 종(`isXlSpecies`)** | ✗ | ✓ `IvRankCalculatorTest`(6) |
| `LegacyMoveDatabase.kt` | 162 | 특전기술(레거시) 필수 **71종** DB 및 미진화 단계 진화 보류/시기 안내 | ✗ | ✓ `LegacyMoveDatabaseTest`(4) |
| `PowerUpCalculator.kt` | 260 | CP 역산 레벨 추정, 별의모래·사탕·사탕XL 비용 계산(일반/그림자/정화 배율), 포켓몬 GO **12자 닉네임 생성기** | ✗ | ✓ `PowerUpCalculatorTest`(4) |
| `PokemonComparator.kt` | 386 | 동일 종/진화계열 그룹핑·역할 판정(`KeepRole`), **박사행 CP 검색어 생성**, **자동 배너 매칭(`matchSavedSpecimen`)**, **카드 비교 요약(`summarizeForEntry`)** | ✗ | ✓ `PokemonComparatorTest`(4) |
| `ShowcaseCalculator.kt` | 210 | 쇼케이스 점수식 + OCR에서 키/몸무게/사이즈 태그 파싱 | ✗ | ✓ `ShowcaseCalculatorTest`(11) |
| `EvaluatorSettings.kt` | 258 | `EvaluatorConfig`(기준선+오버레이/인식 옵션) + `EvaluatorSettings`(SharedPreferences 저장/검증/요약) | 부분(`load/save/reset`) | ✓ `EvaluatorSettingsTest`(8) |
| `HistoryRepository.kt` | 396 | `HistoryEntry`(정화/다이맥스/거다이/CP함정/familyKey/판정 포함) + **중복 자동 병합(`addOrMerge`)** + `appraisal_history.json` 영속화 | 부분(`init(Context)`) | ✓ `HistoryRepositoryTest`(6) |
| `RankingUpdater.kt` | 273 | PvPoke overall 랭킹 3개 리그 24시간 갱신·캐시·폴백, 순수 파서/빌더 | 부분 | ✓ `RankingUpdaterTest`(5) |
| `AppUpdater.kt` | 361 | `version.json` 확인, APK 다운로드(리디렉션·검증), 설치 파일 경로 | 부분 | ✓ `AppUpdaterTest`(9) |

설계 원칙: **화면·서비스에 붙은 코드를 제외하면 Android 타입을 쓰지 않습니다.** 새 계산 로직을 넣을 때도
`android.*`를 import하지 않으면 JVM 테스트로 검증할 수 있습니다. `Context`가 필요한 부분은
`fun load(context: Context)`처럼 **얇은 경계 메서드**로 분리하고, 나머지는 순수 함수로 두는 패턴을 유지하세요.

### 3.3 레이아웃 (`app/src/main/res/layout/`)

| 파일 | 주요 뷰 id |
| --- | --- |
| `activity_main.xml` | `tvHeaderVersion`, `tabLayout`, `panelHome`, `panelHistory`, `panelSettings`, `statusOverlayPermission`, `statusService`, `btnOverlayPermission`, `btnStartOverlay`, `btnStopOverlay`, `etHistorySearch`, `btnModeGrouped`, `btnModeAll`, `panelGrouped`, `cbGroupFamily`, `cbOnlyDuplicates`, `groupChipContainer`, `groupActionBar`, `tvGroupSummary`, `btnCopyTransferQuery`, `btnDeleteTransfer`, `rvGrouped`, `tvGroupedEmpty`, `panelAllHistory`, `spHistorySort`, `tvHistorySummary`, `rvHistory`, `tvHistoryEmpty`, `btnCompare`, `tvThresholdIv`, `sbMinIv`, `tvThresholdPvpRankLabel`, `spPvpRank`, `tvThresholdPvpStatPctLabel`, `spPvpStatPct`, `spPvpTier`, `spRaidTier`, `swProtectRare`, `tvThresholdSummary`, `btnResetThresholds`, `swAutoRecognizeSaved`, `swMiniCard`, `swColorShiny`, `swLongPressStop`, `btnResetPositions`, `tvRankingStatus`, `btnUpdateRankings`, `tvAppVersion`, `tvAppUpdateStatus`, `btnCheckUpdate` |
| `view_overlay_button.xml` | `tvFabBadge` (플로팅 `IV` 원형 버튼, 분석 중 `"…"`) |
| `view_overlay_card.xml` | `dragHandle`, `btnToggleMini`, `btnCopyNick`, `btnClose`, `tvName`, `tvCp`, `tvIv`, `cardMiniContent`(`tvMiniVerdict`, `tvMiniDetail`), `cardFullContent`(`chipShiny`, `chipBackground`, `chipDynamax`, `chipGigantamax`, `chipPurified`, `formChips`, `btnAtkMinus/tvAtk/btnAtkPlus/pbAtk`, def/sta 동일, `tvVerdict`, `tvReason`, `tvAlerts`, `tvSavedCompare`, `leagueBox`/`tvGreat`/`tvUltra`/`tvMaster`/`tvPowerUpCost`/`tvEvolutions`, `tvShowcase`, `tvNote`), `btnReanalyze`, `btnEditName`, `btnHistory`, `btnOverlayOff` |
| `view_saved_banner.xml` | `tvBannerBadge`, `tvBannerTitle`, `btnBannerClose`, `tvBannerIv`, `tvBannerReason` (자동 인식 하단 배너) |
| `item_compared_entry.xml` | `tvRoleBadge`, `tvCompName`, `btnCompCopyNick`, `btnCompDelete`, `tvCompStats`, `tvCompTags`, `tvCompRanks`, `tvCompReason` |
| `view_name_picker.xml` | `etNameSearch`, `tvPickerHint`, `lvNames`, `btnPickerClose` |
| `view_showcase_input.xml` | `etShowcaseHeight`, `etShowcaseWeight`, `chipSizeNone/Xs/Xl/Xxl`, `tvShowcaseInputPreview`, `btnShowcaseCancel`, `btnShowcaseApply` |
| `item_history.xml` | `cbSelect`, `historyBody`, `tvHistoryName`, `tvHistorySub`, `tvHistoryTags`, `tvHistoryRanks`, `btnDeleteHistory` |
| `item_picker_name.xml` | `tvPickerKo`, `tvPickerEn` |

기타 리소스: `res/values/strings.xml`(175개 문자열, **모든 사용자 노출 문구는 여기**), `colors.xml`
(`bar_orange`, `bar_pink` 등), `themes.xml`, `drawable/bg_*.xml`(카드·칩·비교 셀·경고 박스 `bg_alert_box.xml`),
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

### 3.6 단위 테스트 (`app/src/test/java/com/pogoivoverlay/`) — 총 121개

| 파일 | @Test 수 | 검증 대상 |
| --- | ---: | --- |
| `PokemonDatabaseTest.kt` | 22 | 1,754종 로딩, 도감 1~1025 완전성, 종족값, 한/영 이름·폼·메가·오리진 매칭, 정규화, 퍼지 매칭, 진화 후보, 폼/타입 매칭 |
| `PokemonEvaluatorTest.kt` | 12 | 100%, 공15 96%+ 최우선, 89% 이하 박사행(CP 함정 문구 포함), PvP, 그림자 정화 경고/보정, 특수개체 보호, 레거시 안내 |
| `VisualFeatureDetectorTest.kt` | 25 | 그림자 픽셀 판정(보라 하늘·정화/강화 버튼), 이로치 대표색 판정, OCR 키워드, 타입 파싱 |
| `BarDetectorTest.kt` | 5 | 화이트 카드 3×5 셀, 15 핑크, 폴백, 실패 시 `detected=false` |
| `AppUpdaterTest.kt` | 9 | 매니페스트 파싱, 버전 비교, 1시간 스로틀, 리디렉션 해석, APK 크기 검증 |
| `EvaluatorSettingsTest.kt` | 8 | v3.x 기본값, sanitize/clamp, 티어/순위/효율 통과 규칙, describe/summary, 전체 필드 map 직렬화 |
| `ShowcaseCalculatorTest.kt` | 11 | 점수식, XXL 보너스, OCR 파싱(키/몸무게/사이즈), 불완전 입력 |
| `IvRankCalculatorTest.kt` | 6 | CP 공식, CPM, 순위/퍼센트, Rank1, 마스터 CP |
| `HistoryRepositoryTest.kt` | 6 | JSON 왕복(신규 태그 포함), NULL 처리, 태그 라인, buildEntry 매핑, 중복 자동 병합(`addOrMerge`) |
| `RankingUpdaterTest.kt` | 5 | 랭킹 파서, 캐시 JSON 빌더, 24시간 due 판정 |
| `LegacyMoveDatabaseTest.kt` | 4 | 71종 등록 확인, 미진화 진화 보류/시기 안내, 최종 진화 확인 안내, 비대상 null |
| `PowerUpCalculatorTest.kt` | 4 | Lv 40→50 XL 비용(일반 296/그림자 360/정화 272), CP 역산 레벨, 요약 포맷, 12자 닉네임 규칙 |
| `PokemonComparatorTest.kt` | 4 | 진화계열 그룹핑/역할 부여/박사행 검색어, 거다이·그림자 보호, `matchSavedSpecimen`, `summarizeForEntry`/`formatCardBanner` |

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

### 5.1 화면 캡처 → 분석 & 자동 인식 배너

`OverlayService` (Android 의존 구간)

- `onFabTapped()` — `pendingCapture`(AtomicBoolean)로 중복 방지 → `closePicker()`/`closeShowcaseInput()`/`hideSavedBanner()` →
  `scheduleCaptureTimeout()` → 캡처 스레드에서 `drainImages(reader)` →
  메인 스레드에서 **FAB `INVISIBLE`, 카드 `GONE`** → **120ms 대기** → `acquireAndAnalyze(reader, 0)`.
- `acquireAndAnalyze()` — `reader.acquireLatestImage()`가 null이면 **50ms 간격 최대 25회 재시도**.
  **중요 (v3.0.0 수정)**: `imageToBitmap()`으로 **프레임 1장을 확보한 직후(OCR 시작 전!)** 즉시 `setFabAnalyzing(true)`로
  FAB를 `View.VISIBLE` + `"…"`로 복구한다(느린 OCR 동안 버튼이 사라져 보이지 않게). 이후 `IvAnalyzer.analyze(bitmap)` →
  bitmap recycle → 메인 스레드에서 `restoreOverlayVisibility()` + `showResult(analysis)`.
- **창 이동/위치 기억 (v3.0.0 수정)**: `makeDraggable(touchView, targetView, params, onTap, onLongPress, onMoved)`에서
  `windowManager.updateViewLayout(targetView, params)`에 반드시 **루트 뷰(`binding.root`)**를 넘긴다(기존에는 `dragHandle`을 넘겨
  드래그가 동작하지 않았음). 이동 완료 시 `overlay_ui_prefs`에 FAB(`fab_x/y`)·카드(`card_x/y`)·배너(`banner_x/y`) 위치 저장.
  `ACTION_RESET_POSITIONS` 인텐트로 초기화, `ACTION_SYNC_SETTINGS` 인텐트로 설정 변경 즉시 반영.
- **저장된 포켓몬 자동 인식 배너 (v3.1.0)**:
  `ACTION_START` 후 `captureHandler`에서 **1,200ms 주기**(`AUTO_WATCH_INTERVAL_MS`)로 `runAutoWatchTick()` 실행.
  - `autoRecognizeSaved == true`, `pendingCapture == false`, 결과 카드/피커/쇼케이스 창 닫힘, 기록 비어 있지 않을 때만 동작.
  - `reader.acquireLatestImage()`가 null(화면 변화 없음)이면 즉시 스킵.
  - `IvAnalyzer.quickScanIdentity(bitmap, candidateCps)` 실행: ① 상단 CP(`y=2~19%`)만 먼저 OCR → 저장된 CP 목록에 없으면 즉시 `null` 종료
    ② CP 일치 시에만 중앙 이름(`y=32~56%`) OCR → `PokemonComparator.matchSavedSpecimen()` 매칭.
  - 일치 시 하단 기본 위치(`y=74%`, CP/이름 영역을 가리지 않음)에 `view_saved_banner.xml` 표시.
    `✕`로 닫은 개체 ID는 다른 화면으로 넘어갈 때까지 억제, 배너 짧게 탭 시 보관함 탭 이동.
- `createVirtualDisplay()` — 화면 전체 크기, `PixelFormat.RGBA_8888`, `maxImages = 2`,
  `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, 콜백 스레드는 캡처 `HandlerThread`.
  `onConfigurationChanged()`에서 **VirtualDisplay 재생성** 및 FAB/카드/배너 화면 경계 clamp.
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

#### 별명과 무관한 종 추정 — `SpeciesInferer` (v3.5.0)
- 이름 칸은 별명일 수 있어 **단독으로 믿지 않는다.** 말풍선(`이 메가자리(을)를 …`) > 사탕/메가 에너지(진화 계열, 일부 가려져도 됨) >
  CP+최대 HP+IV 일치 > 타입·키·몸무게를 점수로 더한다.
- `certain == false`면 카드에 `(예상)`을 붙이고 기록은 `nameEstimated = true` → `needsCheck`라서 박사행·일괄 삭제에서 빠진다.
- 조사 화면에서는 팀 리더가 키를, 별 메달이 몸무게를 자주 가린다. `ShowcaseCalculator.resolve()`가 확실할 때만 키 앞자리를 채우고,
  `OverlayService.withDetailSize()`는 CP·최대 HP가 같은 직전 상세 화면 스캔의 값을 이어받는다.
- **가려진 CP**: 리자몽처럼 날갯짓이 CP를 가리면 `OverlayService.recoverHiddenCp()`가 3초 동안 새 장면의 CP만 다시 읽고,
  끝내 안 보이면 `CpReader.possibleCps()`/`complete()`로 계산해 `(계산)`으로 표시한다. 후보가 여럿이면 카드에서 고르게 한다.
  'CP'까지 또렷하게 읽은 숫자가 계산값과 다르면 덮어쓰지 않는다.
- **키·몸무게 표기**: 게임은 끝의 0을 지운다(`2.1m`, `0.6m`). 두 자리 고정으로 가정하지 말 것. `사탕XL`은 크기 배지가 아니다.
- **다이맥스**: 글자가 팀 리더에 가려져 `다이맥`까지만 보이므로 `VisualFeatureDetector.detectMaxIcon()`의 분홍 아이콘을 함께 본다.
  이것이 없으면 보라색 하늘 때문에 그림자로 오판한다(실제 파이리 CP 410 화면).
- **분할선 오탐 주의**: `ScreenRegionDetector`는 창 끝까지 같은 색인 줄만 분할선으로 본다. 이 조건을 빼면 조사 화면의 흰 카드 빈 줄이
  분할선이 되어 CP·이름·막대가 서로 다른 창으로 흩어진다(v3.4.0까지의 오류).

### 5.5 시각 특징 판정 (`VisualFeatureDetector`)

**모두 휴리스틱이며, 임계값은 실기기 스크린샷을 보고 조정된 값입니다.** 좌표는 화면 비율(%)입니다.
v3.0.0부터 `IvAnalyzer`가 **480px 축소 버퍼(`extractSmallFrame`)를 1회만 생성**해 그림자·정화·맥스·이로치 판정에 재사용합니다.

#### 그림자 & 정화 — `detectShadow()` / `detectPurified()`
- OCR: `shadowKeywordIn()`에 **`화풀이`/`Frustration`** 포함, `purifiedKeywordIn()`은 `정화된`/`정화됨`/`은혜갚기`/`돌아온은혜`/`Purified` 감지(정화된 포켓몬은 그림자로 오인하지 않도록 보호).
- 픽셀: ① 상단 좌우 모서리 하늘이 **짙은 보라/남색** 비율 **≥ 0.40**
  ② 동작 버튼 자리(x 18~40%, y 58~67%)에 **분홍/살구 정화 버튼** ≥ 0.08 또는 **연두 강화 버튼이 없음**(< 0.08).
  ③ 버튼이 평가 카드에 가려졌을 때(`!salmonButton && !greenButton`) 중상단 포켓몬 양옆(`x 15~32%, 68~85%, y 20~34%`) 보라 오라 비율 ≥ 0.30이면 그림자로 인정.
- **v3.4.0**: 보라 하늘만으로는 그림자로 확정하지 않는다. 보라 하늘 + 정화 버튼, 또는 보라 하늘 + 강화 버튼 없음 + 배경보다 밝은 불꽃 ≥ 0.30일 때만 그림자이고,
  보라 하늘만 있으면 `uncertain`이다. OCR이 그림자와 맥스를 동시에 가리키는데 화면 근거가 없어도 `uncertain`이며, 카드에서 사용자가 고른다.

#### 다이맥스 / 거다이맥스 — `detectMaxForm()`
- OCR: `gigantamaxKeywordIn()`(`거다이맥스`/`gigantamax`/`g-max`/`거다이`), `dynamaxKeywordIn()`(`다이맥스`/`dynamax`/`d-max`/`맥스기술`/`맥스배틀`/`맥스파티클`/`max move`).
- 픽셀: OCR 미감지 시 상단 좌우(`x 2~25%, 75~98%, y 4~18%`)의 짙은 마젠타/자홍색 맥스 배경(`r>=135, b>=115, g<=95, r-g>=55, b-g>=40`) 비율 **≥ 0.35**이면 `isDynamax = true`.

#### 이로치 — 두 갈래 (설정 `enableColorShinyDetection`으로 색상 추정 ON/OFF 가능)
1. **OCR 우선**: `shinyKeywordIn()` = `이로치`/`반짝`/`shiny`/`✨` → `shinyFromOcr=true`, confidence 1.0.
2. **대표색 비교**: `detectShinyByColor(pixels, w, h, meta, isShadow)`
   - 즉시 포기: 그림자 화면, `meta == null`, `shinyDistinct != true`, `nRgb`/`sRgb` 없음, 두 기준색 거리 < 50.
   - 스프라이트 영역: **x 34~66%, y 16~35%**(v3.0.0 확장), 2px 간격 샘플링.
   - 판정 임계값: 전경 ≥220px, 가중 색거리 마진 ≥46 우세 비율 ≥0.45, 절대 근접(RGB ≤60 또는 색도 ≤0.13) ≥0.40, 일반 우세 ≤0.18.
   - 대상은 **504종**뿐. 색이 비슷한 이로치는 카드 `✨ 이로치` 칩으로 수동 표시.

#### 특별배경 — `specialBackgroundKeywordIn()`
- OCR에 `스페셜배경`/`특별배경`/`로케이션`/`special background`/`location card`가 있을 때만 true.

#### 막대 — `BarDetector.detect(pixels, w, h)`
- 호출 전 `IvAnalyzer.detectBars()`가 폭 **600px**로 축소.
- 주 전략(화이트 카드): 스캔 y 42~97%, x 2~90%. 막대 몸통 run(길이 16~70% 폭, 채움 ≥78%)을 찾고
  양옆이 순백(`≥242`)인 행만 사용 → 3개 밴드로 그룹화 → 좌우 정렬·간격이 일정한 삼중항 선택 →
  각 밴드를 3등분한 5칸(총 15칸) 중심에서 3×3 평균색 샘플링.
- 색: 채움 주황/금 `#EE9A23`, `#F3A530`, IV 15는 코랄핑크 `#E16472`, `#DE596A`, 빈 칸 회색.
- 폴백(다크 카드/구 UI): 주황/핑크 run 길이를 인접 회색 트랙으로 외삽해 `round(fill/full*15)`.
- 결과: `Result(atk, def, sta, detected, barsFound, method)` — `method`는 `"whitecard"`/`"darkcard"`/`"none"`.

### 5.6 평가 (`PokemonEvaluator.evaluate`) — v3.0.0 정밀 판정

입력: `meta`, `atk/def/sta`(0~15 clamp), `config`, `isShiny`, `hasBackground`, `isPurified`, `isDynamax`, `isGigantamax`.
출력: `Evaluation`(기존 필드 + `isShadow`, `isPurified`, `isDynamax`, `isGigantamax`, `actionTag`, `shadowAdvice`, `legacyAdvice`, `cpTrapWarning`, `isTopPriorityRaid`, `alertLines`).

- 분기 순서(위에서 먼저 맞는 것이 채택됨):

| 순서 | 조건 | 결과 타입 / 헤드라인 |
| --- | --- | --- |
| 1 | `total == 45` | `PERFECT` — `👑 100% 완벽 개체 보관` |
| 2 | `atk == 15 && total >= 43` (96~100%) | `RAID_MASTER` (`isTopPriorityRaid=true`) — `👑 최우선 육성 (공15 · 96%+)` |
| 3 | `pvpTop`: 티어 + 순위 + `percentOfBest >= minPvpStatProductPercent` + **`!isCpCapTrap`** + 저공격 우선(`isXlSpecies`는 고개체 예외) | `PVP` — `⚔️ 배틀리그 유망주` |
| 4 | `isShadow && raidTop && ((atk >= 12 && total >= 35) || total >= 37)` | `RAID_MASTER` — `👤 그림자 육성 추천 (공격 +20%)` |
| 5 | `normalHighKeep`: `(raidTop || masterTop) && highIv && total >= 41 && (atk >= 13 || total >= 42)` | `RAID_MASTER` — `🌟 보관 추천 (레이드 / 마스터)` |
| 6 | 그 외 (89% 이하 일반 개체 포함; CP 함정 동시 해당 시 함께 표기) | `TRANSFER` — `🗑️ 박사행 / 교환 추천` |

- **CP 상한 함정 (`IvRankCalculator.rankForCap`)**: `nextLevelCp > cpCap && cpGap >= (25/35) && percentOfBest < 97.5`.
- **그림자 정화 안내 (`shadowAdvice`)**: `meta.shadow && !isPurified`일 때 정화 예상치(+2/+2/+2)를 계산해 `🚫 정화 금지`, `✨ 정화 시 100% 가능` 또는 `⚠️ 정화해도 100% 불가` 경고 생성.
- **특전기술 안내 (`legacyAdvice`)**: `LegacyMoveDatabase.findAdvice(meta)` — 71종 대상, 미진화 단계면 `⏳ 진화 보류! [기술명] 필수` + 추천 진화 시기.
- **특수개체 보호 (`protectRare`)**: `isGigantamax || isDynamax || hasBackground || isShiny`가 보호 ON 상태에서 `TRANSFER`면 `SHINY_BACKGROUND`로 전환.

#### 기준선 & 오버레이 옵션 (`EvaluatorSettings` / `EvaluatorConfig`)

| 키(SharedPreferences `evaluator_settings`) | 기본값 | 선택지 |
| --- | --- | --- |
| `minHighIvPercent` | **91** | 70~100 슬라이더 |
| `maxPvpRank` | **100** | 20 / 50 / 100 / 200 / 300 / 500 |
| `minPvpStatProductPercent` | **97.0** | 95.0 / 96.5 / 97.0 / 98.0 / 99.0 |
| `minPvpMetaTier` | **"B"** | S / A / B / C / `"ALL"` |
| `minRaidTier` | **"B"** | 동일 |
| `protectShinyAndBackground` | **true** | bool (이로치·배경·다이맥스·거다이) |
| `enableColorShinyDetection` | **true** | bool |
| `miniCardMode` | **false** | bool |
| `longPressStopsOverlay` | **false** | bool (ON 시 1초 길게 눌러 종료) |
| `autoRecognizeSaved` | **true** | bool (저장된 포켓몬 자동 표시 배너) |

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

### 5.8 결과 카드, 기록 병합 & 종별 비교

- `showResult()` — 분석값을 `cur*` 필드에 저장 → `ensureCard()` → `applyMiniModeUi()` → `updateCardUi()` →
  **`HistoryRepository.addOrMerge(entry)`** (종·CP·IV·폼·특수태그가 같으면 중복 생성 대신 기존 `id` 갱신, `curMergedIntoExisting` 표시) →
  `updateSavedCompareUi()` (`tvSavedCompare` 및 미니 모드 1줄 요약 반영).
- 이후 `−/+`·이름 변경·폼 칩·특수 칩(이로치/배경/다이맥스/거다이/정화)·쇼케이스 적용 → `updateCardUi()` + `updateCurrentHistory()` + `updateSavedCompareUi()`.
- 카드 하단 `tvNote`는 불필요한 반복 문구를 제거하고 **오류 / 막대 불확실 / 색상 이로치 추정 / 중복 기록 갱신**일 때만 표시.
- 기록 저장소: `filesDir/appraisal_history.json` (최신이 앞, 원자적 쓰기). 신규 필드(`isPurified`, `isDynamax`, `isGigantamax`, `greatCpTrap`, `ultraCpTrap`, `familyKey`, `verdictType`, `verdictHeadline`)는 기본값 포함으로 기존 기록과 하위 호환.
- **종별 정리 (`PokemonComparator`)**: 진화계열(`familyKey`) 또는 동일 종 기준으로 묶고 `KeepRole`(100%/레이드1군/슈퍼1등/하이퍼1등/그림자핵심/특수개체/쇼케이스1등/교환/예비/박사행) 자동 부여 + **박사행 CP 검색어(`미뇽&cp512,cp641`)** 생성.

#### 확인 상태와 저장 규칙 (v3.4.0)
- `BarDetector.Result.confident`가 false면 **자동 저장하지 않는다.** 카드의 `💾 이 값으로 저장`을 누르면 `ivVerified = true`로 저장하고,
  고치기만 하고 닫으면 `ivVerified = false`로 따로 남긴다. 아무것도 안 고쳤으면 저장하지 않는다.
- `HistoryEntry.needsCheck`인 기록은 역할이 `NEEDS_CHECK`이며 순위 비교·박사행 추천·일괄 삭제에서 빠진다.
  v3.3.0 이전 기록은 0/0/0만 확인 대상이다(인식 실패와 진짜 0%를 구분할 수 없음).
- `raw*` 필드는 고치기 전 자동 인식 값이다. 같은 오독이 다시 나오면 고친 CP·IV를 복원한다. IV가 빠진 지문은 불러오기 제안에만 쓴다.
- 카드와 보관함 수정은 반드시 `updateIfUnchanged()`로 저장한다. 다른 화면에서 수정·삭제된 기록을 되살리거나 덮어쓰지 않기 위해서다.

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
| `cacheDir/diagnostics/*.zip` | 공유한 진단 파일(하루 뒤 다음 공유 때 삭제) | `DiagnosticExporter` |
| SharedPreferences `evaluator_settings` | 추천 기준선 + 오버레이/인식 옵션 10개 값 | `EvaluatorSettings` |
| SharedPreferences `overlay_ui_prefs` | FAB(`fab_x/y`)·결과 카드(`card_x/y`)·자동 배너(`banner_x/y`) 위치 + 수동 스캔 영역(`scan_region`) | `OverlayService` |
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
| 레거시/진화 보류 DB | `LegacyMoveDatabase.kt` | `LegacyMoveDatabaseTest`, `PokemonEvaluatorTest` |
| 육성 비용/닉네임 포맷 | `PowerUpCalculator.kt` | `PowerUpCalculatorTest` |
| 종별 비교/자동 배너 매칭 | `PokemonComparator.kt` | `PokemonComparatorTest`, `OverlayService` |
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
| FAB 길게 누르기 | 1000ms (기본 OFF, 설정 ON 시) | `OverlayService.makeDraggable` |
| 자동 배너 감시 주기 | 1200ms (`AUTO_WATCH_INTERVAL_MS`) | `OverlayService` |
| 캡처 숨김 대기 | 120ms, 재시도 25×50ms | `OverlayService` |
| 결과 카드 폭 | 최대 360dp (자동 배너 최대 340dp) | `OverlayService` |

---

## 10. 인수인계 요약 (TL;DR)

- **앱**: `com.pogoivoverlay`, **v3.5.0(code 12)**, Kotlin/AGP 8.5.2/Gradle 8.7/JDK 17, minSdk 26/target 34.
- **구조**: `MainActivity`(3탭: 홈/보관함·비교/설정) + `OverlayService`(캡처·FAB 즉시 복구·루트 드래그 카드·자동 인식 배너) + `IvAnalyzer`(전체/경량 상단 OCR)
  + 순수 로직(`VisualFeatureDetector`, `BarDetector`, `IvRankCalculator`, `ShowcaseCalculator`, `LegacyMoveDatabase`, `PowerUpCalculator`, `PokemonComparator`, `EvaluatorSettings`, `HistoryRepository`, `RankingUpdater`, `AppUpdater` 순수 부분)
  + `PokemonEvaluator.kt`(`PokemonDatabase` 포함).
- **데이터**: `assets/pokemon_db.json`(1,754종/폼), `assets/rankings_default.json`(PvPoke 3리그), `LegacyMoveDatabase.kt`(71종).
- **릴리스**: 고정 키 `app/pogo-shared.keystore` 유지, **`versionCode`·`versionName`을 `app/build.gradle.kts`와
  루트 `version.json` 두 곳에 함께** 올리고 `main` 푸시 → CI가 테스트·APK·Release `latest-build` 갱신.
- **검증**: `./gradlew testDebugUnitTest` (181개), CI 그린 확인.
- **주의**: 모든 인식은 휴리스틱이며, 사용자가 카드에서 `−/+`·이름 변경·폼/특수 5종 칩·쇼케이스 입력으로
  **직접 정정**할 수 있게 설계되어 있습니다. 새 기능도 이 "자동 + 1탭 정정" 패턴을 유지하세요.
