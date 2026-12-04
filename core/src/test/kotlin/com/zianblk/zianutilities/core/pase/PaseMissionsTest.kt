package com.zianblk.zianutilities.core.pase

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID

class PaseMissionsTest {
    private val madrid = ZoneId.of("Europe/Madrid")
    private val a = UUID.randomUUID()
    private val mine = MissionType.BREAK_BLOCKS
    private val give = MissionType.DELIVER_ITEMS

    private class Fake(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now
    }

    private class Mem : PaseEngine.Store {
        val map = HashMap<UUID, PlayerPase>()
        override fun get(id: UUID): PlayerPase = map.computeIfAbsent(id) { PlayerPase(it) }
    }

    private fun at(text: String): Instant = ZonedDateTime.parse("$text[Europe/Madrid]").toInstant()
    private val noon = at("2026-12-02T10:00:00+01:00")

    private fun rules(pool: List<MissionDef>, perDay: Int, open: List<String> = listOf(MissionDef.OVERWORLD), missionCap: Int = 1400): PaseRules {
        val d = PaseRules.defaults()
        return PaseRules(d.levels(), d.xpPerLevel(), d.dailyCap(), d.boostCap(), d.boostFactor(), d.boostDays(), d.extraLevelXp(), 100, d.resetTime(), madrid, 2, false,
            mapOf("mission" to missionCap), perDay, pool, open)
    }

    private fun engine(r: PaseRules, c: Fake = Fake(noon), mem: Mem = Mem()): PaseEngine {
        val s = at("2026-12-01T00:00:00+01:00")
        return PaseEngine(r, SeasonBook(Season("temporada-2", s, s.plus(Duration.ofDays(60))), null), mem, c)
    }

    private val saved = PrizeClaimer.Saver { }
    private val broken = PrizeClaimer.Saver { throw IOException("disco lleno") }

    @Test fun `the draw is deterministic, ignores the order of the pool and never repeats an id`() {
        val pool = PaseRules.defaultPool().filter { it.dimension() == MissionDef.OVERWORLD }
        val r1 = rules(pool, 4); val r2 = rules(pool.reversed(), 4)
        val day = LocalDate.of(2026, 12, 2)
        for (i in 0L..40L) {
            val x = MissionBoard.forDay(day.plusDays(i), r1)
            assertEquals(x, MissionBoard.forDay(day.plusDays(i), r2))
            assertEquals(4, x.map { it.id() }.toSet().size)
        }
        assertTrue((0L..40L).map { MissionBoard.forDay(day.plusDays(it), r1).map { m -> m.id() } }.toSet().size > 10)
    }

    @Test fun `different types come first while there are enough of them`() {
        val pool = PaseRules.defaultPool().filter { it.dimension() == MissionDef.OVERWORLD }
        for (i in 0L..60L) {
            val types = MissionBoard.forDay(LocalDate.of(2026, 12, 2).plusDays(i), rules(pool, 6)).map { it.type() }
            assertEquals(6, types.toSet().size)
        }
    }

    @Test fun `the draw follows the weights and a weight of zero never comes out`() {
        val pool = listOf(MissionDef.of("heavy", mine, 5, 100, 90), MissionDef.of("light", mine, 5, 100, 10), MissionDef.of("zero", mine, 5, 100, 0))
        val r = rules(pool, 1)
        val counts = HashMap<String, Int>()
        for (i in 0L..999L) MissionBoard.forDay(LocalDate.of(2026, 1, 1).plusDays(i), r).forEach { counts.merge(it.id(), 1) { x, y -> x + y } }
        assertNull(counts["zero"])
        assertTrue(counts["heavy"]!! in 800..960, counts.toString())
        assertTrue(MissionBoard.forDay(LocalDate.of(2026, 12, 2), rules(pool, 5)).none { it.id() == "zero" })
    }

    @Test fun `a mission of a closed dimension never comes out and does once it is open`() {
        val pool = listOf(MissionDef.of("iron", mine, 5, 100, 10), MissionDef.inDim(PaseRules.NETHER, "quartz", mine, 5, 100, 10), MissionDef.inDim("the_end", "pearls", give, 5, 100, 10))
        assertEquals("minecraft:the_end", pool[2].dimension())
        for (i in 0L..30L) assertEquals(listOf("iron"), MissionBoard.forDay(LocalDate.of(2026, 12, 2).plusDays(i), rules(pool, 3)).map { it.id() })
        val open = rules(pool, 3, listOf(MissionDef.OVERWORLD, PaseRules.NETHER))
        assertEquals(setOf("iron", "quartz"), MissionBoard.forDay(LocalDate.of(2026, 12, 2), open).map { it.id() }.toSet())
    }

    @Test fun `the definition rejects bad numbers, unknown kinds and bad filters`() {
        assertThrows(IllegalArgumentException::class.java) { MissionDef.of("x", mine, 0, 10, 10) }
        assertThrows(IllegalArgumentException::class.java) { MissionDef.of("x", mine, 1, -1, 10) }
        assertThrows(IllegalArgumentException::class.java) { MissionDef.of("x", mine, 1, 10, -1) }
        assertThrows(IllegalArgumentException::class.java) { MissionDef("x", null, listOf(), 1, 1, 1, "", "") }
        assertThrows(IllegalArgumentException::class.java) { MissionDef.of("x", mine, 1, 10, 1, "Minecraft:Stone") }
        assertThrows(IllegalArgumentException::class.java) { MissionDef.of("x", mine, 1, 10, 1, "# ") }
        assertThrows(IllegalArgumentException::class.java) { MissionDef.of("x", MissionType.TRADE, 1, 10, 1, "minecraft:stone") }
        assertThrows(IllegalArgumentException::class.java) { MissionDef.inDim("Mars Base", "x", mine, 1, 10, 1) }
        assertEquals(listOf("#minecraft:iron_ores"), MissionDef.of("x", mine, 1, 10, 1, "#minecraft:iron_ores").filter())
        assertThrows(IllegalArgumentException::class.java) { rules(listOf(MissionDef.of("x", mine, 1, 1, 1), MissionDef.of("x", give, 1, 1, 1)), 1) }
    }

