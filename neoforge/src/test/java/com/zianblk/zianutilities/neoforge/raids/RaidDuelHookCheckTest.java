package com.zianblk.zianutilities.neoforge.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

class RaidDuelHookCheckTest {
    static class Hooked implements RaidDuelHooked {
        public void handle(ServerPlayer player) {}
    }

    static class Moved implements RaidDuelHooked {
        public void handle(ServerPlayer player, int extra) {}
    }

    @Test void reportsNothingWhenMarkerAndMethodArePresent() {
        assertEquals(List.of(), RaidDuelHookCheck.missing(Hooked.class));
        RaidDuelHookCheck.verifyOrThrow(Hooked.class);
    }

    @Test void reportsMarkerAndMethodWhenAbsent() {
        assertEquals(List.of("mixin", "handle(ServerPlayer)"), RaidDuelHookCheck.missing(Object.class));
    }

    @Test void aChangedSignatureIsReportedEvenWithTheMarker() {
        assertEquals(List.of("handle(ServerPlayer)"), RaidDuelHookCheck.missing(Moved.class));
    }

    @Test void throwsInsteadOfWarning() {
        var error = assertThrows(IllegalStateException.class, () -> RaidDuelHookCheck.verifyOrThrow(Object.class));
        assertTrue(error.getMessage().contains("no arranca"));
    }

    @Test void theMixinOnlyAppliesWhenRaidDensIsLoaded() {
        assertTrue(RaidsMixinPlugin.applies(true));
        assertFalse(RaidsMixinPlugin.applies(false));
    }

    @Test void theRewardHookIsCheckedLikeTheDuelOne() {
        assertEquals(List.of("mixin", "getRewardPokemon(ServerPlayer)"), RaidDuelHookCheck.rewardMissing(Object.class));
        assertEquals(List.of("getRewardPokemon(ServerPlayer)"), RaidDuelHookCheck.rewardMissing(RewardMarkerOnly.class));
        assertTrue(assertThrows(IllegalStateException.class, () -> RaidDuelHookCheck.verifyRewardOrThrow(Object.class)).getMessage().contains("no arranca"));
    }

    static class RewardMarkerOnly implements RaidRewardHooked {}
}
