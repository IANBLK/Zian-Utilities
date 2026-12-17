package com.zianblk.zianutilities.neoforge.tragaperras;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zianblk.zianutilities.core.tragaperras.SlotConfig;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import org.junit.jupiter.api.Test;

class SlotJsonTest {
    @Test void defaultsRoundTrip() {
        SlotConfig defaults = SlotConfig.defaults();
        assertEquals(defaults, SlotJson.parse(SlotJson.write(defaults)));
        assertTrue(SlotJson.write(defaults).contains("\"formatVersion\": 2"));
    }

    @Test void everyKindOfPrizeRoundTrips() {
        for (SlotPrize p : new SlotPrize[] {SlotPrize.none(5), SlotPrize.item(3, com.zianblk.zianutilities.core.tragaperras.SlotSymbol.BARRA, "minecraft:diamond", 2),
            SlotPrize.coins(2, com.zianblk.zianutilities.core.tragaperras.SlotSymbol.SIETE, "avecoins:goldcoin", 250), SlotPrize.pokemon(1, com.zianblk.zianutilities.core.tragaperras.SlotSymbol.ESTRELLA, "cobblemon:pikachu", 30, true)})
            assertEquals(p, SlotJson.prize(SlotJson.toJson(p)));
    }

    @Test void aFileWithoutVersionOrFromTheFutureIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> SlotJson.parse("{\"profiles\":[]}"));
        assertThrows(SlotJson.FutureVersion.class, () -> SlotJson.parse("{\"formatVersion\":3,\"profiles\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> SlotJson.parse("{\"formatVersion\":0,\"profiles\":[]}"));
    }

    @Test void unknownTypesAndSymbolsAreRefusedNotGuessed() {
        String base = "{\"formatVersion\":1,\"profiles\":[{\"id\":\"a\",\"name\":\"A\",\"price\":%s,\"cooldownTicks\":100,\"prizes\":[%s]}]}";
        String price = "{\"type\":\"avecoins\",\"currency\":\"avecoins:goldcoin\",\"amount\":1}";
        assertThrows(IllegalArgumentException.class, () -> SlotJson.parse(String.format(base, "{\"type\":\"free\",\"amount\":1}", "{\"type\":\"none\",\"weight\":1}")));
        assertThrows(IllegalArgumentException.class, () -> SlotJson.parse(String.format(base, price, "{\"type\":\"command\",\"weight\":1,\"symbol\":\"siete\"}")));
        assertThrows(IllegalArgumentException.class, () -> SlotJson.parse(String.format(base, price, "{\"type\":\"item\",\"weight\":1,\"symbol\":\"fresa\",\"item\":\"minecraft:stick\",\"count\":1}")));
        assertEquals(1, SlotJson.parse(String.format(base, price, "{\"type\":\"none\",\"weight\":1,\"extra\":true}")).profiles().size());
    }

    @Test void aVersion1FileLoadsAsMachinesThatCanLoseAndAlwaysWinsRoundTrips() {
        String v1 = "{\"formatVersion\":1,\"profiles\":[{\"id\":\"a\",\"name\":\"A\",\"price\":{\"type\":\"item\",\"item\":\"minecraft:emerald\",\"amount\":1},\"cooldownTicks\":100,\"prizes\":[{\"type\":\"none\",\"weight\":1}]}]}";
        assertFalse(SlotJson.parse(v1).profiles().get(0).alwaysWins());
        var always = new com.zianblk.zianutilities.core.tragaperras.SlotProfile("b", "B", com.zianblk.zianutilities.core.tragaperras.SlotPrice.item("minecraft:emerald", 1), 100,
            java.util.List.of(SlotPrize.item(1, com.zianblk.zianutilities.core.tragaperras.SlotSymbol.SIETE, "minecraft:stick", 1)), true);
        assertEquals(always, SlotJson.profile(SlotJson.toJson(always)));
    }

    @Test void aFileWithoutPriceDoesNotLoad() {
        String noPrice = "{\"formatVersion\":1,\"profiles\":[{\"id\":\"a\",\"name\":\"A\",\"cooldownTicks\":100,\"prizes\":[{\"type\":\"none\",\"weight\":1}]}]}";
        assertThrows(RuntimeException.class, () -> SlotJson.parse(noPrice));
    }
}
