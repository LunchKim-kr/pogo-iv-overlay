package com.pogoivoverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PokemonComparatorTest {

    private fun entry(
        id: Long,
        speciesId: String,
        name: String,
        cp: Int,
        atk: Int,
        def: Int,
        sta: Int,
        familyKey: String,
        greatRank: Int? = null,
        greatTier: String? = null,
        greatTrap: Boolean = false,
        isShiny: Boolean = false,
        isGigantamax: Boolean = false,
        formLabel: String? = "일반"
    ): HistoryEntry {
        val ivPct = (atk + def + sta) / 45.0 * 100.0
        return HistoryEntry(
            id = id,
            timestamp = 1000L + id,
            speciesId = speciesId,
            name = name,
            enName = null,
            cp = cp,
            atk = atk,
            def = def,
            sta = sta,
            ivPercent = ivPct,
            greatRank = greatRank,
            greatTier = greatTier,
            greatCpTrap = greatTrap,
            isShiny = isShiny,
            isGigantamax = isGigantamax,
            formLabel = formLabel,
            familyKey = familyKey
        )
    }

    @Test
    fun groupsByFamilyAndAssignsKeepAndTransferRoles() {
        val list = listOf(
            entry(1, "dragonite", "망나뇽", 3700, 15, 15, 15, "FAMILY_DRATINI"),
            entry(2, "dratini", "미뇽", 512, 10, 11, 12, "FAMILY_DRATINI"),
            entry(3, "dratini", "미뇽", 641, 8, 9, 10, "FAMILY_DRATINI"),
            entry(4, "dratini", "미뇽", 420, 2, 15, 14, "FAMILY_DRATINI", greatRank = 18, greatTier = "A"),
            entry(5, "dratini", "미뇽", 300, 1, 2, 3, "FAMILY_DRATINI", isShiny = true)
        )
        val groups = PokemonComparator.groupAndCompare(list, groupByFamily = true)
        assertEquals(1, groups.size)
        val g = groups.first()
        assertEquals(5, g.items.size)

        val roleById = g.items.associate { it.entry.id to it.role }
        assertEquals(PokemonComparator.KeepRole.PERFECT, roleById[1L])
        assertEquals(PokemonComparator.KeepRole.PVP_GREAT_BEST, roleById[4L])
        assertEquals(PokemonComparator.KeepRole.TRADE_CANDIDATE, roleById[5L])
        assertEquals(PokemonComparator.KeepRole.TRANSFER, roleById[2L])
        assertEquals(PokemonComparator.KeepRole.TRANSFER, roleById[3L])

        assertNotNull(g.transferSearchQuery)
        assertEquals("미뇽&cp512,cp641", g.transferSearchQuery)
        assertEquals(3, g.keepCount)
        assertEquals(2, g.transferCount)
        assertFalse(g.items.first { it.entry.id == 2L }.role.isKeep)
    }

    @Test
    fun uncheckedRecordsAreNeverTransferredAndNeverOutrankOthers() {
        val list = listOf(
            entry(1, "dratini", "미뇽", 512, 10, 11, 12, "FAMILY_DRATINI").copy(ivVerified = true),
            entry(2, "dratini", "미뇽", 600, 15, 15, 14, "FAMILY_DRATINI").copy(ivVerified = false),
            entry(3, "dratini", "미뇽", 700, 0, 0, 0, "FAMILY_DRATINI"),
            entry(4, "dratini", "미뇽", 800, 3, 3, 3, "FAMILY_DRATINI").copy(ivVerified = true, formUncertain = true)
        )
        val group = PokemonComparator.groupAndCompare(list).single()
        val roles = group.items.associate { it.entry.id to it.role }
        for (id in 2L..4L) assertEquals(PokemonComparator.KeepRole.NEEDS_CHECK, roles[id])
        assertEquals("미뇽&cp512", group.transferSearchQuery)
        // 미확정 기록(98%)에 밀렸다는 이유가 붙으면 안 된다.
        assertFalse(group.items.first { it.entry.id == 1L }.reason.contains("15/15/14"))
        assertEquals(listOf(1L), PokemonComparator.stillTransferable(listOf(1L, 2L, 3L, 4L), list, true))
    }

    @Test
    fun transferQueriesStayPerSpeciesAndSkipKeptLookalikes() {
        val low = entry(1, "dratini", "미뇽", 512, 3, 3, 3, "F")
        val other = entry(2, "dragonair", "신뇽", 700, 3, 3, 3, "F")
        val mixed = PokemonComparator.buildTransferSearchQueries(listOf(low, other))
        assertEquals(listOf("미뇽&cp512", "신뇽&cp700"), mixed.queries)

        // 같은 이름·CP의 보관 개체가 있으면 게임에서 구분할 수 없다.
        val kept = entry(3, "dratini", "미뇽", 512, 15, 15, 15, "F")
        val guarded = PokemonComparator.buildTransferSearchQueries(listOf(low, other), listOf(low, other, kept))
        assertEquals(listOf("신뇽&cp700"), guarded.queries)
        assertEquals(1, guarded.skipped)

        // '뮤' 검색은 '뮤츠'도 찾는다. 이름을 모르는 기록은 검색어를 만들지 않는다.
        val mew = entry(4, "mew", "뮤", 900, 1, 1, 1, "M")
        val mewtwo = entry(5, "mewtwo", "뮤츠", 900, 15, 15, 15, "N")
        assertTrue(PokemonComparator.buildTransferSearchQueries(listOf(mew), listOf(mew, mewtwo)).queries.isEmpty())
        val unknown = mew.copy(id = 6, speciesId = null, name = "이름 미인식")
        assertTrue(PokemonComparator.buildTransferSearchQueries(listOf(unknown)).queries.isEmpty())
    }

    @Test
    fun gigantamaxAndShadowAreProtectedFromTransfer() {
        val list = listOf(
            entry(1, "charizard", "리자몽", 2800, 15, 15, 14, "FAMILY_CHARMANDER"),
            entry(2, "charizard", "리자몽", 1600, 5, 5, 5, "FAMILY_CHARMANDER", isGigantamax = true),
            entry(3, "charizard_shadow", "그림자 리자몽", 1500, 12, 10, 10, "FAMILY_CHARMANDER", formLabel = "그림자")
        )
        val groups = PokemonComparator.groupAndCompare(list, groupByFamily = true)
        val roles = groups.first().items.associate { it.entry.id to it.role }
        assertEquals(PokemonComparator.KeepRole.RAID_PRIMARY, roles[1L])
        assertEquals(PokemonComparator.KeepRole.SPECIAL_KEEP, roles[2L])
        assertEquals(PokemonComparator.KeepRole.SHADOW_KEEP, roles[3L])
        assertTrue(groups.first().transferCount == 0)
    }

    @Test
    fun matchSavedSpecimenHandlesExactUniqueCpAndMismatch() {
        val list = listOf(
            entry(1, "dragonite", "망나뇽", 3700, 15, 15, 15, "FAMILY_DRATINI"),
            entry(2, "dratini", "미뇽", 512, 10, 11, 12, "FAMILY_DRATINI"),
            entry(3, "charizard", "리자몽", 512, 14, 14, 14, "FAMILY_CHARMANDER")
        )
        val dragoniteMeta = PokemonDatabase.findByKoreanName("망나뇽")
        val exact = PokemonComparator.matchSavedSpecimen(list, 3700, dragoniteMeta)
        assertNotNull(exact)
        assertEquals(1L, exact!!.item.entry.id)
        assertEquals(PokemonComparator.KeepRole.PERFECT, exact.item.role)
        assertEquals(1, exact.rankInGroup)

        // CP가 유일하면 이름 미인식(meta == null)이어도 매칭
        val uniqueCpOnly = PokemonComparator.matchSavedSpecimen(list, 3700, null)
        assertNotNull(uniqueCpOnly)
        assertEquals(1L, uniqueCpOnly!!.item.entry.id)

        // CP가 중복(512)인데 이름이 없으면 오인식 방지를 위해 null 반환
        val ambiguous = PokemonComparator.matchSavedSpecimen(list, 512, null)
        assertEquals(null, ambiguous)

        // CP가 중복(512)이어도 이름이 있으면 정확히 구분
        val dratiniMeta = PokemonDatabase.findByKoreanName("미뇽")
        val disambiguated = PokemonComparator.matchSavedSpecimen(list, 512, dratiniMeta)
        assertNotNull(disambiguated)
        assertEquals(2L, disambiguated!!.item.entry.id)
        assertEquals(PokemonComparator.KeepRole.TRANSFER, disambiguated.item.role)

        // 저장되지 않은 CP는 null
        assertEquals(null, PokemonComparator.matchSavedSpecimen(list, 9999, dragoniteMeta))
    }

    @Test
    fun summarizeForEntryAndFormatCardBannerWork() {
        val list = listOf(
            entry(1, "dragonite", "망나뇽", 3700, 15, 15, 15, "FAMILY_DRATINI"),
            entry(2, "dratini", "미뇽", 512, 10, 11, 12, "FAMILY_DRATINI")
        )
        val summary = PokemonComparator.summarizeForEntry(list, 2L, wasMerged = true)
        assertNotNull(summary)
        assertEquals(2, summary!!.groupSize)
        assertEquals(1, summary.keepCount)
        assertEquals(1, summary.transferCount)
        assertEquals(PokemonComparator.KeepRole.TRANSFER, summary.role)

        val banner = PokemonComparator.formatCardBanner(summary)
        assertTrue(banner.contains("이미 저장된 개체"))
        assertTrue(banner.contains("박사행 추천"))
    }

    @Test
    fun savedOrderSortAndLuckyOldCatchProtectionWork() {
        val list = listOf(
            entry(1, "dragonite", "망나뇽", 3700, 15, 15, 15, "FAMILY_DRATINI").copy(timestamp = 3000L),
            entry(2, "dratini", "미뇽", 512, 5, 5, 5, "FAMILY_DRATINI").copy(timestamp = 1000L, isLucky = true),
            entry(3, "dratini", "미뇽", 400, 4, 4, 4, "FAMILY_DRATINI").copy(timestamp = 2000L, catchYear = 2018, isOldCatch = true)
        )
        val oldest = PokemonComparator.groupAndCompare(
            list,
            groupByFamily = true,
            itemSort = PokemonComparator.GroupItemSort.SAVED_OLDEST
        )
        assertEquals(listOf(2L, 3L, 1L), oldest.first().items.map { it.entry.id })
        val roles = oldest.first().items.associate { it.entry.id to it.role }
        assertEquals(PokemonComparator.KeepRole.SPECIAL_KEEP, roles[2L])
        assertEquals(PokemonComparator.KeepRole.TRADE_CANDIDATE, roles[3L])
        assertEquals(0, oldest.first().transferCount)
    }

    @Test
    fun megaEvolvedAndCostumeAreProtectedWithProperRoles() {
        val list = listOf(
            entry(1, "charizard", "리자몽", 2800, 15, 15, 14, "FAMILY_CHARMANDER"),
            entry(2, "charizard", "리자몽", 2400, 11, 10, 10, "FAMILY_CHARMANDER").copy(isMegaEvolved = true),
            entry(3, "charmander", "파이리", 500, 5, 5, 5, "FAMILY_CHARMANDER").copy(isCostume = true)
        )
        val group = PokemonComparator.groupAndCompare(list, groupByFamily = true).first()
        val roles = group.items.associate { it.entry.id to it.role }
        assertEquals(PokemonComparator.KeepRole.RAID_PRIMARY, roles[1L])
        assertEquals(PokemonComparator.KeepRole.MEGA_KEEP, roles[2L])
        assertEquals(PokemonComparator.KeepRole.SPECIAL_KEEP, roles[3L])
        assertTrue(group.items.first { it.entry.id == 2L }.tags.contains("🧬 메가"))
        assertTrue(group.items.first { it.entry.id == 3L }.tags.contains("🎀 의상"))
        assertEquals(0, group.transferCount)
    }
}
