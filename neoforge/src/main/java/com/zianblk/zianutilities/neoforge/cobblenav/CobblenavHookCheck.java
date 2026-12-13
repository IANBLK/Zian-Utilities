package com.zianblk.zianutilities.neoforge.cobblenav;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** Warns at server start when Cobblenav is installed but the optional generation-filter mixin did not apply. */
public final class CobblenavHookCheck {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("ZianUtilities");
    static final String TARGET = "com.metacontent.cobblenav.spawndata.SpawnDataHelper";
    /** require=0 keeps the marker even if no injection matched, so an untested version is reported by number too. */
    static final String TESTED_VERSION = "2.4.2";

    private CobblenavHookCheck() {}

    /** True when the target class carries the marker interface the mixin adds. */
    static boolean applied(Class<?> target) {
        return ZianCobblenavHooked.class.isAssignableFrom(target);
    }

    static boolean tested(String version) {
        return TESTED_VERSION.equals(version);
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            try {
                if (!ModList.get().isLoaded("cobblenav")) {
                    return;
                }
                if (!applied(Class.forName(TARGET, false, CobblenavHookCheck.class.getClassLoader()))) {
                    LOGGER.warn("Zian Utilities: the generation filter for Cobblenav was not applied; unsupported Cobblenav version (tested with 2.4.2). Its lists show every generation.");
                    return;
                }
                String version = ModList.get().getModContainerById("cobblenav")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
                if (!tested(version)) {
                    LOGGER.warn("Zian Utilities: Cobblenav {} is not the tested version ({}); check that its lists only show the active generation.", version, TESTED_VERSION);
                }
            } catch (Throwable t) {
                LOGGER.warn("Zian Utilities: could not check the Cobblenav generation filter", t);
            }
        });
    }
}
