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
}
