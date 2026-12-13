package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import com.zianblk.zianutilities.core.pase.Prize;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** One win, one prize: the journal step of the raids' extra prizes. */
class RaidExtraPrizesTest {
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000042");
    private static final List<LootTable.Entry> TABLE = List.of(
        new LootTable.Entry(1, PaseReward.item("minecraft:diamond", 2, null)),
        new LootTable.Entry(1, PaseReward.coins("avecoins:avecoin", 100)),
        new LootTable.Entry(5, PaseReward.item("minecraft:apple", 1, null), false));

    @Test void theSameWinNeverCreatesASecondPrize() {
        var c = new PlayerCalendar(PLAYER);
        Prize first = RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", TABLE, 1_000);
        assertNotNull(first);
        assertNull(RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", TABLE, 2_000));
        assertEquals(1, c.journal.prizes.size());
        assertEquals(Prize.State.PENDING, first.state);
        assertTrue(CalendarEngine.isCalendarPrize(first), "it must not need a pass season");
        assertFalse(first.premiumOnly());
    }

    @Test void aDeliveredPrizeStillBlocksTheSameWin() {
        var c = new PlayerCalendar(PLAYER);
        Prize z = RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", TABLE, 1_000);
        z.state = Prize.State.DELIVERED;
        assertNull(RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", TABLE, 5_000));
        CalendarEngine.prune(c);
        assertEquals(1, c.journal.prizes.size(), "the calendar's pruning must not drop raid prizes");
    }

    @Test void differentWinsAndDifferentListsAreDifferentPrizes() {
        var c = new PlayerCalendar(PLAYER);
        assertNotNull(RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", TABLE, 1));
        assertNotNull(RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-b", TABLE, 1));
        assertNotNull(RaidExtraPrizes.plan(c, PLAYER, "weekly-x", 5, "duel-a", TABLE, 1));
        assertEquals(3, c.journal.prizes.size());
    }

    @Test void theDrawIsStableAndNeverPicksAnInactiveEntry() {
        for (int i = 0; i < 40; i++) {
            var a = new PlayerCalendar(PLAYER);
            var b = new PlayerCalendar(PLAYER);
            var za = RaidExtraPrizes.plan(a, PLAYER, "tier-5", 5, "duel-" + i, TABLE, 1);
            var zb = RaidExtraPrizes.plan(b, PLAYER, "tier-5", 5, "duel-" + i, TABLE, 99);
            assertEquals(za.reward, zb.reward, "a restart must draw the same prize");
            assertFalse("minecraft:apple".equals(za.reward.item()), "inactive entries never come out");
        }
    }

    @Test void anEmptyListGivesNothing() {
        var c = new PlayerCalendar(PLAYER);
        assertNull(RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", List.of(), 1));
        assertNull(RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-a", List.of(new LootTable.Entry(3, PaseReward.item("minecraft:apple", 1, null), false)), 1));
        assertTrue(c.journal.prizes.isEmpty());
    }

    @Test void oldDeliveredPrizesAreForgottenButPendingOnesStay() {
        var c = new PlayerCalendar(PLAYER);
        long day = 24L * 3600 * 1000;
        Prize old = RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-old", TABLE, 0);
        old.state = Prize.State.DELIVERED;
        Prize waiting = RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-wait", TABLE, 0);
        RaidExtraPrizes.plan(c, PLAYER, "tier-5", 5, "duel-new", TABLE, 100 * day);
        assertFalse(c.journal.prizes.containsKey(old.id));
        assertTrue(c.journal.prizes.containsKey(waiting.id));
    }

    @Test void aBattleWonTwiceInTheWindowCountsOnce() {
        var last = new HashMap<UUID, Long>();
        assertFalse(RaidExtraPrizes.repeated(last, PLAYER, 1_000));
        assertTrue(RaidExtraPrizes.repeated(last, PLAYER, 1_050));
        assertFalse(RaidExtraPrizes.repeated(last, PLAYER, 5_000));
    }

    @Test void aWeightOutOfRangeIsATranslatedError() {
        for (int w : new int[] {0, 1_000_001}) {
            var json = com.google.gson.JsonParser.parseString("[{\"weight\":" + w + ",\"reward\":{}}]");
            var e = org.junit.jupiter.api.Assertions.assertThrows(com.zianblk.zianutilities.neoforge.LocalizedException.Argument.class, () -> RaidExtraTable.parse(json, "extraRewards"));
            assertTrue(e.key().endsWith(".range"), e.key());
        }
    }
}
