package com.zianblk.zianutilities.core.raids

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.Random

class RaidGenerationPickTest {
    @Test fun `a denied boss is re-rolled among the allowed ones`() {
        val picked = RaidGenerationPick.reroll(listOf("gen1", "gen9", "gen2"), { it != "gen1" && it != "gen9" }, Random(1))
        assertEquals("gen2", picked.get())
    }

    @Test fun `every candidate denied gives nothing so the join is cancelled`() {
        assertTrue(RaidGenerationPick.reroll(listOf("a", "b"), { false }, Random(1)).isEmpty)
        assertTrue(RaidGenerationPick.reroll(emptyList<String>(), { true }, Random(1)).isEmpty)
    }

    private data class Boss(val name: String, val tier: Int, val open: Boolean)

    @Test fun `same tier wins when it has an open boss`() {
        val bosses = listOf(Boss("a", 4, false), Boss("b", 4, true), Boss("c", 3, true))
        assertEquals("b", RaidGenerationPick.nearestTier(bosses, { it.tier }, 4, { it.open }, Random(1)).get().name)
    }

    @Test fun `a tier with no open boss falls back to the nearest tier and the lower one on a tie`() {
        val bosses = listOf(Boss("dhelmise", 4, false), Boss("low", 3, true), Boss("high", 5, true), Boss("far", 0, true))
        assertEquals("low", RaidGenerationPick.nearestTier(bosses, { it.tier }, 4, { it.open }, Random(1)).get().name)
        val onlyHigher = listOf(Boss("dhelmise", 4, false), Boss("high", 6, true), Boss("far", 0, true))
        assertEquals("high", RaidGenerationPick.nearestTier(onlyHigher, { it.tier }, 4, { it.open }, Random(1)).get().name)
    }

    @Test fun `no open boss anywhere gives nothing`() {
        assertTrue(RaidGenerationPick.nearestTier(listOf(Boss("a", 2, false)), { it.tier }, 2, { it.open }, Random(1)).isEmpty)
    }
}
