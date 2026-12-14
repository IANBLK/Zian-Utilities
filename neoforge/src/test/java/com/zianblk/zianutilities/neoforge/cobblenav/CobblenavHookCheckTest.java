package com.zianblk.zianutilities.neoforge.cobblenav;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CobblenavHookCheckTest {
    static class Hooked implements ZianCobblenavHooked {}

    @Test
    void detectsMarker() {
        assertTrue(CobblenavHookCheck.applied(Hooked.class));
        assertFalse(CobblenavHookCheck.applied(Object.class));
    }

    @Test
    void reportsEverythingMissingOnForeignClass() {
        var m = CobblenavHookCheck.missing(Object.class);
        assertTrue(m.contains("mixin"));
        assertTrue(m.stream().anyMatch(x -> x.startsWith("checkPlayerSpawns")));
        assertTrue(m.stream().anyMatch(x -> x.startsWith("checkFishingSpawns")));
        assertTrue(m.stream().anyMatch(x -> x.startsWith("checkFixedAreaSpawns")));
        assertFalse(m.contains("SpawningSelector.getProbabilities"));
    }

    @Test
    void noVersionComparisonRemains() {
        assertTrue(CobblenavHookCheck.missing(Hooked.class).stream().noneMatch(x -> x.equals("mixin")));
    }
}
