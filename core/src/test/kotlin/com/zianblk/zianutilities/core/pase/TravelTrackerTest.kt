package com.zianblk.zianutilities.core.pase

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class TravelTrackerTest {
    private val a = UUID.randomUUID()
    private val ow = "minecraft:overworld"

    private fun f(t: TravelTracker, dim: String, x: Double, z: Double, counts: Boolean, now: Long = 0, yaw: Float = 0f) = t.feed(a, dim, x, z, yaw, 0f, now, counts)

    @Test fun walkingCountsWholeBlocksAndKeepsTheFractions() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        repeat(10) { i -> f(t, ow, 0.0, (i + 1) * 0.25, true) }
        assertEquals(2, t.take(a))
        repeat(2) { i -> f(t, ow, 0.0, 2.5 + (i + 1) * 0.25, true) }
        assertEquals(1, t.take(a))
        assertEquals(0, t.take(a))
    }

    @Test fun onlyTheHorizontalDistanceCounts() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        f(t, ow, 0.0, 0.0, true)
        assertEquals(0, t.take(a))
    }

    @Test fun aJumpOfMoreThanTenBlocksInOneTickIsATeleport() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        f(t, ow, 500.0, 0.0, true)
        assertEquals(0, t.take(a))
        f(t, ow, 503.0, 0.0, true)
        assertEquals(3, t.take(a))
    }

    @Test fun elytraSpeedStillCounts() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        repeat(20) { i -> f(t, ow, (i + 1) * 3.0, 0.0, true) }
        assertEquals(60, t.take(a))
    }

    @Test fun afkOrAVehicleAddsNothingButMovesThePosition() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        f(t, ow, 5.0, 0.0, false)
        assertEquals(0, t.take(a))
        f(t, ow, 6.0, 0.0, true)
        assertEquals(1, t.take(a))
    }

    @Test fun aChangeOfDimensionStartsOver() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        f(t, "minecraft:the_nether", 8.0, 8.0, true)
        assertEquals(0, t.take(a))
        f(t, "minecraft:the_nether", 8.0, 9.0, true)
        assertEquals(1, t.take(a))
    }


    @Test fun aPlayerCarriedByWaterOrLavaGainsNothing() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true)
        repeat(10) { i -> f(t, ow, (i + 1) * 1.0, 0.0, false) }
        assertEquals(0, t.take(a), "the caller passes counts=false while the player is in water or lava")
        f(t, ow, 11.0, 0.0, true)
        assertEquals(1, t.take(a))
    }

    @Test fun withoutTurningTheCameraFor30SecondsNothingCounts() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true, now = 0)
        f(t, ow, 5.0, 0.0, true, now = 20_000)
        assertEquals(5, t.take(a), "still inside the 30 s window")
        f(t, ow, 10.0, 0.0, true, now = 31_000)
        assertEquals(0, t.take(a), "pushed along for more than 30 s without turning")
        f(t, ow, 14.0, 0.0, true, now = 32_000, yaw = 40f)
        assertEquals(4, t.take(a), "turning the camera counts again")
    }

    @Test fun aSmallWobbleOfTheCameraIsNotATurn() {
        val t = TravelTracker()
        f(t, ow, 0.0, 0.0, true, now = 0)
        f(t, ow, 3.0, 0.0, true, now = 40_000, yaw = 1f)
        assertEquals(0, t.take(a))
    }

    @Test fun travelIsAMissionKindThatTakesNoFilterAndIsFoundByItsKey() {
        assertEquals(MissionType.TRAVEL, MissionType.ofKey("travel"))
        assertFalse(MissionType.TRAVEL.takesFilter())
        assertThrows(IllegalArgumentException::class.java) { MissionDef("t", MissionType.TRAVEL, listOf("minecraft:stone"), 10, 100, 10, MissionDef.OVERWORLD, "") }
    }
}
