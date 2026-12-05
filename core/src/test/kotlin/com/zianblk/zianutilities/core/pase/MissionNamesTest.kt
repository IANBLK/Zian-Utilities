package com.zianblk.zianutilities.core.pase

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MissionNamesTest {
    @Test fun anEmptyOrAutomaticNameFollowsTheKind() {
        val auto = listOf("Recorre 500 bloques", "Recorrer bloques")
        assertTrue(MissionNames.automatic("", auto))
        assertTrue(MissionNames.automatic("   ", auto))
        assertTrue(MissionNames.automatic(null, auto))
        assertTrue(MissionNames.automatic("recorre 500 bloques ", auto))
        assertFalse(MissionNames.automatic("Exploracion", auto), "a name the admin wrote stays and is warned about")
    }

    @Test fun defaultTargetsAreSensible() {
        assertEquals(1000, MissionNames.defaultTarget(MissionType.TRAVEL))
        assertEquals(3, MissionNames.defaultTarget(MissionType.EXPLORE))
        assertEquals(10, MissionNames.defaultTarget(MissionType.BREAK_BLOCKS))
    }
}
