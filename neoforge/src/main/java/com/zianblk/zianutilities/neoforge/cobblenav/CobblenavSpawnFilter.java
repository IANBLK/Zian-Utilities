package com.zianblk.zianutilities.neoforge.cobblenav;

import com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import com.zianblk.zianutilities.neoforge.generation.GenerationPreselectionFilter;
import com.zianblk.zianutilities.neoforge.generation.NeoForgeGenerationStateStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Removes disabled-generation Pokemon from the spawn probabilities Cobblenav shows. Percentages are left as they come. */
public final class CobblenavSpawnFilter {
    private static final Logger LOGGER = LoggerFactory.getLogger("ZianUtilities");
    private static final AtomicBoolean WARNED = new AtomicBoolean(false);

    private CobblenavSpawnFilter() {}

    /** Fail-open: if the generation state cannot be read the list is returned untouched, so Cobblenav never breaks. */
    public static Map<SpawnDetail, Float> apply(Map<SpawnDetail, Float> probabilities) {
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return probabilities;
            }
            var state = new NeoForgeGenerationStateStore(server).load();
            return filter(probabilities, species -> GenerationPreselectionFilter.isSpeciesAllowed(state, species));
        } catch (Throwable t) {
            if (WARNED.compareAndSet(false, true)) {
                LOGGER.warn("Zian Utilities: could not apply the generation filter to Cobblenav; showing its list unfiltered", t);
            }
            return probabilities;
        }
    }

    /** Returns a new map without the entries whose species (or any herd member) is denied; other detail types pass. */
    static Map<SpawnDetail, Float> filter(Map<SpawnDetail, Float> probabilities, Predicate<String> allowed) {
        Map<SpawnDetail, Float> out = new LinkedHashMap<>();
        for (Map.Entry<SpawnDetail, Float> entry : probabilities.entrySet()) {
            if (isShown(entry.getKey(), allowed)) {
                out.put(entry.getKey(), entry.getValue());
            }
        }
        return out;
    }

    private static boolean isShown(SpawnDetail detail, Predicate<String> allowed) {
        if (detail instanceof PokemonSpawnDetail single) {
            return allowedSpecies(single.getPokemon().getSpecies(), allowed);
        }
        if (detail instanceof PokemonHerdSpawnDetail herd) {
            return herd.getHerdablePokemon().stream()
                .allMatch(member -> allowedSpecies(member.getPokemon().getSpecies(), allowed));
        }
        return true;
    }

    private static boolean allowedSpecies(String species, Predicate<String> allowed) {
        return species != null && !species.isBlank() && allowed.test(species);
    }
}
