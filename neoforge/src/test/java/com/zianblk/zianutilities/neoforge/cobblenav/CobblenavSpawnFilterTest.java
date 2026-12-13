package com.zianblk.zianutilities.neoforge.cobblenav;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class CobblenavSpawnFilterTest {
    private static final Predicate<String> GEN1 = s -> s.equals("pikachu") || s.equals("eevee");

    private static PokemonSpawnDetail single(String species) {
        PokemonSpawnDetail d = new PokemonSpawnDetail();
        PokemonProperties p = new PokemonProperties();
        p.setSpecies(species);
        d.setPokemon(p);
        return d;
    }

    private static PokemonHerdSpawnDetail.Herdable member(String species) {
        PokemonHerdSpawnDetail.Herdable h = new PokemonHerdSpawnDetail.Herdable();
        PokemonProperties p = new PokemonProperties();
        p.setSpecies(species);
        h.setPokemon(p);
        return h;
    }

    private static PokemonHerdSpawnDetail herd(String... species) {
        PokemonHerdSpawnDetail d = new PokemonHerdSpawnDetail();
        d.setHerdablePokemon(java.util.Arrays.stream(species).map(CobblenavSpawnFilterTest::member).toList());
        return d;
    }

    private static Map<SpawnDetail, Float> of(Object... pairs) {
        Map<SpawnDetail, Float> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((SpawnDetail) pairs[i], (Float) pairs[i + 1]);
        }
        return m;
    }

    @Test
    void keepsAllowedAndDropsDeniedSpeciesWithoutRescalingPercentages() {
        SpawnDetail ok = single("pikachu");
        SpawnDetail no = single("chikorita");
        Map<SpawnDetail, Float> out = CobblenavSpawnFilter.filter(of(ok, 30.0F, no, 70.0F), GEN1);
        assertEquals(1, out.size());
        assertEquals(30.0F, out.get(ok));
    }

    @Test
    void dropsBlankAndNullSpeciesWithoutAskingThePredicate() {
        Map<SpawnDetail, Float> out = CobblenavSpawnFilter.filter(of(single(null), 1.0F, single(" "), 1.0F), s -> true);
        assertTrue(out.isEmpty());
    }

    @Test
    void herdIsHiddenIfAnyMemberIsDeniedOrBlank() {
        Map<SpawnDetail, Float> out = CobblenavSpawnFilter.filter(
            of(herd("pikachu", "chikorita"), 5.0F, herd("pikachu", ""), 5.0F), GEN1);
        assertTrue(out.isEmpty());
    }

    @Test
    void herdIsKeptIfAllMembersAllowed() {
        SpawnDetail h = herd("pikachu", "eevee");
        assertEquals(Map.of(h, 5.0F), CobblenavSpawnFilter.filter(of(h, 5.0F), GEN1));
    }

    @Test
    void otherDetailTypesPassAndInputIsNotMutated() {
        SpawnDetail other = new SpawnDetail() {
            @Override public String getType() { return "other"; }
            @Override protected com.cobblemon.mod.common.api.spawning.detail.SpawnAction<?> createSpawnAction(
                com.cobblemon.mod.common.api.spawning.position.SpawnablePosition p, String b,
                com.cobblemon.mod.common.api.spawning.selection.SpawnSelectionData d) { return null; }
        };
        Map<SpawnDetail, Float> in = of(other, 2.0F, single("chikorita"), 3.0F);
        Map<SpawnDetail, Float> out = CobblenavSpawnFilter.filter(in, GEN1);
        assertEquals(Map.of(other, 2.0F), out);
        assertEquals(2, in.size());
        assertFalse(out == in);
    }

    @Test
    void withoutServerTheListIsReturnedUntouched() {
        Map<SpawnDetail, Float> in = new LinkedHashMap<>();
        in.put(single("mewtwo"), 1.0F);
        assertTrue(CobblenavSpawnFilter.apply(in) == in);
    }
}
