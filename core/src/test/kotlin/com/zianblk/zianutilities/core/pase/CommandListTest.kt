package com.zianblk.zianutilities.core.pase

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CommandListTest {
    private val list = listOf("give {player} minecraft:diamond 5")

    @Test fun onlyAnOp4CanAddOrRemove() {
        assertEquals(CommandList.ERR_OP4, CommandList.checkAdd(list, "say hola", false)!!.key())
        assertEquals(CommandList.ERR_OP4, CommandList.checkRemove(list, list[0], false, 0)!!.key())
        assertNull(CommandList.checkAdd(list, "say hola", true))
        assertNull(CommandList.checkRemove(list, list[0], true, 0))
    }

    @Test fun theSlashAndTheSpacesAreDroppedAndBadCommandsAreRefused() {
        assertEquals("xp add {player} 5 levels", CommandList.normalize("  /xp add {player} 5 levels "))
        assertEquals(CommandList.ERR_BAD, CommandList.checkAdd(list, "   ", true)!!.key())
        assertEquals(CommandList.ERR_BAD, CommandList.checkAdd(list, "say a\nsay b", true)!!.key())
        assertEquals(CommandList.ERR_BAD, CommandList.checkAdd(list, "x".repeat(257), true)!!.key())
        assertNull(CommandList.checkAdd(list, "x".repeat(256), true))
    }

    @Test fun aDuplicateAndAFullListAreRefused() {
        assertEquals(CommandList.ERR_DUP, CommandList.checkAdd(list, "/give {player} minecraft:diamond 5", true)!!.key())
        val full = (1..CommandList.MAX).map { "say $it" }
        assertEquals(CommandList.ERR_FULL, CommandList.checkAdd(full, "say nuevo", true)!!.key())
    }

    @Test fun aCommandARewardUsesCannotBeRemoved() {
        assertEquals(CommandList.ERR_USED, CommandList.checkRemove(list, list[0], true, 2)!!.key())
        assertEquals(CommandList.ERR_MISSING, CommandList.checkRemove(list, "say no", true, 0)!!.key())
    }
}
