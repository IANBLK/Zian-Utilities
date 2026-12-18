package com.zianblk.zianutilities.core.tragaperras;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SlotMachineCoreTest {
    private static SlotProfile profile(SlotPrice price, SlotPrize... prizes) {
        return new SlotProfile("basica", "Básica", price, 100, List.of(prizes));
    }

    @Test void drawFrequenciesFollowTheWeightsIncludingNoPrize() {
        SlotProfile p = profile(SlotPrice.avecoins("avecoins:goldcoin", 1),
            SlotPrize.none(50), SlotPrize.item(30, SlotSymbol.CEREZA, "minecraft:iron_ingot", 1), SlotPrize.coins(20, SlotSymbol.SIETE, "avecoins:goldcoin", 5));
        int[] counts = new int[3];
        SplittableRandom random = new SplittableRandom(42);
        int n = 100_000;
        for (int i = 0; i < n; i++) counts[SlotDraw.choose(p.prizes(), random)]++;
        assertEquals(0.50, counts[0] / (double) n, 0.01);
        assertEquals(0.30, counts[1] / (double) n, 0.01);
        assertEquals(0.20, counts[2] / (double) n, 0.01);
        assertEquals(50.0, SlotDraw.percent(p, 0), 1e-9);
    }

    @Test void drawRefusesNonPositiveWeights() {
        assertThrows(IllegalArgumentException.class, () -> SlotDraw.choose(List.of(SlotPrize.none(0)), new SplittableRandom(1)));
        assertThrows(IllegalArgumentException.class, () -> SlotDraw.choose(List.of(), new SplittableRandom(1)));
    }

    @Test void winningReelsAreThreeOfThePrizeSymbol() {
        for (SlotSymbol s : SlotSymbol.values()) {
            int[] r = SlotReels.reels(s, new SplittableRandom(7));
            assertEquals(s.ordinal(), r[0]);
            assertEquals(s.ordinal(), r[1]);
            assertEquals(s.ordinal(), r[2]);
        }
    }

    @Test void losingReelsAreNeverThreeEqual() {
        SplittableRandom random = new SplittableRandom(99);
        for (int i = 0; i < 50_000; i++) {
            int[] r = SlotReels.reels(null, random);
            assertFalse(r[0] == r[1] && r[1] == r[2], "three equal reels on a loss");
        }
    }

    @Test void invalidPriceNeverSpins() {
        SlotPrize some = SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1);
        assertEquals(SlotRules.Block.BAD_PRICE, SlotRules.spinBlock(profile(SlotPrice.avecoins("avecoins:goldcoin", 0), some), true));
        assertEquals(SlotRules.Block.BAD_PRICE, SlotRules.spinBlock(profile(SlotPrice.avecoins("", 5), some), true));
        assertEquals(SlotRules.Block.BAD_PRICE, SlotRules.spinBlock(profile(SlotPrice.item("no es un id", 1), some), true));
        assertEquals(SlotRules.Block.BAD_PRICE, SlotRules.spinBlock(profile(null, some), true));
        assertEquals(SlotRules.Block.NO_PROFILE, SlotRules.spinBlock(null, true));
        assertEquals(SlotRules.Block.OK, SlotRules.spinBlock(profile(SlotPrice.item("minecraft:emerald", 1), some), false));
        assertEquals(SlotRules.Block.NO_ECONOMY, SlotRules.spinBlock(profile(SlotPrice.avecoins("avecoins:goldcoin", 1), some), false));
    }

    @Test void defaultsAreValid() {
        assertTrue(SlotConfig.defaults().validate().isEmpty());
        assertNotNull(SlotConfig.defaults().profile("basica"));
        assertNull(SlotConfig.defaults().profile("nope"));
    }

    @Test void validationFindsBadProfiles() {
        SlotPrize ok = SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1);
        List<SlotProfile> list = new ArrayList<>();
        list.add(new SlotProfile("BAD ID", "", SlotPrice.avecoins("x", 1), 5, List.of(SlotPrize.none(0))));
        list.add(new SlotProfile("a", "A", SlotPrice.avecoins("avecoins:goldcoin", 1), 100, List.of(ok)));
        list.add(new SlotProfile("a", "A", SlotPrice.avecoins("avecoins:goldcoin", 1), 100, List.of(ok)));
        list.add(new SlotProfile("solo-nada", "N", SlotPrice.avecoins("avecoins:goldcoin", 1), 100, List.of(SlotPrize.none(5))));
        var keys = new SlotConfig(1, list).validate().stream().map(p -> p.key().substring(p.key().lastIndexOf('.') + 1)).toList();
        for (String k : List.of("id", "name", "price_currency", "cooldown", "weight", "dup_id", "no_real_prize", "no_loss_row_mode")) assertTrue(keys.contains(k), k + " in " + keys);
        assertFalse(new SlotConfig(1, List.of()).validate().isEmpty());
    }

    @Test void ledgerRecoversOpenPaymentsAsUncertainAndBlocks() {
        SlotLedger ledger = new SlotLedger();
        SlotLedger.Entry e = ledger.begin(UUID.randomUUID(), "basica", SlotPrice.avecoins("avecoins:goldcoin", 1), SlotPrize.none(1), 5);
        assertTrue(ledger.blocked());
        assertEquals(1, ledger.recover());
        assertEquals(SlotLedger.Phase.DEBIT_UNCERTAIN, e.phase);
        assertTrue(ledger.blocked());
        e.phase = SlotLedger.Phase.REJECTED;
        assertFalse(ledger.blocked());
        assertEquals(0, ledger.recover());
    }

    @Test void ledgerKeepsOpenEntriesWhenPruning() {
        SlotLedger ledger = new SlotLedger();
        SlotLedger.Entry open = ledger.begin(UUID.randomUUID(), "p", SlotPrice.item("minecraft:emerald", 1), SlotPrize.none(1), 0);
        for (int i = 0; i < 120; i++) ledger.begin(UUID.randomUUID(), "p", SlotPrice.item("minecraft:emerald", 1), SlotPrize.none(1), i).phase = SlotLedger.Phase.PAID;
        ledger.prune();
        assertEquals(SlotLedger.KEEP_CLOSED + 1, ledger.entries().size());
        assertTrue(ledger.entries().contains(open));
    }

    @Test void theWaitSurvivesAsWallClockTime() {
        SlotLedger ledger = new SlotLedger();
        assertEquals(0, ledger.waitTicks(10_000, 100));
        ledger.lastSpinMillis = 10_000;
        assertEquals(100, ledger.waitTicks(10_000, 100));
        assertEquals(50, ledger.waitTicks(12_500, 100));
        assertEquals(0, ledger.waitTicks(15_000, 100));
        assertEquals(0, ledger.waitTicks(5_000, 100), "a clock that went back never blocks");
    }

    @Test void aMachineThatCannotLoseIsRefused() {
        SlotProfile alwaysWins = profile(SlotPrice.avecoins("avecoins:goldcoin", 1), SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1));
        assertTrue(new SlotConfig(1, List.of(alwaysWins)).validate().stream().anyMatch(p -> p.key().endsWith("no_loss_row_mode")));
        assertTrue(SlotRules.profileProblems(profile(SlotPrice.avecoins("avecoins:goldcoin", 1), SlotPrize.none(1), SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1))).isEmpty());
    }

    @Test void aMachineMarkedAlwaysWinsNeedsNoLossRowAndRefusesOne() {
        SlotPrice price = SlotPrice.avecoins("avecoins:goldcoin", 1);
        SlotPrize stick = SlotPrize.item(1, SlotSymbol.SIETE, "minecraft:stick", 1);
        assertTrue(SlotRules.profileProblems(new SlotProfile("a", "A", price, 100, List.of(stick), true)).isEmpty());
        assertTrue(SlotRules.profileProblems(new SlotProfile("a", "A", price, 100, List.of(SlotPrize.none(1), stick), true)).stream().anyMatch(p -> p.key().endsWith("always_wins_none")));
        assertTrue(new SlotProfile("a", "A", price, 100, List.of(stick), true).withPrizes(List.of(stick)).alwaysWins());
    }
}
