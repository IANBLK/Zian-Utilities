package com.zianblk.zianutilities.core.pase

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class TravelTrackerTest {
    private val a = UUID.randomUUID()
    private val ow = "minecraft:overworld"

    @Test fun walkingCountsWholeBlocksAndKeepsTheFractions() {
        val t = TravelTracker()
        t.feed(a, ow, 0.0, 0.0, true)
        repeat(10) { i -> t.feed(a, ow, 0.0, (i + 1) * 0.25, true) }
        assertEquals(2, t.take(a))
        repeat(2) { i -> t.feed(a, ow, 0.0, 2.5 + (i + 1) * 0.25, true) }
        assertEquals(1, t.take(a))
        assertEquals(0, t.take(a))
    }

    @Test fun onlyTheHorizontalDistanceCounts() {
        val t = TravelTracker()
        t.feed(a, ow, 0.0, 0.0, true)
        t.feed(a, ow, 0.0, 0.0, true)
        assertEquals(0, t.take(a))
    }

    @Test fun aJumpOfMoreThanTenBlocksInOneTickIsATeleport() {
        val t = TravelTracker()
        t.feed(a, ow, 0.0, 0.0, true)
        t.feed(a, ow, 500.0, 0.0, true)
        assertEquals(0, t.take(a))
        t.feed(a, ow, 503.0, 0.0, true)
        assertEquals(3, t.take(a))
    }

    @Test fun elytraSpeedStillCounts() {
        val t = TravelTracker()
        t.feed(a, ow, 0.0, 0.0, true)
        repeat(20) { i -> t.feed(a, ow, (i + 1) * 3.0, 0.0, true) }
        assertEquals(60, t.take(a))
    }

    @Test fun afkOrAVehicleAddsNothingButMovesThePosition() {
        val t = TravelTracker()
        t.feed(a, ow, 0.0, 0.0, true)
        t.feed(a, ow, 5.0, 0.0, false)
        assertEquals(0, t.take(a))
        t.feed(a, ow, 6.0, 0.0, true)
        assertEquals(1, t.take(a))
    }

    @Test fun aChangeOfDimensionStartsOver() {
        val t = TravelTracker()
        t.feed(a, ow, 0.0, 0.0, true)
        t.feed(a, "minecraft:the_nether", 8.0, 8.0, true)
        assertEquals(0, t.take(a))
        t.feed(a, "minecraft:the_nether", 8.0, 9.0, true)
        assertEquals(1, t.take(a))
    }

    @Test fun travelIsAMissionKindThatTakesNoFilterAndIsFoundByItsKey() {
        assertEquals(MissionType.TRAVEL, MissionType.ofKey("travel"))
        assertFalse(MissionType.TRAVEL.takesFilter())
        assertThrows(IllegalArgumentException::class.java) { MissionDef("t", MissionType.TRAVEL, listOf("minecraft:stone"), 10, 100, 10, MissionDef.OVERWORLD, "") }
    }
}
