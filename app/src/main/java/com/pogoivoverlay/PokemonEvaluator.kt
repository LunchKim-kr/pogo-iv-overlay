package com.pogoivoverlay

import java.util.Locale

/** One Pokémon species entry in the built-in meta database. */
data class PokemonMeta(
    val ko: String,
    val en: String,
    val baseAtk: Int,
    val baseDef: Int,
    val baseSta: Int,
    val raidTier: String,
    val greatTier: String,
    val ultraTier: String,
    val masterTier: String,
    val aliases: List<String> = emptyList()
) {
    val displayName: String get() = ko
}

/** Built-in meta database (~100 popular Pokémon). Base stats come from Pokémon GO. */
object PokemonDatabase {

    val all: List<PokemonMeta> = listOf(
        PokemonMeta(
            ko = "망나뇽", en = "Dragonite",
            baseAtk = 263, baseDef = 198, baseSta = 209,
            raidTier = "A", greatTier = "D", ultraTier = "D", masterTier = "B",
        ),
        PokemonMeta(
            ko = "마기라스", en = "Tyranitar",
            baseAtk = 251, baseDef = 207, baseSta = 225,
            raidTier = "B", greatTier = "-", ultraTier = "D", masterTier = "B",
        ),
        PokemonMeta(
            ko = "보만다", en = "Salamence",
            baseAtk = 277, baseDef = 168, baseSta = 216,
            raidTier = "A", greatTier = "D", ultraTier = "D", masterTier = "B",
        ),
        PokemonMeta(
            ko = "메타그로스", en = "Metagross",
            baseAtk = 257, baseDef = 228, baseSta = 190,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "S",
        ),
        PokemonMeta(
            ko = "한카리아스", en = "Garchomp",
            baseAtk = 261, baseDef = 193, baseSta = 239,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "A",
        ),
        PokemonMeta(
            ko = "뮤츠", en = "Mewtwo",
            baseAtk = 300, baseDef = 182, baseSta = 214,
            raidTier = "S", greatTier = "-", ultraTier = "-", masterTier = "B",
        ),
        PokemonMeta(
            ko = "레쿠쟈", en = "Rayquaza",
            baseAtk = 284, baseDef = 170, baseSta = 213,
            raidTier = "S", greatTier = "-", ultraTier = "D", masterTier = "B",
        ),
        PokemonMeta(
            ko = "그란돈", en = "Groudon",
            baseAtk = 270, baseDef = 228, baseSta = 205,
            raidTier = "S", greatTier = "-", ultraTier = "-", masterTier = "A",
        ),
        PokemonMeta(
            ko = "가이오가", en = "Kyogre",
            baseAtk = 270, baseDef = 228, baseSta = 205,
            raidTier = "S", greatTier = "-", ultraTier = "D", masterTier = "S",
        ),
        PokemonMeta(
            ko = "디아루가", en = "Dialga",
            baseAtk = 275, baseDef = 211, baseSta = 205,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "A",
            aliases = listOf("디아루가 오리진"),
        ),
        PokemonMeta(
            ko = "펄기아", en = "Palkia",
            baseAtk = 280, baseDef = 215, baseSta = 189,
            raidTier = "S", greatTier = "-", ultraTier = "C", masterTier = "A",
            aliases = listOf("펄기아 오리진"),
        ),
        PokemonMeta(
            ko = "기라티나", en = "Giratina (Origin)",
            baseAtk = 225, baseDef = 187, baseSta = 284,
            raidTier = "B", greatTier = "-", ultraTier = "C", masterTier = "B",
            aliases = listOf("기라티나 오리진", "기라티나(오리진)", "giratina"),
        ),
        PokemonMeta(
            ko = "기라티나(어나더)", en = "Giratina (Altered)",
            baseAtk = 187, baseDef = 225, baseSta = 284,
            raidTier = "C", greatTier = "-", ultraTier = "S", masterTier = "A",
            aliases = listOf("기라티나 어나더"),
        ),
        PokemonMeta(
            ko = "네크로즈마", en = "Necrozma",
            baseAtk = 277, baseDef = 220, baseSta = 200,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "S",
            aliases = listOf("네크로즈마 황혼의 갈기", "네크로즈마(황혼의갈기)", "necrozma"),
        ),
        PokemonMeta(
            ko = "라티오스", en = "Latios",
            baseAtk = 268, baseDef = 212, baseSta = 190,
            raidTier = "A", greatTier = "D", ultraTier = "D", masterTier = "A",
        ),
        PokemonMeta(
            ko = "테라키온", en = "Terrakion",
            baseAtk = 260, baseDef = 192, baseSta = 209,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "맘모꾸리", en = "Mamoswine",
            baseAtk = 247, baseDef = 146, baseSta = 242,
            raidTier = "S", greatTier = "D", ultraTier = "C", masterTier = "B",
        ),
        PokemonMeta(
            ko = "거대코뿌리", en = "Rhyperior",
            baseAtk = 241, baseDef = 190, baseSta = 251,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "A",
        ),
        PokemonMeta(
            ko = "삼삼드래", en = "Hydreigon",
            baseAtk = 256, baseDef = 188, baseSta = 211,
            raidTier = "A", greatTier = "A", ultraTier = "A", masterTier = "B",
        ),
        PokemonMeta(
            ko = "팬텀", en = "Gengar",
            baseAtk = 261, baseDef = 149, baseSta = 155,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "-",
        ),
        PokemonMeta(
            ko = "괴력몬", en = "Machamp",
            baseAtk = 234, baseDef = 159, baseSta = 207,
            raidTier = "B", greatTier = "B", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "갸라도스", en = "Gyarados",
            baseAtk = 237, baseDef = 186, baseSta = 216,
            raidTier = "C", greatTier = "D", ultraTier = "B", masterTier = "A",
        ),
        PokemonMeta(
            ko = "잠만보", en = "Snorlax",
            baseAtk = 190, baseDef = 169, baseSta = 330,
            raidTier = "D", greatTier = "B", ultraTier = "S", masterTier = "B",
        ),
        PokemonMeta(
            ko = "해피너스", en = "Blissey",
            baseAtk = 129, baseDef = 169, baseSta = 496,
            raidTier = "D", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "픽시", en = "Clefable",
            baseAtk = 178, baseDef = 162, baseSta = 216,
            raidTier = "D", greatTier = "S", ultraTier = "S", masterTier = "-",
        ),
        PokemonMeta(
            ko = "마릴리", en = "Azumarill",
            baseAtk = 112, baseDef = 152, baseSta = 225,
            raidTier = "D", greatTier = "A", ultraTier = "-", masterTier = "-",
        ),
        PokemonMeta(
            ko = "파비코리", en = "Altaria",
            baseAtk = 141, baseDef = 201, baseSta = 181,
            raidTier = "D", greatTier = "S", ultraTier = "C", masterTier = "-",
        ),
        PokemonMeta(
            ko = "무장조", en = "Skarmory",
            baseAtk = 148, baseDef = 226, baseSta = 163,
            raidTier = "D", greatTier = "C", ultraTier = "C", masterTier = "-",
        ),
        PokemonMeta(
            ko = "메가니움", en = "Meganium",
            baseAtk = 168, baseDef = 202, baseSta = 190,
            raidTier = "D", greatTier = "D", ultraTier = "C", masterTier = "-",
        ),
        PokemonMeta(
            ko = "블래키", en = "Umbreon",
            baseAtk = 126, baseDef = 240, baseSta = 216,
            raidTier = "D", greatTier = "A", ultraTier = "B", masterTier = "D",
        ),
        PokemonMeta(
            ko = "에브이", en = "Espeon",
            baseAtk = 261, baseDef = 175, baseSta = 163,
            raidTier = "C", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "이브이", en = "Eevee",
            baseAtk = 104, baseDef = 114, baseSta = 146,
            raidTier = "D", greatTier = "-", ultraTier = "-", masterTier = "-",
        ),
        PokemonMeta(
            ko = "리자몽", en = "Charizard",
            baseAtk = 223, baseDef = 173, baseSta = 186,
            raidTier = "B", greatTier = "C", ultraTier = "B", masterTier = "C",
        ),
        PokemonMeta(
            ko = "이상해꽃", en = "Venusaur",
            baseAtk = 198, baseDef = 189, baseSta = 190,
            raidTier = "B", greatTier = "D", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "거북왕", en = "Blastoise",
            baseAtk = 171, baseDef = 207, baseSta = 188,
            raidTier = "D", greatTier = "A", ultraTier = "A", masterTier = "D",
        ),
        PokemonMeta(
            ko = "로즈레이드", en = "Roserade",
            baseAtk = 243, baseDef = 185, baseSta = 155,
            raidTier = "A", greatTier = "D", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "램펄드", en = "Rampardos",
            baseAtk = 295, baseDef = 109, baseSta = 219,
            raidTier = "S", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "몰드류", en = "Excadrill",
            baseAtk = 255, baseDef = 129, baseSta = 242,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "C",
        ),
        PokemonMeta(
            ko = "불비달마", en = "Darmanitan",
            baseAtk = 263, baseDef = 114, baseSta = 233,
            raidTier = "A", greatTier = "D", ultraTier = "D", masterTier = "C",
            aliases = listOf("darmanitan"),
        ),
        PokemonMeta(
            ko = "루카리오", en = "Lucario",
            baseAtk = 236, baseDef = 144, baseSta = 172,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "-",
        ),
        PokemonMeta(
            ko = "토게키스", en = "Togekiss",
            baseAtk = 225, baseDef = 217, baseSta = 198,
            raidTier = "B", greatTier = "B", ultraTier = "B", masterTier = "A",
        ),
        PokemonMeta(
            ko = "가디안", en = "Gardevoir",
            baseAtk = 237, baseDef = 195, baseSta = 169,
            raidTier = "A", greatTier = "D", ultraTier = "D", masterTier = "C",
        ),
        PokemonMeta(
            ko = "엘레이드", en = "Gallade",
            baseAtk = 237, baseDef = 195, baseSta = 169,
            raidTier = "B", greatTier = "D", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "님피아", en = "Sylveon",
            baseAtk = 203, baseDef = 205, baseSta = 216,
            raidTier = "C", greatTier = "C", ultraTier = "B", masterTier = "B",
        ),
        PokemonMeta(
            ko = "글라이온", en = "Gliscor",
            baseAtk = 185, baseDef = 222, baseSta = 181,
            raidTier = "D", greatTier = "C", ultraTier = "C", masterTier = "D",
        ),
        PokemonMeta(
            ko = "파르셀", en = "Cloyster",
            baseAtk = 186, baseDef = 256, baseSta = 137,
            raidTier = "C", greatTier = "-", ultraTier = "-", masterTier = "-",
        ),
        PokemonMeta(
            ko = "전룡", en = "Ampharos",
            baseAtk = 211, baseDef = 169, baseSta = 207,
            raidTier = "C", greatTier = "C", ultraTier = "S", masterTier = "C",
        ),
        PokemonMeta(
            ko = "질뻐기", en = "Swalot",
            baseAtk = 140, baseDef = 159, baseSta = 225,
            raidTier = "D", greatTier = "C", ultraTier = "D", masterTier = "-",
        ),
        PokemonMeta(
            ko = "트리토돈", en = "Gastrodon",
            baseAtk = 169, baseDef = 143, baseSta = 244,
            raidTier = "D", greatTier = "C", ultraTier = "B", masterTier = "-",
        ),
        PokemonMeta(
            ko = "랜드로스", en = "Landorus (Therian)",
            baseAtk = 289, baseDef = 179, baseSta = 205,
            raidTier = "S", greatTier = "-", ultraTier = "D", masterTier = "S",
            aliases = listOf("랜드로스 화신", "landorus"),
        ),
        PokemonMeta(
            ko = "볼트로스", en = "Thundurus (Therian)",
            baseAtk = 295, baseDef = 161, baseSta = 188,
            raidTier = "S", greatTier = "-", ultraTier = "D", masterTier = "B",
            aliases = listOf("볼트로스 화신", "thundurus"),
        ),
        PokemonMeta(
            ko = "제크로무", en = "Zekrom",
            baseAtk = 275, baseDef = 211, baseSta = 205,
            raidTier = "A", greatTier = "-", ultraTier = "C", masterTier = "A",
        ),
        PokemonMeta(
            ko = "레시라무", en = "Reshiram",
            baseAtk = 275, baseDef = 211, baseSta = 205,
            raidTier = "A", greatTier = "-", ultraTier = "C", masterTier = "S",
        ),
        PokemonMeta(
            ko = "큐레무", en = "Kyurem",
            baseAtk = 246, baseDef = 170, baseSta = 245,
            raidTier = "B", greatTier = "-", ultraTier = "B", masterTier = "A",
            aliases = listOf("큐레무 블랙", "큐레무 화이트", "kyurem black", "kyurem white"),
        ),
        PokemonMeta(
            ko = "이벨타르", en = "Yveltal",
            baseAtk = 250, baseDef = 185, baseSta = 246,
            raidTier = "A", greatTier = "-", ultraTier = "C", masterTier = "A",
        ),
        PokemonMeta(
            ko = "제르네아스", en = "Xerneas",
            baseAtk = 250, baseDef = 185, baseSta = 246,
            raidTier = "A", greatTier = "-", ultraTier = "C", masterTier = "S",
        ),
        PokemonMeta(
            ko = "자시안", en = "Zacian (Hero)",
            baseAtk = 254, baseDef = 236, baseSta = 192,
            raidTier = "B", greatTier = "-", ultraTier = "-", masterTier = "B",
            aliases = listOf("zacian"),
        ),
        PokemonMeta(
            ko = "자시안(검왕)", en = "Zacian (Crowned Sword)",
            baseAtk = 332, baseDef = 240, baseSta = 192,
            raidTier = "S", greatTier = "-", ultraTier = "-", masterTier = "S",
            aliases = listOf("자시안 검왕"),
        ),
        PokemonMeta(
            ko = "무한다이노", en = "Eternatus",
            baseAtk = 278, baseDef = 192, baseSta = 268,
            raidTier = "A", greatTier = "-", ultraTier = "D", masterTier = "S",
        ),
        PokemonMeta(
            ko = "크레세리아", en = "Cresselia",
            baseAtk = 152, baseDef = 258, baseSta = 260,
            raidTier = "D", greatTier = "B", ultraTier = "A", masterTier = "B",
        ),
        PokemonMeta(
            ko = "레지스틸", en = "Registeel",
            baseAtk = 143, baseDef = 285, baseSta = 190,
            raidTier = "D", greatTier = "B", ultraTier = "A", masterTier = "C",
        ),
        PokemonMeta(
            ko = "데오키시스", en = "Deoxys (Defense)",
            baseAtk = 144, baseDef = 330, baseSta = 137,
            raidTier = "D", greatTier = "A", ultraTier = "A", masterTier = "D",
            aliases = listOf("데오키시스 디펜스", "deoxys"),
        ),
        PokemonMeta(
            ko = "대짱이", en = "Swampert",
            baseAtk = 208, baseDef = 175, baseSta = 225,
            raidTier = "B", greatTier = "A", ultraTier = "A", masterTier = "B",
        ),
        PokemonMeta(
            ko = "메깅", en = "Whiscash",
            baseAtk = 151, baseDef = 141, baseSta = 242,
            raidTier = "D", greatTier = "D", ultraTier = "D", masterTier = "-",
        ),
        PokemonMeta(
            ko = "어흥염", en = "Incineroar",
            baseAtk = 214, baseDef = 175, baseSta = 216,
            raidTier = "C", greatTier = "D", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "누리레느", en = "Goodra",
            baseAtk = 220, baseDef = 242, baseSta = 207,
            raidTier = "B", greatTier = "B", ultraTier = "B", masterTier = "A",
        ),
        PokemonMeta(
            ko = "모크나이퍼", en = "Decidueye",
            baseAtk = 210, baseDef = 179, baseSta = 186,
            raidTier = "C", greatTier = "-", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "루기아", en = "Lugia",
            baseAtk = 193, baseDef = 310, baseSta = 235,
            raidTier = "C", greatTier = "-", ultraTier = "C", masterTier = "S",
        ),
        PokemonMeta(
            ko = "칠색조", en = "Ho-Oh",
            baseAtk = 239, baseDef = 244, baseSta = 214,
            raidTier = "B", greatTier = "-", ultraTier = "D", masterTier = "S",
        ),
        PokemonMeta(
            ko = "개굴닌자", en = "Greninja",
            baseAtk = 223, baseDef = 152, baseSta = 176,
            raidTier = "A", greatTier = "C", ultraTier = "A", masterTier = "-",
        ),
        PokemonMeta(
            ko = "라이코우", en = "Raikou",
            baseAtk = 241, baseDef = 195, baseSta = 207,
            raidTier = "B", greatTier = "C", ultraTier = "B", masterTier = "B",
        ),
        PokemonMeta(
            ko = "다크라이", en = "Darkrai",
            baseAtk = 285, baseDef = 198, baseSta = 172,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "B",
        ),
        PokemonMeta(
            ko = "제네섹트", en = "Genesect",
            baseAtk = 252, baseDef = 199, baseSta = 174,
            raidTier = "B", greatTier = "D", ultraTier = "C", masterTier = "B",
        ),
        PokemonMeta(
            ko = "샤미드", en = "Vaporeon",
            baseAtk = 205, baseDef = 161, baseSta = 277,
            raidTier = "C", greatTier = "-", ultraTier = "D", masterTier = "C",
        ),
        PokemonMeta(
            ko = "쥬피썬더", en = "Jolteon",
            baseAtk = 232, baseDef = 182, baseSta = 163,
            raidTier = "D", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "부스터", en = "Flareon",
            baseAtk = 246, baseDef = 179, baseSta = 163,
            raidTier = "C", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "리피아", en = "Leafeon",
            baseAtk = 216, baseDef = 219, baseSta = 163,
            raidTier = "D", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "글레이시아", en = "Glaceon",
            baseAtk = 238, baseDef = 205, baseSta = 163,
            raidTier = "C", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "윈디", en = "Arcanine",
            baseAtk = 227, baseDef = 166, baseSta = 207,
            raidTier = "C", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "프테라", en = "Aerodactyl",
            baseAtk = 221, baseDef = 159, baseSta = 190,
            raidTier = "B", greatTier = "-", ultraTier = "D", masterTier = "C",
        ),
        PokemonMeta(
            ko = "다투곰", en = "Ursaluna",
            baseAtk = 243, baseDef = 181, baseSta = 277,
            raidTier = "B", greatTier = "C", ultraTier = "C", masterTier = "S",
        ),
        PokemonMeta(
            ko = "멜메탈", en = "Melmetal",
            baseAtk = 226, baseDef = 190, baseSta = 264,
            raidTier = "B", greatTier = "S", ultraTier = "A", masterTier = "A",
        ),
        PokemonMeta(
            ko = "히드런", en = "Heatran",
            baseAtk = 251, baseDef = 213, baseSta = 209,
            raidTier = "B", greatTier = "-", ultraTier = "D", masterTier = "B",
        ),
        PokemonMeta(
            ko = "카푸느지느", en = "Tapu Fini",
            baseAtk = 189, baseDef = 254, baseSta = 172,
            raidTier = "D", greatTier = "D", ultraTier = "C", masterTier = "B",
        ),
        PokemonMeta(
            ko = "카푸꼬꼬꼭", en = "Tapu Koko",
            baseAtk = 250, baseDef = 181, baseSta = 172,
            raidTier = "B", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "카푸나비나", en = "Tapu Lele",
            baseAtk = 259, baseDef = 208, baseSta = 172,
            raidTier = "B", greatTier = "-", ultraTier = "D", masterTier = "A",
        ),
        PokemonMeta(
            ko = "카푸브루루", en = "Tapu Bulu",
            baseAtk = 249, baseDef = 215, baseSta = 172,
            raidTier = "B", greatTier = "-", ultraTier = "-", masterTier = "B",
        ),
        PokemonMeta(
            ko = "액스라이즈", en = "Haxorus",
            baseAtk = 284, baseDef = 172, baseSta = 183,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "노보청", en = "Conkeldurr",
            baseAtk = 243, baseDef = 158, baseSta = 233,
            raidTier = "B", greatTier = "C", ultraTier = "C", masterTier = "B",
        ),
        PokemonMeta(
            ko = "포푸니라", en = "Weavile",
            baseAtk = 243, baseDef = 171, baseSta = 172,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "D",
        ),
        PokemonMeta(
            ko = "자포코일", en = "Magnezone",
            baseAtk = 238, baseDef = 205, baseSta = 172,
            raidTier = "B", greatTier = "C", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "에레키블", en = "Electivire",
            baseAtk = 249, baseDef = 163, baseSta = 181,
            raidTier = "B", greatTier = "D", ultraTier = "C", masterTier = "C",
        ),
        PokemonMeta(
            ko = "마그마번", en = "Magmortar",
            baseAtk = 247, baseDef = 172, baseSta = 181,
            raidTier = "B", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "야느와르몽", en = "Dusknoir",
            baseAtk = 180, baseDef = 254, baseSta = 128,
            raidTier = "D", greatTier = "B", ultraTier = "A", masterTier = "-",
        ),
        PokemonMeta(
            ko = "샹델라", en = "Chandelure",
            baseAtk = 271, baseDef = 182, baseSta = 155,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "불카모스", en = "Volcarona",
            baseAtk = 264, baseDef = 189, baseSta = 198,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "짜랑고우거", en = "Kommo-o",
            baseAtk = 222, baseDef = 240, baseSta = 181,
            raidTier = "C", greatTier = "B", ultraTier = "B", masterTier = "B",
            aliases = listOf("kommo-o"),
        ),
        PokemonMeta(
            ko = "드래펄트", en = "Dragapult",
            baseAtk = 266, baseDef = 170, baseSta = 204,
            raidTier = "A", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "대도각참", en = "Kingambit",
            baseAtk = 238, baseDef = 203, baseSta = 225,
            raidTier = "B", greatTier = "C", ultraTier = "B", masterTier = "A",
        ),
        PokemonMeta(
            ko = "포푸니크", en = "Sneasler",
            baseAtk = 259, baseDef = 158, baseSta = 190,
            raidTier = "B", greatTier = "-", ultraTier = "-", masterTier = "C",
        ),
        PokemonMeta(
            ko = "파이어", en = "Moltres",
            baseAtk = 251, baseDef = 181, baseSta = 207,
            raidTier = "B", greatTier = "-", ultraTier = "D", masterTier = "B",
        ),
        PokemonMeta(
            ko = "썬더", en = "Zapdos",
            baseAtk = 253, baseDef = 185, baseSta = 207,
            raidTier = "B", greatTier = "D", ultraTier = "B", masterTier = "B",
        ),
        PokemonMeta(
            ko = "프리져", en = "Articuno",
            baseAtk = 192, baseDef = 236, baseSta = 207,
            raidTier = "C", greatTier = "C", ultraTier = "B", masterTier = "B",
        ),
    )

