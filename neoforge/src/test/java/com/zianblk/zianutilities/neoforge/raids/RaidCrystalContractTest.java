package com.zianblk.zianutilities.neoforge.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Every Raid Dens member the weekly crystal and the automatic duel start use is in the real jar (0.14.4); an empty loader reports them all. */
class RaidCrystalContractTest {
    private static java.net.URLClassLoader loader() throws Exception {
        return new java.net.URLClassLoader(new java.net.URL[] {java.nio.file.Path.of(System.getProperty("zian.raiddens.jar")).toUri().toURL(), java.nio.file.Path.of(System.getProperty("zian.geckolib.jar")).toUri().toURL()}, RaidCrystalContractTest.class.getClassLoader());
    }

    @Test void theRealJarHasEveryMember() throws Exception {
        assertEquals(List.of(), RaidDuelHookCheck.crystalMissing(loader()));
    }

    @Test void aServerWithoutRaidDensReportsEverything() {
        assertEquals(RaidDuelHookCheck.CRYSTAL_MEMBERS.size(), RaidDuelHookCheck.crystalMissing(RaidCrystalContractTest.class.getClassLoader()).size());
        assertFalse(RaidDuelHookCheck.CRYSTAL_MEMBERS.isEmpty());
    }
}
