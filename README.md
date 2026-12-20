# 포고 개체값 도우미 (pogo-iv-overlay)

포켓몬 GO의 **‘평가하기(포켓몬을 조사한다)’** 화면을 화면 캡처로 읽어,
개체값(IV: 공격·방어·체력 0~15), 리그별 개체값 순위·PvPoke 메타 순위, 진화 후보와
육성 추천을 게임 화면 위 플로팅 카드로 보여 주는 Android 앱입니다. (v3.1.0)

## v3.1.0 주요 변경점

- **저장된 포켓몬 자동 인식 배너**: IV 버튼을 누르지 않아도 포켓몬 화면에 저장된 개체가 뜨면 상단 CP·이름을 경량 OCR로 확인해 하단에 역할 배너(`👑 1군` / `🗑️ 박사행` 등)를 자동 표시 (드래그·위치 기억·탭 시 보관함 이동·설정 ON/OFF 지원)
- **스캔 카드 내 보관함 비교 표시**: IV 버튼 스캔 시 이미 저장된 개체이거나 같은 종/계열이 2마리 이상이면 결과 카드(및 미니 모드)에 그룹 내 순위와 역할(`보관 N / 박사행 M`)을 즉시 표시

## v3.0.0 주요 변경점

- **정밀 판정 고도화**: 배틀리그 CP 상한 함정 감별 + 저공격·실제 스탯 효율(Rank 1 대비 %) 기준(XL 예외 자동 적용), 공격 15 + 96~100% 최우선 육성, 89% 이하 일반 개체 박사행 분류
- **그림자 · 특수개체 보호 · 특전기술(레거시)**: 그림자 정화 금지 표기 & 정화 시 100% 불가 경고, 다이맥스/거다이맥스/스페셜 배경/이로치 자동 보호 및 태그 표시, 70+종 레거시 필수 진화 보류 알림(추천 진화 시기 포함)
- **개체 인식 개선**: 정화(`정화된`/`은혜갚기`), 그림자(`화풀이`/측면 오라 보조), 다이맥스·거다이맥스(OCR+마젠타 맥스 배경), 스페셜/로케이션 배경 감지 추가
- **오버레이 버그 수정 & 개선**: 캡처 직후 IV 버튼 즉시 복구(분석 중 `…` 표시), 결과 창 루트 뷰 드래그 이동 버그 수정 및 위치 기억, 연속 스캔 미니 카드 모드, 육성 비용(모래/사탕/XL) 계산, 닉네임 1탭 복사
- **3탭 UI 개편 & 종별 비교**: `홈` / `보관함 · 비교` / `설정` 재편, 동일 포켓몬(또는 진화계열) 자동 비교·보관/박사행 역할 분류, 중복 스캔 자동 병합, 박사행 CP 검색어 1탭 복사

## 주요 기능

- **플로팅 IV 버튼**: 다른 앱 위에 표시되는 드래그 가능한 `IV` 원형 버튼
  - **짧게 탭**: 화면을 한 장 캡처해 분석
  - **길게 누르기(0.55초)**: 오버레이 종료 (`오버레이를 종료했어요` 토스트)
  - 결과 카드의 **오버레이 끄기** 버튼, 알림의 **중지** 액션으로도 종료 가능
- **전체 포켓몬 도감 (1,754종)**: PvPoke `gamemaster/pokemon.json`의 모든 종/폼(그림자·메가·지역폼 포함)에
  PokéAPI 한국어 이름, 영어 이름, 종족값, **타입(PvPoke)**, 진화 정보, **종 기준 키·몸무게(쇼케이스 계산용)**를 번들 (`assets/pokemon_db.json`)