    private data class MatchKey(
        val normalized: String,
        val isHangul: Boolean,
        val meta: PokemonMeta
    )

    private val matchKeys: List<MatchKey> = buildList {
        for (meta in all) {
            val keys = mutableSetOf<String>()
            keys.add(meta.ko)
            keys.add(meta.en)
            val enBase = meta.en.substringBefore(" (").trim()
            if (enBase.isNotEmpty()) keys.add(enBase)
            keys.addAll(meta.aliases)
            for (key in keys) {
                val norm = compact(key)
                if (norm.length >= 2) {
                    add(MatchKey(norm, norm.any { it.isHangulSyllable() }, meta))
                }
            }
        }
    }.sortedByDescending { it.normalized.length }

    /** Removes whitespace and punctuation so OCR spacing quirks do not break matching. */
    private fun compact(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text.lowercase(Locale.ROOT)) {
            if (ch.isLetterOrDigit()) sb.append(ch)
        }
        return sb.toString()
    }

    private fun Char.isHangulSyllable(): Boolean = this in '\uAC00'..'\uD7A3'

    /** Finds a Pokémon in the local database by Korean or English name inside OCR text. */
    fun findByName(ocrText: String): PokemonMeta? {
        if (ocrText.isBlank()) return null
        val compactText = compact(ocrText)
        if (compactText.isEmpty()) return null
        for (key in matchKeys) {
            if (compactText.contains(key.normalized)) return key.meta
        }
        return null
    }

    fun findByKoreanName(name: String): PokemonMeta? =
        all.firstOrNull { it.ko == name || it.ko.replace(" ", "") == name.replace(" ", "") }
}

