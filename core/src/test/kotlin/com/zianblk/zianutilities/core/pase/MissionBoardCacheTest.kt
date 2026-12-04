package com.zianblk.zianutilities.core.pase

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

class MissionBoardCacheTest {
    private val day = LocalDate.of(2026, 12, 3)

    @Test
    fun theSameRulesAndDayReuseTheDraw() {
        val rules = PaseRules.defaults()
        assertSame(MissionBoard.forDay(day, rules), MissionBoard.forDay(day, rules))
    }

    @Test
    fun aReloadWithOtherRulesRecomputes() {
        val before = PaseRules.defaults()
        val cached = MissionBoard.forDay(day, before)
        val after = before.run {
            PaseRules(levels(), xpPerLevel(), dailyCap(), boostCap(), boostFactor(), boostDays(), extraLevelXp(), maxExtraLevels(), resetTime(), zone(),
                seasonMonths(), streakEnabled(), sourceCaps(), 8, missions(), listOf(PaseRules.NETHER))
        }
        val fresh = MissionBoard.forDay(day, after)
        assertNotEquals(cached, fresh)
        assertEquals(true, fresh.all { it.dimension == PaseRules.NETHER })
        /* back to the first rules: recomputed, same draw as before (the draw depends only on day and rules) */
        assertEquals(cached, MissionBoard.forDay(day, before))
        assertEquals(cached, MissionBoard.forDay(day.plusDays(1), before).let { MissionBoard.forDay(day, before) })
    }
}
