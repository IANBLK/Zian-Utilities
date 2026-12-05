package com.zianblk.zianutilities.core.pase

import com.zianblk.zianutilities.core.pase.CalendarEngine.SlotState
import com.zianblk.zianutilities.core.pase.CalendarEngine.Status
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class CalendarEngineTest {
    private fun cfg(cycle: Int = 28, minutes: Int = 0, enabled: Boolean = true, big: Set<Int> = CalendarConfig.DEFAULT_BIG) = CalendarConfig(
        enabled, cycle, big, minutes,
        CalendarConfig.wrap((1..28).associateWith { listOf(PaseReward.item("minecraft:bread", it, null).withId("a")) }))

    private fun player() = PlayerCalendar(UUID.randomUUID())
    private fun day(n: Int) = java.time.LocalDate.of(2026, 1, 1).plusDays(n.toLong()).toString()

    @Test fun `each claim moves one day forward and gives that day`() {
        val c = player(); val k = cfg()
        for (d in 1..3) {
            val r = CalendarEngine.claim(c, k, day(d), 1000L)
            assertEquals(Status.OK, r.status()); assertEquals(d, r.day())
            assertEquals(d, r.added().single().level); assertEquals("minecraft:bread", r.added().single().reward.item()); assertEquals(d, r.added().single().reward.count())
        }
        assertEquals(3, c.claimed)
    }

    @Test fun `missed days lose nothing and there is no streak`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L)
        val r = CalendarEngine.claim(c, k, day(20), 0L)
        assertEquals(2, r.day())
        assertEquals(2, c.claimed)
    }

    @Test fun `only one claim per game day, however many times it is pressed`() {
        val c = player(); val k = cfg()
        assertTrue(CalendarEngine.claim(c, k, day(1), 0L).ok())
        val prizes = c.journal.prizes.size
        repeat(5) { assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(1), 0L).status()) }
        assertEquals(prizes, c.journal.prizes.size); assertEquals(1, c.claimed)
        assertTrue(CalendarEngine.claim(c, k, day(2), 0L).ok())
    }

    @Test fun `the game day changes at the reset hour of the pass`() {
        val rules = PaseRules.defaults()
        val reset = rules.resetTime()
        val zone = rules.zone()
        val at = java.time.LocalDate.of(2026, 3, 10).atTime(reset).atZone(zone).toInstant()
        val before = CalendarEngine.dayOf(rules, at.minusSeconds(1))
        val after = CalendarEngine.dayOf(rules, at)
        assertNotEquals(before, after)
        assertEquals(after, CalendarEngine.dayOf(rules, at.plusSeconds(3600 * 20)))
        assertEquals(java.time.LocalDate.parse(before).plusDays(1).toString(), after)
    }

    @Test fun `after the last day a new cycle starts at day 1 the next day`() {
        val c = player(); val k = cfg(7)
        for (d in 1..7) assertEquals(d, CalendarEngine.claim(c, k, day(d), 0L).day())
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(7), 0L).status())
        val r = CalendarEngine.claim(c, k, day(8), 0L)
        assertEquals(1, r.day()); assertEquals(2, c.cycle); assertEquals(1, c.claimed)
        assertEquals(7, c.journal.prizes.values.count { it.seasonId == "calendario-1" })
        assertEquals(1, c.journal.prizes.values.count { it.seasonId == "calendario-2" })
    }

    @Test fun `lowering the cycle from 28 to 7 on day 20 starts a new cycle without giving anything twice`() {
        val c = player()
        for (d in 1..20) CalendarEngine.claim(c, cfg(28), day(d), 0L)
        val given = c.journal.prizes.keys.toSet()
        /* The same day it is lowered the screen still shows what was claimed and nothing more can be claimed. */
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, cfg(7), day(20), 0L).status())
        val v = CalendarEngine.view(c, cfg(7), day(21))
        assertEquals(7, v.slots().size); assertTrue(v.slots().none { it.state() == SlotState.CLAIMED }); assertEquals(SlotState.TODAY, v.slots()[0].state())
        val r = CalendarEngine.claim(c, cfg(7), day(21), 0L)
        assertEquals(1, r.day()); assertEquals(2, c.cycle)
        assertTrue(given.all { c.journal.prizes.containsKey(it) }, "what was owed stays")
        assertEquals(1, c.journal.prizes.size - given.size)
    }

    @Test fun `raising the cycle from 7 to 28 keeps going where the player was`() {
        val c = player()
        for (d in 1..3) CalendarEngine.claim(c, cfg(7), day(d), 0L)
        assertEquals(4, CalendarEngine.claim(c, cfg(28), day(10), 0L).day())
        assertEquals(1, c.cycle)
    }

    @Test fun `a lowered cycle that has not been reached yet is not touched`() {
        val c = player()
        for (d in 1..3) CalendarEngine.claim(c, cfg(28), day(d), 0L)
        assertEquals(4, CalendarEngine.claim(c, cfg(7), day(10), 0L).day())
    }

    @Test fun `minOnlineMinutes blocks the claim until enough time is online today`() {
        val c = player(); val k = cfg(minutes = 10)
        val no = CalendarEngine.claim(c, k, day(1), 0L)
        assertEquals(Status.TOO_SOON, no.status()); assertEquals(10, no.minutesLeft()); assertEquals(0, c.claimed); assertTrue(c.journal.prizes.isEmpty())
        assertFalse(CalendarEngine.addOnline(c, day(1), 30)); assertTrue(CalendarEngine.addOnline(c, day(1), 30))
        repeat(8) { CalendarEngine.addOnline(c, day(1), 60) }
        assertEquals(Status.TOO_SOON, CalendarEngine.claim(c, k, day(1), 0L).status())
        CalendarEngine.addOnline(c, day(1), 60)
        assertEquals(10, CalendarEngine.onlineMinutes(c, day(1)))
        assertTrue(CalendarEngine.claim(c, k, day(1), 0L).ok())
        /* Another day starts at zero. */
        assertEquals(0, CalendarEngine.onlineMinutes(c, day(2)))
        assertEquals(Status.TOO_SOON, CalendarEngine.claim(c, k, day(2), 0L).status())
    }

    @Test fun `a disabled calendar and a locked player give nothing`() {
        val c = player()
        assertEquals(Status.DISABLED, CalendarEngine.claim(c, cfg(enabled = false), day(1), 0L).status())
        c.journal.locked = true
        assertEquals(Status.LOCKED, CalendarEngine.claim(c, cfg(), day(1), 0L).status())
        assertTrue(c.journal.prizes.isEmpty())
    }

    @Test fun `a claim that could not be saved is reverted completely and can be repeated`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L)
        val r = CalendarEngine.claim(c, k, day(2), 0L)
        CalendarEngine.revert(c, r)
        assertEquals(1, c.claimed); assertEquals(day(1), c.lastDay); assertEquals(1, c.journal.prizes.size)
        assertEquals(2, CalendarEngine.claim(c, k, day(2), 0L).day())
    }

    @Test fun `the prize of a day is created once, so delivering again after a restart cannot duplicate it`() {
        val c = player(); val k = cfg()
        val r = CalendarEngine.claim(c, k, day(1), 0L)
        val id = r.added().single().id
        /* A later claim of the same cycle and day (an admin moved the player back) uses a new cycle number: another id, never the delivered one. */
        r.added().single().state = Prize.State.DELIVERED
        CalendarEngine.setDay(c, 1)
        val again = CalendarEngine.claim(c, k, day(1), 0L)
        assertNotEquals(id, again.added().single().id)
        assertEquals(Prize.State.DELIVERED, c.journal.prizes[id]!!.state)
    }

    @Test fun `the admin can put a player on a day and reset them`() {
        val c = player(); val k = cfg()
        for (d in 1..5) CalendarEngine.claim(c, k, day(d), 0L)
        CalendarEngine.setDay(c, 12)
        assertEquals(12, CalendarEngine.claim(c, k, day(5), 0L).day())
        CalendarEngine.reset(c)
        assertEquals(1, CalendarEngine.claim(c, k, day(5), 0L).day())
    }

    @Test fun `old delivered prizes are pruned and pending ones are kept, so the file does not grow`() {
        val c = player(); val k = cfg(7)
        for (d in 1..14) {
            val r = CalendarEngine.claim(c, k, day(d), 0L)
            r.added().forEach { it.state = if (d == 3) Prize.State.PENDING else Prize.State.DELIVERED }
            CalendarEngine.prune(c)
        }
        assertTrue(c.journal.prizes.size <= 8)
        assertTrue(c.journal.prizes.values.any { it.state == Prize.State.PENDING && it.seasonId == "calendario-1" })
    }

    @Test fun `the view marks claimed, today, waiting, next, future and big days`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L).added().forEach { it.state = Prize.State.DELIVERED }
        var v = CalendarEngine.view(c, k, day(1))
        assertEquals(SlotState.CLAIMED, v.slots()[0].state()); assertEquals(SlotState.NEXT, v.slots()[1].state()); assertEquals(SlotState.FUTURE, v.slots()[2].state())
        assertTrue(v.claimedToday()); assertFalse(v.canClaim())
        v = CalendarEngine.view(c, k, day(2))
        assertEquals(SlotState.TODAY, v.slots()[1].state()); assertTrue(v.canClaim())
        assertEquals(listOf(7, 14, 21, 28), v.slots().filter { it.big() }.map { it.day() })
        assertEquals(SlotState.WAITING, CalendarEngine.view(c, cfg(minutes = 5), day(2)).slots()[1].state())
        assertEquals(listOf(7), CalendarEngine.view(c, cfg(7), day(2)).slots().filter { it.big() }.map { it.day() })
    }

    @Test fun `a pending prize shows on its day`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L)
        assertEquals(SlotState.PENDING, CalendarEngine.view(c, k, day(1)).slots()[0].state())
        assertEquals(1, CalendarEngine.view(c, k, day(1)).pending())
    }

    @Test fun `the config refuses a cycle that is not 7 or 28, a bad big day and a bad number of minutes`() {
        val r = CalendarConfig.wrap(mapOf())
        for (bad in listOf(0, 10, 30)) assertThrows(PaseDataException::class.java) { CalendarConfig(true, bad, setOf(), 0, r) }
        assertThrows(PaseDataException::class.java) { CalendarConfig(true, 28, setOf(29), 0, r) }
        assertThrows(PaseDataException::class.java) { CalendarConfig(true, 28, setOf(), 1441, r) }
        assertThrows(PaseDataException::class.java) { CalendarConfig(true, 28, setOf(), -1, r) }
    }
}
