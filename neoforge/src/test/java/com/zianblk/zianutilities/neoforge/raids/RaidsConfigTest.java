package com.zianblk.zianutilities.neoforge.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RaidsConfigTest {
    @Test void defaultsAreOffAndStartAtTierFive() {
        var cfg = RaidsConfig.defaults();
        assertFalse(cfg.enabled());
        assertEquals(5, cfg.duelFromTier());
        assertTrue(cfg.respectGenerationFilter());
        assertTrue(cfg.safeRewardDelivery());
        assertEquals(240, cfg.paramsFor(5).timeLimitSeconds());
        assertEquals(7, cfg.tiers().size());
    }

    @Test void partialFileFillsMissingValuesFromDefaults() {
        var cfg = RaidsConfig.parse("{\"formatVersion\":1,\"enabled\":true,\"tiers\":{\"6\":{\"bossDamage\":12.5}}}");
        assertTrue(cfg.enabled());
        assertEquals(12.5, cfg.paramsFor(6).bossDamage());
        assertEquals(RaidsConfig.defaults().paramsFor(6).timeLimitSeconds(), cfg.paramsFor(6).timeLimitSeconds());
    }

    @Test void failsClosedOnAnythingItDoesNotUnderstand() {
        for (String bad : new String[] {
            "not json", "[]", "{}", "{\"formatVersion\":6}", "{\"formatVersion\":1,\"surprise\":true}",
            "{\"formatVersion\":1,\"enabled\":\"yes\"}", "{\"formatVersion\":1,\"duelFromTier\":9}",
            "{\"formatVersion\":1,\"rewardDelivery\":\"mail\"}", "{\"formatVersion\":1,\"tiers\":{\"x\":{}}}",
            "{\"formatVersion\":1,\"tiers\":{\"8\":{}}}", "{\"formatVersion\":1,\"tiers\":{\"5\":{\"timeLimitSeconds\":1}}}",
            "{\"formatVersion\":1,\"tiers\":{\"5\":{\"timeLimitSeconds\":\"a\"}}}", "{\"formatVersion\":1,\"tiers\":{\"5\":{\"nope\":1}}}",
            "{\"formatVersion\":1,\"tiers\":{\"5\":{\"phases\":[{\"hpBelow\":0.5,\"damageMult\":1,\"intervalMult\":1,\"radius\":3}]}}}",
        })
            assertThrows(IllegalArgumentException.class, () -> RaidsConfig.parse(bad), bad);
    }

    @Test void loadWritesDefaultsOnceAndNeverOverwritesABrokenFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config/zianutilities-raids.json");
        assertFalse(RaidsConfig.load(file).enabled());
        assertTrue(Files.exists(file));
        Files.writeString(file, "{\"formatVersion\":7}");
        assertThrows(IllegalArgumentException.class, () -> RaidsConfig.load(file));
        assertEquals("{\"formatVersion\":7}", Files.readString(file));
    }

    @Test void everyTierHasItsDefaultPrizeAndAnOldFileGetsThemInTheEditorDocument() {
        var old = RaidsConfig.parse("{\"formatVersion\":4,\"enabled\":true,\"tiers\":{\"7\":{\"bossDamage\":12}}}");
        double[] chance = {1, 1, 0.9, 0.8, 0.7, 0.6, 0.45};
        int[] min = {0, 5, 10, 15, 18, 22, 25};
        for (int t = 1; t <= 7; t++) {
            assertEquals(chance[t - 1], old.rewardFor(t).chance(), 1e-12, "tier " + t);
            assertEquals(min[t - 1], old.rewardFor(t).ivMin());
            assertEquals(31, old.rewardFor(t).ivMax());
            assertEquals(0, old.rewardFor(t).perfectIvs());
        }
        var doc = RaidsConfig.doc(old, true).getAsJsonObject("tiers").getAsJsonObject("7");
        assertEquals(0.45, doc.get("rewardChance").getAsDouble(), 1e-12);
        assertEquals(25, doc.get("rewardIvMin").getAsInt());
        assertEquals(RaidsConfig.FORMAT_VERSION, 5);
        var set = RaidsConfig.parse("{\"formatVersion\":5,\"tiers\":{\"3\":{\"rewardChance\":0.5,\"rewardIvMin\":1,\"rewardIvMax\":2,\"rewardPerfectIvs\":3}}}");
        assertEquals(new com.zianblk.zianutilities.core.raids.RewardSpec(0.5, 1, 2, 3, 0), set.rewardFor(3));
        for (String bad : new String[] {"\"rewardChance\":1.5", "\"rewardIvMin\":32", "\"rewardIvMin\":20,\"rewardIvMax\":10", "\"rewardPerfectIvs\":9", "\"rewardLevel\":50"})
            assertThrows(IllegalArgumentException.class, () -> RaidsConfig.parse("{\"formatVersion\":5,\"tiers\":{\"3\":{" + bad + "}}}"), bad);
    }
}