/** Final recommendation type shown on the floating result card. */
enum class RecommendationType {
    PERFECT, RAID_MASTER, PVP, TRANSFER
}

data class Evaluation(
    val atk: Int,
    val def: Int,
    val sta: Int,
    val ivTotal: Int,
    val ivPercent: Double,
    val headline: String,
    val reason: String,
    val tierLine: String?,
    val type: RecommendationType,
    val metaFound: Boolean
) {
    val ivPercentText: String
        get() = String.format(Locale.US, "%.1f%%", ivPercent)
}

object PokemonEvaluator {

    const val HEADLINE_PERFECT = "✨ 100% / 고개체 보관"
    const val HEADLINE_RAID = "🌟 보관 추천 (레이드 / 마스터리그)"
    const val HEADLINE_PVP = "⚔️ 배틀리그 유망주 (슈퍼 / 하이퍼리그)"
    const val HEADLINE_TRANSFER = "🔄 사탕 / 교환 / 박사행 추천"

    private val TOP_TIERS = setOf("S", "A")
    private val DECENT_TIERS = setOf("B", "C")

    fun tierLabel(tier: String): String = when (tier) {
        "S", "A", "B", "C", "D" -> "${tier}티어"
        else -> "없음"
    }

    /**
     * Evaluates IV spread against raid / Master League / Great League / Ultra League
     * suitability using the local meta database (when the Pokémon is known) and
     * generic IV heuristics otherwise.
     */
    fun evaluate(meta: PokemonMeta?, atkIn: Int, defIn: Int, staIn: Int): Evaluation {
        val atk = atkIn.coerceIn(0, 15)
        val def = defIn.coerceIn(0, 15)
        val sta = staIn.coerceIn(0, 15)
        val total = atk + def + sta
        val percent = total / 45.0 * 100.0
        val pctText = String.format(Locale.US, "%.1f%%", percent)
        val metaFound = meta != null
        val tierLine = meta?.let {
            "레이드 ${tierLabel(it.raidTier)} · 슈퍼 ${tierLabel(it.greatTier)} · 하이퍼 ${tierLabel(it.ultraTier)} · 마스터 ${tierLabel(it.masterTier)}"
        }

        val raidTop = meta != null && meta.raidTier in TOP_TIERS
        val masterTop = meta != null && meta.masterTier in TOP_TIERS
        val greatTop = meta != null && meta.greatTier in TOP_TIERS
        val ultraTop = meta != null && meta.ultraTier in TOP_TIERS
        val pvpTop = greatTop || ultraTop

        val pvpTierBest = buildList {
            if (greatTop && meta != null) add("슈퍼리그 ${tierLabel(meta.greatTier)}")
            if (ultraTop && meta != null) add("하이퍼리그 ${tierLabel(meta.ultraTier)}")
        }.joinToString(" · ")

        val lowAttack = atk <= 5
        val strongBulk = def >= 12 && sta >= 12
        // PvP wants low Attack (so the CP cap allows a higher level) and high Def/HP.
        val pvpSpread = (lowAttack && def + sta >= 22) || (atk <= 8 && strongBulk)
        val raidSpread = total >= 37 || (atk >= 13 && total >= 33)
        val masterSpread = atk >= 13 && def >= 12 && sta >= 12

        fun result(
            headline: String,
            reason: String,
            type: RecommendationType
        ) = Evaluation(
            atk = atk,
            def = def,
            sta = sta,
            ivTotal = total,
            ivPercent = percent,
            headline = headline,
            reason = reason,
            tierLine = tierLine,
            type = type,
            metaFound = metaFound
        )

        // 1) 100% (15/15/15)
        if (total == 45) {
            val reason = when {
                meta != null && (raidTop || masterTop) -> {
                    val parts = buildList {
                        if (raidTop) add("레이드 ${tierLabel(meta.raidTier)}")
                        if (masterTop) add("마스터리그 ${tierLabel(meta.masterTier)}")
                    }.joinToString(" · ")
                    "100% 개체! $parts · 최우선 강화 추천!"
                }
                meta != null && pvpTop -> "100% 개체! ${pvpTierBest}에서도 최상급이라 소중히 보관 추천!"
                else -> "100% 개체값! 희소한 완벽 개체라 소중히 보관하세요."
            }
            return result(HEADLINE_PERFECT, reason, RecommendationType.PERFECT)
        }

        // 2) Pokémon with a known PvP meta tier + low-attack/high-bulk spread
        if (meta != null && pvpTop && pvpSpread && !(masterTop && masterSpread)) {
            val reason = "$pvpTierBest · 저공고방체($atk/$def/$sta) 배틀용 개체!"
            return result(HEADLINE_PVP, reason, RecommendationType.PVP)
        }

        // 3) Raid / Master League candidate from the meta database
        if (meta != null && (raidTop || masterTop)) {
            val raidOk = raidSpread ||
                (raidTop && total >= 30 && atk >= 10) ||
                (masterTop && total >= 33)
            if (raidOk) {
                val parts = buildList {
                    if (raidTop) add("레이드 ${tierLabel(meta.raidTier)}")
                    if (masterTop) add("마스터리그 ${tierLabel(meta.masterTier)}")
                }.joinToString(" · ")
                val tail = when {
                    atk >= 13 && total >= 37 -> "공${atk} 고개체라 강화 추천!"
                    atk >= 10 -> "공${atk} 준수한 개체라 레이드 딜러로 추천!"
                    else -> "개체값 ${total}/45로 충분히 활용 가능!"
                }
                return result(HEADLINE_RAID, "$parts · $tail", RecommendationType.RAID_MASTER)
            }
        }

        // 4) Known Pokémon outside the top tiers
        if (meta != null) {
            val decentRaid = meta.raidTier == "B" && total >= 37
            val decentMaster = meta.masterTier == "B" && masterSpread && total >= 37
            if (decentRaid || decentMaster) {
                val reason = if (decentRaid) {
                    "레이드 B티어 · 고개체($total/45)라 서브 딜러로 활용 가능!"
                } else {
                    "마스터리그 B티어 · 고개체($atk/$def/$sta)로 활용 가능!"
                }
                return result(HEADLINE_RAID, reason, RecommendationType.RAID_MASTER)
            }
            val decentPvp = (meta.greatTier in DECENT_TIERS || meta.ultraTier in DECENT_TIERS) &&
                pvpSpread && total >= 24
            if (decentPvp) {
                val league = if (meta.ultraTier in DECENT_TIERS || ultraTop) {
                    "하이퍼리그 ${tierLabel(meta.ultraTier)}"
                } else {
                    "슈퍼리그 ${tierLabel(meta.greatTier)}"
                }
                val reason = "$league · 저공고방체($atk/$def/$sta) 배틀용으로 쓸 만해요!"
                return result(HEADLINE_PVP, reason, RecommendationType.PVP)
            }
            val reason = if (total >= 30) {
                "개체값 $total/45($pctText) · 레이드·배틀리그 티어가 낮아 교환·사탕 정리 추천"
            } else {
                "개체값 $total/45($pctText) · 활용도가 낮아 사탕·박사행 추천"
            }
            return result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER)
        }

