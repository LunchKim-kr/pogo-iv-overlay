package com.pogoivoverlay

/**
 * 특전기술(레거시 / 커뮤니티데이 / 이벤트) 필수 진화 계열 안내 데이터베이스.
 * 순수 Kotlin(android.* 의존 없음)으로 JVM 단위 테스트가 가능하다.
 */
object LegacyMoveDatabase {

    private const val TIP_CD_DEC =
        "12월 커뮤니티데이 복각·클래식·특수 이벤트 때 진화 권장 (지금 진화 시 대단한 기술머신 필요)"
    private const val TIP_CD_STARTER =
        "스타팅 특전기술 이벤트·12월 커뮤니티데이 복각 때 진화 권장 (지금 진화 시 대단한 기술머신 필요)"
    private const val TIP_EVENT =
        "특수 이벤트·복각 기간에 진화 권장 (지금 진화 시 대단한 기술머신 필요)"

    data class LegacyMoveInfo(
        val targetSpeciesId: String,
        val targetNameKo: String,
        val moveNameKo: String,
        val usage: String,
        val evolveTip: String = TIP_CD_DEC
    )

    data class Advice(
        val info: LegacyMoveInfo,
        val isPreEvolution: Boolean,
        val headline: String,
        val detail: String
    ) {
        val compactLine: String get() = "$headline\n$detail"
    }