- **✨ 이로치 · 🖼️ 특별배경 · 👤 그림자 · 지역폼 구분 (v2.2.2)**:
  - 이로치(대표색 비교, v2.2.2): PokéAPI 일반/이로치 스프라이트에서 뽑은 **대표색이 뚜렷하게 다른 504종**만 대상으로,
    CP 호 안쪽 스프라이트 영역(가로 38~62%, 세로 17~33%)의 픽셀이 **이로치 색에 뚜렷하게 더 가까울 때만** 자동 표시.
    하늘 배경색·흰 카드·검은 외곽선은 제외하고, **그림자 화면**(보라 오라)과 **색이 거의 같은 이로치**
    (Gengar·Zapdos·Pikachu·Bulbasaur 등)는 아예 판정하지 않아 오인식을 막습니다.
    색으로 추정했을 때는 카드에 **`✨ 색상으로 이로치 추정 · 다르면 칩으로 바꿔 주세요`**로 솔직하게 안내
  - 이로치(OCR)·특별배경: OCR에 명시적 문구(`이로치`/`Shiny`/`✨`, `스페셜 배경`)가 있으면 그것을 우선(신뢰도 1.0).
    결과 카드의 **`✨ 이로치`** · **`🖼️ 배경`** 칩으로 언제든 1탭으로 켜고 끌 수 있음
  - 그림자: 상단 좌우 모서리의 **짙은 보라 하늘**(B > R, B > G+25, 어두운 남보라) + 가운데 왼쪽 동작 자리의 **분홍/살구빛 `정화` 버튼**
    (또는 OCR `정화`/`그림자`)을 함께 보고 판정. 일반 포켓몬의 연두색 `강화` 버튼·어두운 갈색 하늘(쌔비냥 등 악 타입)은 그림자로 보지 않으며,
    이름에 `그림자`가 없어도 **그림자 폼**으로 자동 선택
  - 지역폼: 화면 HP 바 아래의 **한국어 타입**(`풀 / 독`, `얼음 / 강철` 등)을 읽어 같은 도감 번호의 폼 중 타입이 맞는 폼을 자동 선택
    (예: `식스테일` + 얼음 → 알로라 식스테일, `나옹` + 악 → 알로라 나옹, + 강철 → 가라르 나옹).
    결과 카드에 **`일반 / 알로라 / 가라르 / 히스이 / 팔데아 / 그림자`** 폼 칩이 자동으로 생겨 1탭 전환도 가능(같은 도감 번호에 폼이 여러 개일 때만)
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
      │  │  ├─ IvAnalyzer.kt            # ML Kit OCR(전체+중상단 크롭, 한/영) + CP/키·몸무게/사이즈·타입 파싱 + 막대·그림자 판정
      │  │  ├─ VisualFeatureDetector.kt # 그림자(보라 하늘·정화 버튼) 픽셀 판정 + OCR 키워드/타입 파서 (순수 Kotlin)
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
- 이로치 자동 인식은 두 갈래입니다. ① 화면 OCR에 `이로치` 문구가 있으면 그것을 쓰고, ② 없으면 **색 차이가 큰 504종**에 한해
  스프라이트 대표색과 비교합니다(보수적 임계값 → 확실할 때만 켜짐). 나머지 종과 색이 비슷한 이로치는 자동으로 켜지지 않으니
  카드의 `✨ 이로치` 칩으로 표시하세요. 색 추정은 게임 모델의 조명·배경에 따라 틀릴 수 있어 카드에 그 사실을 함께 표시합니다.
- 특별배경은 OCR 문구 기준이라 게임이 문구를 보여 주지 않으면 자동으로 켜지지 않습니다. 카드의 `🖼️ 배경` 칩으로 직접 표시하세요.
- 그림자·타입 지역폼 자동 판정은 화면 색·OCR 결과에 따라 틀릴 수 있습니다. 카드의 폼 칩으로 바로 정정하세요.
- 쇼케이스 점수는 게임 공식 점수가 아닌 **예상치**입니다(종 기준 키·몸무게와 표준식 기반).
- IV 순위는 표준 레벨 50 상한 기준의 Stat Product 순위이며, 실제 배틀 성능은 기술·매치업에 따라 달라질 수 있습니다.
