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
    void warnsOnUntestedVersion() {
        assertTrue(CobblenavHookCheck.tested("2.4.2"));
        assertFalse(CobblenavHookCheck.tested("2.5.0"));
        assertFalse(CobblenavHookCheck.tested("?"));
    }
}