    /** 최종 진화(또는 핵심 단계) speciesId → 필수 특전기술 정보. (65+종) */
    private val entries: Map<String, LegacyMoveInfo> = listOf(
        // 1세대 스타팅
        LegacyMoveInfo("venusaur", "이상해꽃", "하드플랜트", "레이드/PvP", TIP_CD_STARTER),
        LegacyMoveInfo("charizard", "리자몽", "블러스트번", "레이드/PvP", TIP_CD_STARTER),
        LegacyMoveInfo("blastoise", "거북왕", "하이드로캐논", "PvP/레이드", TIP_CD_STARTER),
        // 2세대 스타팅
        LegacyMoveInfo("meganium", "메가니움", "하드플랜트", "PvP", TIP_CD_STARTER),
        LegacyMoveInfo("typhlosion", "블레이범", "블러스트번", "PvP/레이드", TIP_CD_STARTER),
        LegacyMoveInfo("feraligatr", "장크로다일", "하이드로캐논", "PvP/레이드", TIP_CD_STARTER),
        // 3세대 스타팅
        LegacyMoveInfo("sceptile", "나무킹", "하드플랜트", "레이드", TIP_CD_STARTER),
        LegacyMoveInfo("blaziken", "번치코", "블러스트번", "레이드/PvP", TIP_CD_STARTER),
        LegacyMoveInfo("swampert", "대짱이", "하이드로캐논", "PvP/레이드", TIP_CD_STARTER),
        // 4세대 스타팅
        LegacyMoveInfo("torterra", "토대부기", "하드플랜트", "레이드/PvP", TIP_CD_STARTER),
        LegacyMoveInfo("infernape", "초염몽", "블러스트번", "레이드", TIP_CD_STARTER),
        LegacyMoveInfo("empoleon", "엠페르트", "하이드로캐논", "PvP", TIP_CD_STARTER),
        // 5세대 스타팅
        LegacyMoveInfo("serperior", "샤로다", "하드플랜트", "PvP", TIP_CD_STARTER),
        LegacyMoveInfo("emboar", "염무왕", "블러스트번", "레이드", TIP_CD_STARTER),
        LegacyMoveInfo("samurott", "대검귀", "하이드로캐논", "레이드/PvP", TIP_CD_STARTER),
        LegacyMoveInfo("samurott_hisuian", "히스이 대검귀", "하이드로캐논", "레이드", TIP_EVENT),
        // 6세대 스타팅
        LegacyMoveInfo("chesnaught", "브리가론", "하드플랜트", "PvP/레이드", TIP_CD_STARTER),
        LegacyMoveInfo("delphox", "마폭시", "블러스트번", "레이드", TIP_CD_STARTER),
        LegacyMoveInfo("greninja", "개굴닌자", "하이드로캐논", "PvP/레이드", TIP_CD_STARTER),
        // 7세대 스타팅
        LegacyMoveInfo("decidueye", "모크나이퍼", "하드플랜트", "레이드/PvP", TIP_CD_STARTER),
        LegacyMoveInfo("incineroar", "어흥염", "블러스트번", "PvP/레이드", TIP_CD_STARTER),
        LegacyMoveInfo("primarina", "누리레느", "하이드로캐논", "마스터/레이드", TIP_CD_STARTER),
        // 9세대 스타팅
        LegacyMoveInfo("meowscarada", "마스카나", "하드플랜트", "레이드", TIP_CD_STARTER),
        LegacyMoveInfo("skeledirge", "라우드본", "블러스트번", "PvP/레이드", TIP_CD_STARTER),
        LegacyMoveInfo("quaquaval", "웨이니발", "하이드로캐논", "레이드", TIP_CD_STARTER),

        // 600족 / 최상위 레이드·마스터 핵심
        LegacyMoveInfo("metagross", "메타그로스", "코멧펀치", "레이드/마스터", TIP_CD_DEC),
        LegacyMoveInfo("tyranitar", "마기라스", "떨어뜨리기", "바위 레이드", TIP_CD_DEC),
        LegacyMoveInfo("salamence", "보만다", "역린", "레이드", TIP_CD_DEC),
        LegacyMoveInfo("garchomp", "한카리아스", "대지의힘", "땅 레이드/마스터", TIP_CD_DEC),
        LegacyMoveInfo("hydreigon", "삼삼드래", "세차게휘두르기", "악 레이드", TIP_CD_DEC),
        LegacyMoveInfo("rhyperior", "거대코뿌리", "암석포", "바위 레이드/마스터", TIP_CD_DEC),
        LegacyMoveInfo("haxorus", "액스라이즈", "와이드브레이커", "PvP/레이드", TIP_CD_DEC),
        LegacyMoveInfo("kommo_o", "짜랑고우거", "스케일노이즈", "PvP/레이드", TIP_CD_DEC),
        LegacyMoveInfo("goodra", "미끄래곤", "번개펀치", "PvP", TIP_CD_DEC),
        LegacyMoveInfo("baxcalibur", "드닐레이브", "거검돌격", "레이드/마스터", TIP_EVENT),
        LegacyMoveInfo("dragonite", "망나뇽", "용성군", "마스터/레이드 참고(역린 대체 가능)", TIP_EVENT),

        // 레이드·범용 핵심
        LegacyMoveInfo("chandelure", "샹델라", "폴터가이스트", "고스트 레이드", TIP_CD_DEC),
        LegacyMoveInfo("gengar", "팬텀", "섀도펀치", "PvP(메가는 섀도볼)", TIP_CD_DEC),
        LegacyMoveInfo("conkeldurr", "노보청", "세차게휘두르기", "PvP/견제기", TIP_CD_DEC),
        LegacyMoveInfo("gigalith", "기가이어스", "메테오빔", "바위 레이드", TIP_CD_DEC),
        LegacyMoveInfo("roserade", "로즈레이드", "웨더볼(불꽃)", "PvP/견제기", TIP_CD_DEC),
        LegacyMoveInfo("mamoswine", "맘모꾸리", "원시의힘", "PvP 참고(레이드는 눈사태)", TIP_EVENT),
        LegacyMoveInfo("gardevoir", "가디안", "싱크로노이즈", "PvP 참고", TIP_EVENT),
        LegacyMoveInfo("alakazam", "후딘", "카운터", "PvP 참고", TIP_EVENT),
        LegacyMoveInfo("machamp", "괴력몬", "보복", "PvP 견제기", TIP_CD_DEC),
        LegacyMoveInfo("electivire", "에레키블", "화염방사", "PvP 참고", TIP_EVENT),
        LegacyMoveInfo("magmortar", "마그마번", "10만볼트", "PvP 참고", TIP_EVENT),

        // PvP 핵심 특전기술
        LegacyMoveInfo("gyarados", "갸라도스", "아쿠아테일", "마스터/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("umbreon", "블래키", "비장의무기 / 사이코키네시스", "슈퍼/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("sylveon", "님피아", "사이코쇼크", "마스터/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("espeon", "에브이", "섀도볼", "PvP 참고", TIP_EVENT),
        LegacyMoveInfo("vaporeon", "샤미드", "열탕", "PvP 참고", TIP_EVENT),
        LegacyMoveInfo("togekiss", "토게키스", "파동탄", "마스터/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("walrein", "씨카이저", "눈싸라기 + 고드름침", "슈퍼/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("talonflame", "파이어로", "불태우기", "슈퍼/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("dewgong", "쥬레곤", "얼음뭉치 + 얼다바람", "슈퍼리그", TIP_EVENT),
        LegacyMoveInfo("pidgeot", "피죤투", "날개치기", "슈퍼/하이퍼", TIP_EVENT),
        LegacyMoveInfo("annihilape", "저승갓숭", "분노의주먹", "슈퍼/하이퍼/마스터", TIP_CD_DEC),
        LegacyMoveInfo("clodsire", "토오", "메가폰", "슈퍼리그", TIP_CD_DEC),
        LegacyMoveInfo("poliwrath", "강챙이", "카운터", "슈퍼/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("quagsire", "누오", "아쿠아테일", "슈퍼리그", TIP_CD_DEC),
        LegacyMoveInfo("sandslash_alolan", "알로라 고지", "섀도클로", "슈퍼/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("charjabug", "전지충이", "볼트체인지", "슈퍼리그", TIP_CD_DEC),
        LegacyMoveInfo("vikavolt", "투구뿌논", "볼트체인지", "레이드/PvP", TIP_CD_DEC),
        LegacyMoveInfo("bewear", "이븐곰", "드레인펀치", "PvP", TIP_CD_DEC),
        LegacyMoveInfo("obstagoon", "가로막구리", "블로킹", "슈퍼/하이퍼", TIP_CD_DEC),
        LegacyMoveInfo("ursaluna", "다투곰", "10만마력", "마스터리그", TIP_CD_DEC),
        LegacyMoveInfo("lapras", "라프라스", "얼음뭉치 / 얼음빔", "슈퍼/하이퍼", TIP_EVENT),
        LegacyMoveInfo("milotic", "밀로틱", "드래곤테일/냉동빔 참고", "PvP 참고", TIP_EVENT),
        LegacyMoveInfo("noivern", "음번", "폭음파", "PvP 참고", TIP_CD_DEC),
        LegacyMoveInfo("florges", "플라제스", "찬물끼얹기", "마스터/하이퍼", TIP_EVENT)
    ).associateBy { it.targetSpeciesId }

    /** 등록된 레거시 항목 수. */
    fun size(): Int = entries.size

    fun infoForSpeciesId(speciesId: String): LegacyMoveInfo? {
        val baseId = speciesId.removeSuffix("_shadow")
        return entries[speciesId] ?: entries[baseId]
    }

    /**
     * 현재 [meta]가 레거시 필수 최종 진화의 **이전 단계**인지, **최종 단계**인지 판별해 안내 문구를 반환한다.
     * 진화 후보(BFS)에 해당 종이 있으면 진화 보류 알림을 우선한다.
     */
    fun findAdvice(meta: PokemonMeta?): Advice? {
        if (meta == null) return null
        val normalizedSelfId = meta.speciesId.removeSuffix("_shadow")
        // 1) 미진화/중간 단계 체크: 자기 자신이 아닌 비-메가 진화 대상 중 레거시 필수 종이 있는지 확인
        val candidates = PokemonDatabase.evolutionCandidates(meta)
        val preEvoTarget = candidates.firstOrNull { cand ->
            !cand.mega &&
                cand.speciesId.removeSuffix("_shadow") != normalizedSelfId &&
                infoForSpeciesId(cand.speciesId) != null
        }
        if (preEvoTarget != null) {
            val info = infoForSpeciesId(preEvoTarget.speciesId)!!
            return Advice(
                info = info,
                isPreEvolution = true,
                headline = "⏳ 진화 보류! [${info.moveNameKo}] 필수",
                detail = "${info.targetNameKo} 진화 특전기술(${info.usage}) · ${info.evolveTip}"
            )
        }
        // 2) 이미 최종 진화 단계인 경우 확인 안내
        val selfInfo = infoForSpeciesId(meta.speciesId) ?: return null
        return Advice(
            info = selfInfo,
            isPreEvolution = false,
            headline = "💡 특전기술 [${selfInfo.moveNameKo}] 확인",
            detail = "${selfInfo.usage} 핵심 기술 · 미보유 시 대단한 기술머신 고려"
        )
    }
}
