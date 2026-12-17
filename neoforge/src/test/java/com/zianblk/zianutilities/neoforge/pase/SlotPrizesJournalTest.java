package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.tragaperras.SlotLedger;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotSymbol;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SlotPrizesJournalTest {
    @Test void aSpinWrittenBeforePaymentComesBackUncertainAfterACrash() {
        SlotPrizes.Holder h = new SlotPrizes.Holder(UUID.randomUUID());
        UUID spin = UUID.randomUUID();
        h.ledger.begin(spin, "basica", SlotPrice.avecoins("avecoins:goldcoin", 1), SlotPrize.coins(2, SlotSymbol.SIETE, "avecoins:goldcoin", 20), 7);
        SlotPrizes.Holder after = new SlotPrizes.Holder(h.id);
        SlotPrizes.read(after, SlotPrizes.write(h));
        assertEquals(1, after.ledger.recover());
        assertEquals(SlotLedger.Phase.DEBIT_UNCERTAIN, after.ledger.find(spin).phase);
        assertTrue(after.ledger.blocked());
        assertEquals(SlotPrize.Kind.AVECOINS, after.ledger.find(spin).prize.kind());
    }

    @Test void thePrizeJournalSurvivesAndKeepsItsStableId() {
        SlotPrizes.Holder h = new SlotPrizes.Holder(UUID.randomUUID());
        String key = UUID.randomUUID().toString();
        Prize z = new Prize("tragaperras-basica", Prize.Track.FREE, 1, key, PaseReward.item("minecraft:diamond", 1, null).withId(key));
        h.journal.prizes.put(z.id, z);
        SlotPrizes.Holder after = new SlotPrizes.Holder(h.id);
        SlotPrizes.read(after, SlotPrizes.write(h));
        assertEquals(z.id, after.journal.prizes.keySet().iterator().next());
        assertEquals(Prize.State.PENDING, after.journal.prizes.get(z.id).state);
    }

    @Test void aJournalFromTheFutureIsRefused() {
        SlotPrizes.Holder h = new SlotPrizes.Holder(UUID.randomUUID());
        String future = SlotPrizes.write(h).replace("\"formatVersion\":1", "\"formatVersion\":9");
        assertThrows(IllegalArgumentException.class, () -> SlotPrizes.read(new SlotPrizes.Holder(h.id), future));
    }

    @Test void aJournalOfAnotherPlayerIsRefused() {
        SlotPrizes.Holder h = new SlotPrizes.Holder(UUID.randomUUID());
        assertThrows(IllegalArgumentException.class, () -> SlotPrizes.read(new SlotPrizes.Holder(UUID.randomUUID()), SlotPrizes.write(h)));
    }

    @Test void anUnbuildablePrizeThrowsBeforeThePaymentIsMarkedPaid() {
        SlotLedger ledger = new SlotLedger();
        var bad = ledger.begin(UUID.randomUUID(), "basica", SlotPrice.avecoins("avecoins:goldcoin", 1), SlotPrize.pokemon(1, SlotSymbol.SIETE, "cobblemon:pikachu", 0, false), 1);
        assertThrows(RuntimeException.class, () -> SlotPrizes.buildPrize(bad));
        assertEquals(SlotLedger.Phase.DEBIT_PENDING, bad.phase);
    }

    @Test void deliveredSlotPrizesAreCappedButPendingOnesNeverDropped() {
        java.util.Map<String, Prize> prizes = new java.util.LinkedHashMap<>();
        for (int i = 0; i < 150; i++) {
            Prize z = new Prize("tragaperras-basica", Prize.Track.FREE, 1, "k" + i, PaseReward.item("minecraft:stick", 1, null).withId("k" + i));
            z.state = Prize.State.DELIVERED;
            z.updated = 1000 + i;
            prizes.put(z.id, z);
        }
        for (Prize.State state : new Prize.State[] {Prize.State.PENDING, Prize.State.UNCERTAIN, Prize.State.DELIVERING}) {
            Prize z = new Prize("tragaperras-basica", Prize.Track.FREE, 1, "p" + state, PaseReward.item("minecraft:stick", 1, null).withId("p" + state));
            z.state = state;
            prizes.put(z.id, z);
        }
        SlotPrizes.pruneDelivered(prizes, 2000);
        assertEquals(SlotPrizes.KEEP_DELIVERED + 3, prizes.size());
        assertTrue(prizes.containsKey("tragaperras-basica|free|1|kk149".replace("kk", "k")), "the newest stays");
        assertTrue(!prizes.containsKey("tragaperras-basica|free|1|k0"), "the oldest goes");
    }

    @Test void theWaitIsSavedAndAnOldFileWithoutItStillReads() {
        SlotPrizes.Holder h = new SlotPrizes.Holder(UUID.randomUUID());
        h.ledger.lastSpinMillis = 123_456;
        SlotPrizes.Holder after = new SlotPrizes.Holder(h.id);
        SlotPrizes.read(after, SlotPrizes.write(h));
        assertEquals(123_456, after.ledger.lastSpinMillis);
        SlotPrizes.Holder old = new SlotPrizes.Holder(h.id);
        SlotPrizes.read(old, SlotPrizes.write(h).replaceAll("\"lastSpinMillis\":\\d+,?", ""));
        assertEquals(0, old.ledger.lastSpinMillis);
    }
}