    @Test fun `only missions that match the filter move`() {
        val pool = listOf(MissionDef.of("iron", mine, 3, 100, 10, "#minecraft:iron_ores"), MissionDef.of("coal", mine, 3, 100, 10, "#minecraft:coal_ores"))
        val e = engine(rules(pool, 2))
        val r = e.progressAll(a, mine, 1, null) { it.filter().contains("#minecraft:iron_ores") }
        assertEquals(listOf("iron"), r.map { it.def().id() })
        assertEquals(1, e.view(a).missions().first { it.def().id() == "iron" }.progress())
        assertEquals(0, e.view(a).missions().first { it.def().id() == "coal" }.progress())
    }

    @Test fun `silk touch, placed and saturated blocks do not count for mining`() {
        assertTrue(AntiFarm.blockCounts(false, false, false))
        assertFalse(AntiFarm.blockCounts(false, false, true))
        assertFalse(AntiFarm.blockCounts(true, false, false))
        assertFalse(AntiFarm.blockCounts(false, true, false))
    }

    @Test fun `progress made today survives a reload that changes the draw`() {
        val mem = Mem(); val c = Fake(noon)
        val pool = (1..9).map { MissionDef.of("m$it", mine, 10, 100, 10) }
        val e1 = engine(rules(pool, 1), c, mem)
        val first = e1.view(a).missions().single().def().id()
        e1.progress(a, mine, 4, null)
        val others = pool.filter { it.id() != first }.map { it.withWeight(1000) }
        val e2 = engine(rules(others + pool.first { it.id() == first }.withWeight(1), 1), c, mem)
        val line = e2.view(a).missions().first { it.def().id() == first }
        assertEquals(4, line.progress())
        assertEquals(1, e2.progressAll(a, mine, 1, null) { true }.count { it.def().id() == first })
    }

    @Test fun `a partial delivery takes only what is there and what is missing`() {
        val e = engine(rules(listOf(MissionDef.of("redstone", give, 128, 350, 10, "minecraft:redstone")), 1))
        var d = e.deliver(a, "redstone", 50, saved)
        assertEquals(PaseEngine.DeliverStatus.DELIVERED, d.status()); assertEquals(50, d.taken()); assertFalse(d.result().completed())
        d = e.deliver(a, "redstone", 500, saved)
        assertEquals(78, d.taken()); assertTrue(d.result().completed()); assertEquals(350L, d.result().grant().applied())
        assertEquals(PaseEngine.DeliverStatus.NOT_OPEN, e.deliver(a, "redstone", 10, saved).status())
        assertEquals(PaseEngine.DeliverStatus.NOT_OPEN, e.deliver(a, "nope", 10, saved).status())
    }

    @Test fun `delivering with no items says so and takes nothing`() {
        val e = engine(rules(listOf(MissionDef.of("redstone", give, 128, 350, 10, "minecraft:redstone")), 1))
        val d = e.deliver(a, "redstone", 0, saved)
        assertEquals(PaseEngine.DeliverStatus.NOTHING, d.status()); assertEquals(0, d.taken())
    }

    @Test fun `a delivery that cannot be saved takes nothing and leaves no progress or XP`() {
        val e = engine(rules(listOf(MissionDef.of("redstone", give, 10, 350, 10, "minecraft:redstone")), 1))
        e.deliver(a, "redstone", 4, saved)
        val before = e.view(a)
        val d = e.deliver(a, "redstone", 6, broken)
        assertEquals(PaseEngine.DeliverStatus.SAVE_FAILED, d.status()); assertEquals(0, d.taken())
        val after = e.view(a)
        assertEquals(4, after.missions().single().progress()); assertFalse(after.missions().single().done())
        assertEquals(before.capLeft(), after.capLeft())
        assertEquals(PaseEngine.DeliverStatus.DELIVERED, e.deliver(a, "redstone", 6, saved).status())
    }

    @Test fun `a delivery is refused without taking items when the mission XP of the day is spent`() {
        val e = engine(rules(listOf(MissionDef.of("redstone", give, 10, 350, 10, "minecraft:redstone")), 1, missionCap = 1400))
        e.grant(a, "mission", 1400)
        val d = e.deliver(a, "redstone", 10, saved)
        assertEquals(PaseEngine.DeliverStatus.CAP, d.status()); assertEquals(0, d.taken())
    }

    @Test fun `missions pay no more than the daily mission cap`() {
        val pool = (1..4).map { MissionDef.of("m$it", MissionType.entries[it - 1], 1, 600, 10) }
        val e = engine(rules(pool, 4))
        var paid = 0L
        for (t in MissionType.entries.take(4)) e.progress(a, t, 1, null)?.let { paid += it.grant().applied() }
        assertEquals(1400L, paid)
    }
}
