package com.zianblk.zianutilities.core.pase

import com.zianblk.zianutilities.core.pase.PaseReward.Legendary
import com.zianblk.zianutilities.core.pase.PaseReward.PokemonSpec
import com.zianblk.zianutilities.core.pase.PokemonPicker.Candidate
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.SplittableRandom

class PokemonPickerTest {
    private val all = listOf(Candidate("cobblemon:pikachu", false), Candidate("cobblemon:mewtwo", true), Candidate("cobblemon:eevee", false), Candidate("cobblemon:mew", true))

    private fun spec(legendary: Legendary = Legendary.ANY, ivMin: Int = 0, ivMax: Int = 31, perfect: Int = 0, ivs: Int = -1) =
        PokemonSpec(null, listOf(), legendary, 20, ivs, perfect, false, false, false, false, ivMin, ivMax)

    @Test fun legendaryFilterAnyOnlyNone() {
        assertEquals(4, PokemonPicker.candidates(all, spec(), null).size)
        assertEquals(listOf("cobblemon:mew", "cobblemon:mewtwo"), PokemonPicker.candidates(all, spec(Legendary.ONLY), null))
        assertEquals(listOf("cobblemon:eevee", "cobblemon:pikachu"), PokemonPicker.candidates(all, spec(Legendary.NONE), null))
    }

    @Test fun theGenerationFilterCombinesWithTheLegendaryOne() {
        val denied = { id: String -> id == "cobblemon:mew" || id == "cobblemon:mewtwo" }
        assertTrue(PokemonPicker.candidates(all, spec(Legendary.ONLY), denied).isEmpty(), "only legendaries and all of them denied: nothing left")
        assertEquals(listOf("cobblemon:eevee", "cobblemon:pikachu"), PokemonPicker.candidates(all, spec(), denied))
    }

    @Test fun theSameSeedGivesTheSameSpecies() {
        val list = PokemonPicker.candidates(all, spec(), null)
        assertEquals(PokemonPicker.pick(list, 42), PokemonPicker.pick(list, 42))
        assertTrue(list.contains(PokemonPicker.pick(list, 7)))
    }

    @Test fun ivRangeStaysInsideTheRangeAndFixedValuesPass() {
        val random = SplittableRandom(1)
        repeat(500) { assertTrue(PokemonPicker.iv(random, 20, 25) in 20..25) }
        assertEquals(31, PokemonPicker.iv(random, 31, 31))
        assertEquals(0, PokemonPicker.iv(random, 0, 0))
    }

    @Test fun ivRangeRulesAreValidated() {
        assertThrows(PaseDataException::class.java) { spec(ivMin = 20, ivMax = 10) }
        assertThrows(PaseDataException::class.java) { spec(ivMin = -1) }
        assertThrows(PaseDataException::class.java) { spec(ivMax = 32) }
        assertThrows(PaseDataException::class.java) { spec(ivMax = 30, perfect = 2) }
        assertThrows(PaseDataException::class.java) { spec(ivMin = 5, ivs = 10) }
        assertDoesNotThrow { spec(ivMin = 20, ivMax = 31, perfect = 3) }
        assertTrue(spec(ivMin = 1).hasIvRange())
        assertFalse(spec().hasIvRange())
    }

    @Test fun noActiveGenerationLeavesNoSpeciesAndShinyAlphaAndIvsDoNotChangeTheList() {
        assertTrue(PokemonPicker.candidates(all, spec(), { true }).isEmpty(), "every generation closed: nothing to give, the prize waits")
        val plain = PokemonPicker.candidates(all, spec(), null)
        val special = PokemonSpec(null, listOf(), Legendary.ANY, 20, -1, 3, true, true, false, false, 10, 31)
        assertEquals(plain, PokemonPicker.candidates(all, special, null), "shiny, alpha and IVs only shape the Pokemon, not which species can come out")
    }

    @Test fun aPoolOfClosedGenerationsOnlyKeepsTheOpenOnes() {
        val pool = listOf(Candidate("cobblemon:bulbasaur", false), Candidate("cobblemon:chikorita", false))
        assertEquals(listOf("cobblemon:chikorita"), PokemonPicker.candidates(pool, spec(), { it == "cobblemon:bulbasaur" }))
    }
}
