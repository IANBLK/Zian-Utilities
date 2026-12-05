package com.zianblk.zianutilities.core.pase

import com.zianblk.zianutilities.core.pase.CalendarEngine.SlotState
import com.zianblk.zianutilities.core.pase.CalendarEngine.Status
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class CalendarEngineTest {
    private fun cfg(cycle: Int = 28, minutes: Int = 0, enabled: Boolean = true, big: Set<Int> = CalendarConfig.DEFAULT_BIG, streak: Boolean = false, hold: Boolean = false) = CalendarConfig(
        enabled, cycle, big, minutes, streak, hold,
        CalendarConfig.wrap((1..28).associateWith { listOf(PaseReward.item("minecraft:bread", it, null).withId("a")) }))

    private val none = emptySet<String>()
    private fun player() = PlayerCalendar(UUID.randomUUID())
    private fun day(n: Int) = java.time.LocalDate.of(2026, 1, 1).plusDays(n.toLong()).toString()

    @Test fun `each claim moves one day forward and gives that day`() {
        val c = player(); val k = cfg()
        for (d in 1..3) {
            val r = CalendarEngine.claim(c, k, day(d), 1000L, none)
            assertEquals(Status.OK, r.status()); assertEquals(d, r.day())
            assertEquals(d, r.added().single().level); assertEquals("minecraft:bread", r.added().single().reward.item()); assertEquals(d, r.added().single().reward.count())
        }
        assertEquals(3, c.claimed)
    }

    @Test fun `missed days lose nothing and there is no streak`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L, none)
        val r = CalendarEngine.claim(c, k, day(20), 0L, none)
        assertEquals(2, r.day())
        assertEquals(2, c.claimed)
    }

    @Test fun `only one claim per game day, however many times it is pressed`() {
        val c = player(); val k = cfg()
        assertTrue(CalendarEngine.claim(c, k, day(1), 0L, none).ok())
        val prizes = c.journal.prizes.size
        repeat(5) { assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(1), 0L, none).status()) }
        assertEquals(prizes, c.journal.prizes.size); assertEquals(1, c.claimed)
        assertTrue(CalendarEngine.claim(c, k, day(2), 0L, none).ok())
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
        for (d in 1..7) assertEquals(d, CalendarEngine.claim(c, k, day(d), 0L, none).day())
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(7), 0L, none).status())
        val r = CalendarEngine.claim(c, k, day(8), 0L, none)
        assertEquals(1, r.day()); assertEquals(2, c.cycle); assertEquals(1, c.claimed)
        assertEquals(7, c.journal.prizes.values.count { it.seasonId == "calendario-1" })
        assertEquals(1, c.journal.prizes.values.count { it.seasonId == "calendario-2" })
    }

    @Test fun `lowering the cycle from 28 to 7 on day 20 starts a new cycle without giving anything twice`() {
        val c = player()
        for (d in 1..20) CalendarEngine.claim(c, cfg(28), day(d), 0L, none)
        val given = c.journal.prizes.keys.toSet()
        /* The same day it is lowered the screen still shows what was claimed and nothing more can be claimed. */
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, cfg(7), day(20), 0L, none).status())
        val v = CalendarEngine.view(c, cfg(7), day(21), none)
        assertEquals(7, v.slots().size); assertTrue(v.slots().none { it.state() == SlotState.CLAIMED }); assertEquals(SlotState.TODAY, v.slots()[0].state())
        val r = CalendarEngine.claim(c, cfg(7), day(21), 0L, none)
        assertEquals(1, r.day()); assertEquals(2, c.cycle)
        assertTrue(given.all { c.journal.prizes.containsKey(it) }, "what was owed stays")
        assertEquals(1, c.journal.prizes.size - given.size)
    }

    @Test fun `raising the cycle from 7 to 28 keeps going where the player was`() {
        val c = player()
        for (d in 1..3) CalendarEngine.claim(c, cfg(7), day(d), 0L, none)
        assertEquals(4, CalendarEngine.claim(c, cfg(28), day(10), 0L, none).day())
        assertEquals(1, c.cycle)
    }

    @Test fun `a lowered cycle that has not been reached yet is not touched`() {
        val c = player()
        for (d in 1..3) CalendarEngine.claim(c, cfg(28), day(d), 0L, none)
        assertEquals(4, CalendarEngine.claim(c, cfg(7), day(10), 0L, none).day())
    }

    @Test fun `minOnlineMinutes blocks the claim until enough time is online today`() {
        val c = player(); val k = cfg(minutes = 10)
        val no = CalendarEngine.claim(c, k, day(1), 0L, none)
        assertEquals(Status.TOO_SOON, no.status()); assertEquals(10, no.minutesLeft()); assertEquals(0, c.claimed); assertTrue(c.journal.prizes.isEmpty())
        assertFalse(CalendarEngine.addOnline(c, day(1), 30)); assertTrue(CalendarEngine.addOnline(c, day(1), 30))
        repeat(8) { CalendarEngine.addOnline(c, day(1), 60) }
        assertEquals(Status.TOO_SOON, CalendarEngine.claim(c, k, day(1), 0L, none).status())
        CalendarEngine.addOnline(c, day(1), 60)
        assertEquals(10, CalendarEngine.onlineMinutes(c, day(1)))
        assertTrue(CalendarEngine.claim(c, k, day(1), 0L, none).ok())
        /* Another day starts at zero. */
        assertEquals(0, CalendarEngine.onlineMinutes(c, day(2)))
        assertEquals(Status.TOO_SOON, CalendarEngine.claim(c, k, day(2), 0L, none).status())
    }

    @Test fun `a disabled calendar and a locked player give nothing`() {
        val c = player()
        assertEquals(Status.DISABLED, CalendarEngine.claim(c, cfg(enabled = false), day(1), 0L, none).status())
        c.journal.locked = true
        assertEquals(Status.LOCKED, CalendarEngine.claim(c, cfg(), day(1), 0L, none).status())
        assertTrue(c.journal.prizes.isEmpty())
    }

    @Test fun `a claim that could not be saved is reverted completely and can be repeated`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L, none)
        val r = CalendarEngine.claim(c, k, day(2), 0L, none)
        CalendarEngine.revert(c, r)
        assertEquals(1, c.claimed); assertEquals(day(1), c.lastDay); assertEquals(1, c.journal.prizes.size)
        assertEquals(2, CalendarEngine.claim(c, k, day(2), 0L, none).day())
    }

    @Test fun `the prize of a day is created once, so delivering again after a restart cannot duplicate it`() {
        val c = player(); val k = cfg()
        val r = CalendarEngine.claim(c, k, day(1), 0L, none)
        val id = r.added().single().id
        /* A later claim of the same cycle and day (an admin moved the player back) uses a new cycle number: another id, never the delivered one. */
        r.added().single().state = Prize.State.DELIVERED
        CalendarEngine.setDay(c, 1)
        val again = CalendarEngine.claim(c, k, day(1), 0L, none)
        assertNotEquals(id, again.added().single().id)
        assertEquals(Prize.State.DELIVERED, c.journal.prizes[id]!!.state)
    }

    @Test fun `the admin can put a player on a day and reset them`() {
        val c = player(); val k = cfg()
        for (d in 1..5) CalendarEngine.claim(c, k, day(d), 0L, none)
        CalendarEngine.setDay(c, 12)
        assertEquals(12, CalendarEngine.claim(c, k, day(5), 0L, none).day())
        CalendarEngine.reset(c)
        assertEquals(1, CalendarEngine.claim(c, k, day(5), 0L, none).day())
    }

    @Test fun `old delivered prizes are pruned and pending ones are kept, so the file does not grow`() {
        val c = player(); val k = cfg(7)
        for (d in 1..14) {
            val r = CalendarEngine.claim(c, k, day(d), 0L, none)
            r.added().forEach { it.state = if (d == 3) Prize.State.PENDING else Prize.State.DELIVERED }
            CalendarEngine.prune(c)
        }
        assertTrue(c.journal.prizes.size <= 8)
        assertTrue(c.journal.prizes.values.any { it.state == Prize.State.PENDING && it.seasonId == "calendario-1" })
    }

    @Test fun `the view marks claimed, today, waiting, next, future and big days`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L, none).added().forEach { it.state = Prize.State.DELIVERED }
        var v = CalendarEngine.view(c, k, day(1), none)
        assertEquals(SlotState.CLAIMED, v.slots()[0].state()); assertEquals(SlotState.NEXT, v.slots()[1].state()); assertEquals(SlotState.FUTURE, v.slots()[2].state())
        assertTrue(v.claimedToday()); assertFalse(v.canClaim())
        v = CalendarEngine.view(c, k, day(2), none)
        assertEquals(SlotState.TODAY, v.slots()[1].state()); assertTrue(v.canClaim())
        assertEquals(listOf(7, 14, 21, 28), v.slots().filter { it.big() }.map { it.day() })
        assertEquals(SlotState.WAITING, CalendarEngine.view(c, cfg(minutes = 5), day(2), none).slots()[1].state())
        assertEquals(listOf(7), CalendarEngine.view(c, cfg(7), day(2), none).slots().filter { it.big() }.map { it.day() })
    }

    @Test fun `a pending prize shows on its day`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(1), 0L, none)
        assertEquals(SlotState.PENDING, CalendarEngine.view(c, k, day(1), none).slots()[0].state())
        assertEquals(1, CalendarEngine.view(c, k, day(1), none).pending())
    }

    @Test fun `the config refuses a cycle that is not 7 or 28, a bad big day and a bad number of minutes`() {
        val r = CalendarConfig.wrap(mapOf())
        for (bad in listOf(0, 10, 30)) assertThrows(PaseDataException::class.java) { CalendarConfig(true, bad, setOf(), 0, false, false, r) }
        assertThrows(PaseDataException::class.java) { CalendarConfig(true, 28, setOf(29), 0, false, false, r) }
        assertThrows(PaseDataException::class.java) { CalendarConfig(true, 28, setOf(), 1441, false, false, r) }
        assertThrows(PaseDataException::class.java) { CalendarConfig(true, 28, setOf(), -1, false, false, r) }
    }

    private fun alive(vararg n: Int) = n.map { day(it) }.toSet()

    @Test fun `with the streak on, missing a whole game day sends the player back to day 1 and keeps what is pending`() {
        val c = player(); val k = cfg(streak = true)
        for (d in 1..3) CalendarEngine.claim(c, k, day(d), 0L, alive(1, 2, 3, 4, 5))
        c.journal.prizes.values.forEach { it.state = Prize.State.DELIVERED }
        c.journal.prizes.values.first().state = Prize.State.PENDING
        val v = CalendarEngine.view(c, k, day(5), alive(1, 2, 3, 4, 5))
        assertTrue(v.streakLost()); assertEquals(0, v.streak()); assertTrue(v.slots().none { it.state() == SlotState.CLAIMED })
        val r = CalendarEngine.claim(c, k, day(5), 0L, alive(1, 2, 3, 4, 5))
        assertEquals(1, r.day()); assertTrue(r.streakLost()); assertEquals(1, c.streak); assertEquals(2, c.cycle)
        assertEquals(2, c.journal.prizes.values.count { it.state == Prize.State.PENDING }, "the old pending one survives next to the new prize")
        assertEquals(4, c.journal.prizes.size)
    }

    @Test fun `with the streak off a missed day changes nothing`() {
        val c = player(); val k = cfg(streak = false)
        CalendarEngine.claim(c, k, day(1), 0L, alive(1, 2, 3))
        assertEquals(2, CalendarEngine.claim(c, k, day(4), 0L, alive(1, 2, 3, 4)).day())
    }

    @Test fun `claiming every day keeps the streak and counts it`() {
        val c = player(); val k = cfg(streak = true)
        for (d in 1..5) assertEquals(d, CalendarEngine.claim(c, k, day(d), 0L, alive(1, 2, 3, 4, 5)).day())
        assertEquals(5, c.streak)
    }

    @Test fun `a day the server was off breaks nobody's streak`() {
        val c = player(); val k = cfg(streak = true)
        CalendarEngine.claim(c, k, day(1), 0L, alive(1, 3))
        /* Day 2 has no server tick: the player did not miss it. */
        assertEquals(2, CalendarEngine.claim(c, k, day(3), 0L, alive(1, 3)).day())
        /* Day 4 was alive and missed. */
        assertEquals(1, CalendarEngine.claim(c, k, day(6), 0L, alive(1, 3, 4, 6)).day())
    }

    @Test fun `a gap longer than the remembered days breaks the streak`() {
        val c = player(); val k = cfg(streak = true)
        CalendarEngine.claim(c, k, day(1), 0L, none)
        assertEquals(1, CalendarEngine.claim(c, k, day(100), 0L, none).day())
    }

    @Test fun `the day boundary at the reset hour decides the miss`() {
        val rules = PaseRules.defaults()
        val reset = java.time.LocalDate.of(2026, 3, 10).atTime(rules.resetTime()).atZone(rules.zone()).toInstant()
        val last = CalendarEngine.dayOf(rules, reset.minusSeconds(1)); val next = CalendarEngine.dayOf(rules, reset)
        val c = player(); val k = cfg(streak = true)
        CalendarEngine.claim(c, k, last, 0L, setOf(last, next))
        /* The very next game day is not a miss, even one second after the reset. */
        assertFalse(CalendarEngine.broken(c, k, next, setOf(last, next)))
        val after = java.time.LocalDate.parse(next).plusDays(1).toString()
        assertTrue(CalendarEngine.broken(c, k, after, setOf(last, next, after)))
    }

    @Test fun `finishing 28 with restart starts cycle 2 on the next day and the streak goes on`() {
        val c = player(); val k = cfg(28, streak = true); val a = (1..40).toSet().map { day(it) }.toSet()
        for (d in 1..28) assertEquals(d, CalendarEngine.claim(c, k, day(d), 0L, a).day())
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(28), 0L, a).status(), "never two prizes on the day 28 closes a cycle")
        val r = CalendarEngine.claim(c, k, day(29), 0L, a)
        assertEquals(1, r.day()); assertEquals(2, c.cycle); assertEquals(29, c.streak); assertFalse(r.streakLost())
        assertNotEquals(r.added().single().seasonId, "calendario-1")
    }

    @Test fun `finishing with hold stays on the last day and gives nothing more`() {
        val c = player(); val k = cfg(7, hold = true)
        for (d in 1..7) CalendarEngine.claim(c, k, day(d), 0L, none)
        c.journal.prizes.values.forEach { it.state = Prize.State.DELIVERED }
        val n = c.journal.prizes.size
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(7), 0L, none).status())
        assertEquals(Status.COMPLETED, CalendarEngine.claim(c, k, day(8), 0L, none).status())
        assertEquals(n, c.journal.prizes.size)
        val v = CalendarEngine.view(c, k, day(8), none)
        assertTrue(v.completed()); assertFalse(v.canClaim()); assertTrue(v.slots().all { it.state() == SlotState.CLAIMED })
        CalendarEngine.reset(c)
        assertEquals(1, CalendarEngine.claim(c, k, day(8), 0L, none).day())
    }

    @Test fun `the admin can restore a streak with poner`() {
        val c = player(); val k = cfg(streak = true)
        CalendarEngine.claim(c, k, day(1), 0L, alive(1, 2, 3))
        CalendarEngine.setDay(c, 10)
        assertEquals(9, c.streak)
        assertEquals(10, CalendarEngine.claim(c, k, day(3), 0L, alive(1, 2, 3)).day())
    }

    @Test fun `the main prize of a day goes first (big or pokemon, else the first)`() {
        val a = PaseReward.item("minecraft:bread", 1, null).withId("base")
        val b = PaseReward.coins("avecoins:goldcoin", 2).withId("big")
        val c = PaseReward.item("minecraft:stone", 1, null).withId("x")
        assertEquals(listOf(b, a), CalendarEngine.mainFirst(listOf(a, b)))
        assertEquals(listOf(a, c), CalendarEngine.mainFirst(listOf(a, c)))
        assertEquals("pokemon", CalendarEngine.mainFirst(listOf(a, c, PaseReward.item("minecraft:dirt", 1, null).withId("pokemon")))[0].id())
        val k = CalendarConfig(true, 28, setOf(7), 0, false, false, CalendarConfig.wrap(mapOf(7 to listOf(a, b))))
        assertEquals("big", CalendarEngine.view(player(), k, day(1), none).slots()[6].rewards()[0].id())
    }

    @Test fun `a claim dated in the future after a clock change cannot be repeated`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(10), 0L, none)
        assertEquals(Status.ALREADY, CalendarEngine.claim(c, k, day(5), 0L, none).status())
        assertEquals(1, c.claimed)
        assertEquals(2, CalendarEngine.claim(c, k, day(11), 0L, none).day())
    }

    @Test fun `a finished calendar that holds stays finished even with the streak on and days missed`() {
        val c = player(); val k = cfg(7, streak = true, hold = true); val a = (1..40).map { day(it) }.toSet()
        for (d in 1..7) CalendarEngine.claim(c, k, day(d), 0L, a)
        val cycle = c.cycle
        assertEquals(Status.COMPLETED, CalendarEngine.claim(c, k, day(20), 0L, a).status())
        assertEquals(cycle, c.cycle); assertEquals(7, c.claimed)
        assertTrue(CalendarEngine.view(c, k, day(20), a).completed())
    }

    @Test fun `the view treats a claim dated in the future as already claimed today`() {
        val c = player(); val k = cfg()
        CalendarEngine.claim(c, k, day(10), 0L, none)
        val v = CalendarEngine.view(c, k, day(5), none)
        assertTrue(v.claimedToday()); assertFalse(v.canClaim()); assertEquals(SlotState.NEXT, v.slots()[1].state())
    }

    @Test fun `a finished cycle with a claim dated in the future does not start a new cycle in the view`() {
        val c = player(); val k = cfg(7)
        for (d in 10..16) CalendarEngine.claim(c, k, day(d), 0L, none)
        val v = CalendarEngine.view(c, k, day(5), none)
        assertEquals(1, v.cycle()); assertEquals(7, v.claimed())
    }
}
