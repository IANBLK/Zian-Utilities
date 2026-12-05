package com.zianblk.zianutilities.core.pase

import com.zianblk.zianutilities.core.pase.PaseScreenModel.CellState
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID

class PaseScreenModelTest {
    private val rules = PaseRules.defaults()
    private val rewards: SeasonRewards = SeasonRewards(
        10, (1..200).associateWith { SeasonRewards.Level(listOf(PaseReward.item("minecraft:bread", 2, null)), listOf(PaseReward.coins("avecoins", 100), PaseReward.command("say x"))) }, 5, listOf())

    private fun player(level: Int, premium: Boolean = false, extra: Int = 0) = PlayerPase(UUID.randomUUID()).also {
        it.progress("s").xp = level.toLong() * rules.xpPerLevel()
        it.progress("s").extraXp = extra.toLong() * rules.extraLevelXp()
        if (premium) it.premium.add("s")
    }

    @Test fun `200 levels are 29 pages of 7 and the current season adds the extra ones`() {
        assertEquals(29, PaseScreenModel.pages(rules, false))
        assertEquals(44, PaseScreenModel.pages(rules, true))
        assertEquals(0, PaseScreenModel.pageOfLevel(rules, 1)); assertEquals(1, PaseScreenModel.pageOfLevel(rules, 8)); assertEquals(28, PaseScreenModel.pageOfLevel(rules, 999))
    }

    @Test fun `the last page of the pass screen ends on level 200`() {
        val p = PaseScreenModel.page(player(200), rules, rewards, "s", false, PaseScreenModel.pages(rules, false) - 1)
        assertEquals(200, p.rows().last().level())
    }

    @Test fun `a page is bounded and out of range pages are refused`() {
        val p = PaseScreenModel.page(player(12), rules, rewards, "s", true, 1)
        assertEquals(7, p.rows().size); assertEquals(8, p.rows()[0].level()); assertEquals(14, p.rows()[6].level())
        assertTrue(p.rows().all { it.free().rewards().size <= PaseScreenModel.MAX_REWARDS })
        for (bad in listOf(-1, 44, 1000)) assertThrows(IllegalArgumentException::class.java) { PaseScreenModel.page(player(1), rules, rewards, "s", true, bad) }
        assertThrows(IllegalArgumentException::class.java) { PaseScreenModel.page(player(1), rules, rewards, "s", false, 29) }
    }

    @Test fun `states follow level premium and the prize journal`() {
        val pl = player(12)
        val row = PaseScreenModel.page(pl, rules, rewards, "s", true, 1).rows()
        assertEquals(CellState.AVAILABLE, row[0].free().state()) // level 8 reached, no prize yet
        assertEquals(CellState.FUTURE, row[5].free().state()) // level 13 (row 5)
        assertEquals(CellState.LOCKED, row[0].paid().state())
        val z = Prize("s", Prize.Track.FREE, 8, "0", PaseReward.item("minecraft:bread", 2, null)); z.state = Prize.State.DELIVERED
        pl.prizes[z.id] = z
        assertEquals(CellState.CLAIMED, PaseScreenModel.page(pl, rules, rewards, "s", true, 1).rows()[0].free().state())
        pl.premium.add("s")
        assertEquals(CellState.AVAILABLE, PaseScreenModel.page(pl, rules, rewards, "s", true, 1).rows()[0].paid().state())
        assertEquals(CellState.FUTURE, PaseScreenModel.page(pl, rules, rewards, "s", true, 1).rows()[5].paid().state())
    }

    @Test fun `commands are never sent to the client`() {
        val cell = PaseScreenModel.page(player(1, true), rules, rewards, "s", true, 0).rows()[0].paid()
        assertEquals(listOf(PaseScreenModel.Kind.COINS, PaseScreenModel.Kind.HIDDEN), cell.rewards().map { it.kind() })
        assertTrue(cell.rewards().all { !it.text().contains("say") })
    }

    @Test fun `extra levels are paid only and give a roll every 5`() {
        val free = PaseScreenModel.page(player(200, false, 7), rules, rewards, "s", true, 29)
        assertTrue(free.extra()); assertTrue(free.rows().all { it.free().state() == CellState.NONE })
        assertEquals(CellState.NONE, free.rows()[0].paid().state()); assertEquals(CellState.LOCKED, free.rows()[4].paid().state())
        val paid = PaseScreenModel.page(player(200, true, 7), rules, rewards, "s", true, 29).rows()
        assertEquals(CellState.AVAILABLE, paid[4].paid().state()); assertEquals(CellState.FUTURE, PaseScreenModel.page(player(200, true, 7), rules, rewards, "s", true, 30).rows()[2].paid().state())
    }

    @Test fun `a season without rewards file shows empty cells`() {
        val p = PaseScreenModel.page(player(5), rules, null, "s", true, 0)
        assertTrue(p.rows().all { it.free().state() == CellState.NONE && it.paid().state() == CellState.NONE }); assertFalse(p.available())
    }

    @Test fun `previous season is offered while incomplete or with pending prizes`() {
        val prev = Season("s", Instant.EPOCH, Instant.EPOCH.plusSeconds(10))
        assertFalse(PaseScreenModel.previousOffered(player(1), rules, null))
        assertTrue(PaseScreenModel.previousOffered(player(199), rules, prev))
        val done = player(200)
        assertFalse(PaseScreenModel.previousOffered(done, rules, prev))
        val z = Prize("s", Prize.Track.FREE, 1, "0", PaseReward.item("minecraft:bread", 1, null)); done.prizes[z.id] = z
        assertTrue(PaseScreenModel.previousOffered(done, rules, prev))
    }

    @Test fun `seconds to reset count to the next reset hour`() {
        val r = PaseRules(200, 800, 4000, 8000, 2, 10, 1500, 100, LocalTime.of(4, 0), ZoneOffset.UTC, 2, false, mapOf(), 4, rules.missions())
        assertEquals(3600, PaseScreenModel.secondsToReset(r, Instant.parse("2026-12-03T03:00:00Z")))
        assertEquals(23 * 3600, PaseScreenModel.secondsToReset(r, Instant.parse("2026-12-03T05:00:00Z")))
        assertEquals(24 * 3600, PaseScreenModel.secondsToReset(r, Instant.parse("2026-12-03T04:00:00Z")))
    }

    @Test fun `session needs the token, expires and throttles`() {
        val s = PaseSession(1000)
        assertFalse(s.accept("nope", 1000)); assertFalse(s.accept(null, 1000))
        assertTrue(s.accept(s.token.toString(), 1500))
        assertFalse(s.throttled(2000)); assertTrue(s.throttled(2100)); assertFalse(s.throttled(2300))
        assertTrue(s.accept(s.token.toString(), 1500 + PaseSession.TTL_MILLIS))
        assertFalse(s.accept(s.token.toString(), 1500 + 2 * PaseSession.TTL_MILLIS + 1))
    }
}
