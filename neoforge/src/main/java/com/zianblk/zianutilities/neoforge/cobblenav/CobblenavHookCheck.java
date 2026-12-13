package com.zianblk.zianutilities.neoforge.cobblenav;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Warns at server start when Cobblenav is installed but the optional generation-filter mixin did not apply. */
public final class CobblenavHookCheck {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("ZianUtilities");
    static final String TARGET = "com.metacontent.cobblenav.spawndata.SpawnDataHelper";

    private CobblenavHookCheck() {}

    /** True when the target class carries the marker interface the mixin adds. */
    static boolean applied(Class<?> target) {
        return ZianCobblenavHooked.class.isAssignableFrom(target);
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try {
                if (!ModList.get().isLoaded("cobblenav")) {
                    return;
                }
                if (!applied(Class.forName(TARGET, false, CobblenavHookCheck.class.getClassLoader()))) {
                    LOGGER.warn("Zian Utilities: the generation filter for Cobblenav was not applied; unsupported Cobblenav version (tested with 2.4.2). Its lists show every generation.");
                }
            } catch (Throwable t) {
                LOGGER.warn("Zian Utilities: could not check the Cobblenav generation filter", t);
            }
        });
    }
}
