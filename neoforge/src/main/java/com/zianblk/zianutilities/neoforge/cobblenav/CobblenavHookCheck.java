package com.zianblk.zianutilities.neoforge.cobblenav;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Warns at server start when Cobblenav is installed but the optional generation-filter mixin did not apply; checks structure, never a version number. */
public final class CobblenavHookCheck {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("ZianUtilities");
    static final String TARGET = "com.metacontent.cobblenav.spawndata.SpawnDataHelper";
    /** Methods the mixin hooks (name, parameter types) plus the Cobblemon call it wraps. */
    static final java.util.Map<String, java.util.List<String>> HOOKED = java.util.Map.of(
        "checkPlayerSpawns", java.util.List.of("net.minecraft.server.level.ServerPlayer", "java.lang.String"),
        "checkFishingSpawns", java.util.List.of("net.minecraft.server.level.ServerPlayer"),
        "checkFixedAreaSpawns", java.util.List.of("net.minecraft.core.BlockPos", "net.minecraft.server.level.ServerPlayer", "java.lang.String"));

    private CobblenavHookCheck() {}

    /** True when the target class carries the marker interface the mixin adds. */
    static boolean applied(Class<?> target) {
        return ZianCobblenavHooked.class.isAssignableFrom(target);
    }

    /** What does not fit: "mixin" if the marker is missing, each hooked method absent (name and parameters), and the wrapped Cobblemon call. */
    static java.util.List<String> missing(Class<?> target) {
        var out = new java.util.ArrayList<String>();
        if (!applied(target)) {
            out.add("mixin");
        }
        for (var h : new java.util.TreeMap<>(HOOKED).entrySet()) {
            boolean found = false;
            for (var m : target.getDeclaredMethods()) {
                var types = java.util.Arrays.stream(m.getParameterTypes()).map(Class::getName).toList();
                if (m.getName().equals(h.getKey()) && types.equals(h.getValue())) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                out.add(h.getKey() + h.getValue());
            }
        }
        try {
            com.cobblemon.mod.common.api.spawning.selection.SpawningSelector.class.getMethod("getProbabilities",
                com.cobblemon.mod.common.api.spawning.spawner.Spawner.class, String.class, java.util.List.class);
        } catch (NoSuchMethodException | LinkageError e) {
            out.add("SpawningSelector.getProbabilities");
        }
        return out;
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try {
                if (!ModList.get().isLoaded("cobblenav")) {
                    return;
                }
                var missing = missing(Class.forName(TARGET, false, CobblenavHookCheck.class.getClassLoader()));
                String version = ModList.get().getModContainerById("cobblenav")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
                if (missing.isEmpty()) {
                    LOGGER.info("Zian Utilities: generation filter active in Cobblenav {}", version);
                } else {
                    LOGGER.warn("Zian Utilities: the generation filter for Cobblenav {} was not applied; its lists show every generation. Missing: {}", version, missing);
                }
            } catch (Throwable t) {
                LOGGER.warn("Zian Utilities: could not check the Cobblenav generation filter", t);
            }
        });
    }
}