        // 5) Not in the local database -> generic IV heuristics
        if (lowAttack && def + sta >= 22 && total >= 24) {
            val reason = "저공고방체($atk/$def/$sta) · 슈퍼·하이퍼리그 배틀용 후보!"
            return result(HEADLINE_PVP, reason, RecommendationType.PVP)
        }
        if (raidSpread) {
            val reason = if (atk >= 13) {
                "고개체($total/45) · 공${atk}로 레이드·마스터리그에서 활약 가능!"
            } else {
                "고개체($total/45) · 레이드·마스터리그용으로 준수!"
            }
            return result(HEADLINE_RAID, reason, RecommendationType.RAID_MASTER)
        }
        if (pvpSpread) {
            val reason = "저공고방체($atk/$def/$sta) · 슈퍼·하이퍼리그 배틀용 후보!"
            return result(HEADLINE_PVP, reason, RecommendationType.PVP)
        }
        val reason = if (total >= 30) {
            "개체값 $total/45($pctText) · 레이드 주력으로는 아쉬워 교환·사탕 추천"
        } else {
            "개체값 $total/45($pctText) · 레이드·배틀 모두 애매해 사탕·교환 추천"
        }
        return result(HEADLINE_TRANSFER, reason, RecommendationType.TRANSFER)
    }
}
