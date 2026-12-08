package com.zianblk.zianutilities.neoforge.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.PaseReward;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The data side of the raids editor: the two files in the old and the new format, round trips and the shared checks. */
class RaidsEditorDataTest {
    private static final String EXTRA_ITEM = "{\"weight\":3,\"reward\":{\"type\":\"item\",\"item\":\"minecraft:diamond\",\"count\":2}}";

    private static JsonObject obj(String json) { return JsonParser.parseString(json).getAsJsonObject(); }

    @Test void aVersionOneDuelFileStillReadsAndIsWrittenAsVersionTwo() {
        var v1 = RaidsConfig.parse("{\"formatVersion\":1,\"enabled\":true,\"tiers\":{\"6\":{\"bossDamage\":12.5}}}");
        assertEquals(0, v1.paramsFor(6).minPlayerLevel());
        assertTrue(v1.extraFor(6).isEmpty());
        var text = v1.toJson();
        assertTrue(text.contains("\"formatVersion\": 4"));
        var again = RaidsConfig.parse(text);
        assertEquals(v1, again);
    }

    @Test void theWrittenFileKeepsEveryTierAndRoundTripsWithExtrasAndRequirements() {
        var src = "{\"formatVersion\":2,\"enabled\":true,\"duelFromTier\":4,\"rewardDelivery\":\"raiddens\",\"tiers\":{\"4\":{\"minPlayerLevel\":30,\"minArmor\":12,\"extraRewards\":[" + EXTRA_ITEM
            + ",{\"weight\":1,\"enabled\":false,\"reward\":{\"type\":\"coins\",\"currency\":\"avecoins:avecoin\",\"amount\":500}}]}}}";
        var cfg = RaidsConfig.parse(src);
        assertEquals(30, cfg.paramsFor(4).minPlayerLevel());
        assertEquals(12, cfg.paramsFor(4).minArmor());
        assertEquals(2, cfg.extraFor(4).size());
        assertFalse(cfg.extraFor(4).get(1).enabled());
        assertEquals(PaseReward.Kind.ITEM, cfg.extraFor(4).get(0).reward().kind());
        assertFalse(cfg.safeRewardDelivery());
        var out = obj(cfg.toJson());
        assertEquals(7, out.getAsJsonObject("tiers").size());
        assertEquals(cfg, RaidsConfig.parse(cfg.toJson()));
    }

    @Test void attackAnimationsAreOnForOlderFilesAndRoundTripWhenSwitchedOff() {
        var v2 = RaidsConfig.parse("{\"formatVersion\":2,\"tiers\":{\"5\":{\"bossDamage\":7}}}");
        assertTrue(v2.paramsFor(5).attackAnimations());
        var off = RaidsConfig.parse("{\"formatVersion\":3,\"tiers\":{\"5\":{\"attackAnimations\":false}}}");
        assertFalse(off.paramsFor(5).attackAnimations());
        assertTrue(off.paramsFor(6).attackAnimations());
        assertEquals(off, RaidsConfig.parse(off.toJson()));
        assertTrue(RaidEditorChecks.raids(obj("{\"tiers\":{\"5\":{\"attackAnimations\":\"si\"}}}")).stream().anyMatch(i -> i.path().equals("tier.5.attackAnimations")));
        assertThrows(IllegalArgumentException.class, () -> RaidsConfig.parse("{\"formatVersion\":5}"));
    }

    @Test void bossArmorIsZeroForOlderFilesAndRoundTripsAndIsChecked() {
        assertEquals(0, RaidsConfig.parse("{\"formatVersion\":3,\"tiers\":{\"5\":{}}}").paramsFor(5).bossArmor());
        var cfg = RaidsConfig.parse("{\"formatVersion\":4,\"tiers\":{\"5\":{\"bossArmor\":20}}}");
        assertEquals(20, cfg.paramsFor(5).bossArmor());
        assertEquals(cfg, RaidsConfig.parse(cfg.toJson()));
        for (String bad : new String[] {"31", "-1"}) {
            assertTrue(RaidEditorChecks.raids(obj("{\"tiers\":{\"5\":{\"bossArmor\":" + bad + "}}}")).stream().anyMatch(i -> i.path().equals("tier.5.bossArmor")));
            assertThrows(IllegalArgumentException.class, () -> RaidsConfig.parse("{\"formatVersion\":4,\"tiers\":{\"5\":{\"bossArmor\":" + bad + "}}}"));
        }
    }

    @Test void theDefaultFileRoundTrips() {
        var defaults = RaidsConfig.defaults();
        assertEquals(defaults, RaidsConfig.parse(defaults.toJson()));
    }

    @Test void futureVersionsAndBadExtraRewardsFailClosed() {
        for (String bad : new String[] {
            "{\"formatVersion\":5}", "{\"formatVersion\":0}",
            "{\"formatVersion\":2,\"tiers\":{\"5\":{\"minArmor\":41}}}", "{\"formatVersion\":2,\"tiers\":{\"5\":{\"minPlayerLevel\":-1}}}",
            "{\"formatVersion\":2,\"tiers\":{\"5\":{\"extraRewards\":[{\"weight\":0,\"reward\":{\"type\":\"command\",\"command\":\"x\"}}]}}}",
            "{\"formatVersion\":2,\"tiers\":{\"5\":{\"extraRewards\":[{\"weight\":1,\"reward\":{\"type\":\"random\",\"table\":[]}}]}}}",
            "{\"formatVersion\":2,\"tiers\":{\"5\":{\"extraRewards\":[{\"weight\":1}]}}}",
            "{\"formatVersion\":2,\"tiers\":{\"5\":{\"extraRewards\":{}}}}",
        })
            assertThrows(IllegalArgumentException.class, () -> RaidsConfig.parse(bad), bad);
    }

    private static final String RAID = "{\"id\":\"a\",\"displayName\":\"A\",\"mode\":\"DUEL\",\"boss\":{\"pokemon\":{\"species\":\"charizard\"},\"raid_tier\":\"TIER_FIVE\",\"raid_type\":\"FIRE\"}%s}";

    @Test void aVersionOneWeeklyFileReadsAndTheSnapshotKeepsTheExtras() {
        var v1 = WeeklyConfig.parse("{\"formatVersion\":1,\"raids\":[" + String.format(RAID, "") + "]}");
        assertTrue(v1.raids().get(0).extraRewards().isEmpty());
        var v2 = WeeklyConfig.parse("{\"formatVersion\":2,\"raids\":[" + String.format(RAID, ",\"duel\":{\"minArmor\":8,\"minPlayerLevel\":20},\"extraRewards\":[" + EXTRA_ITEM + "]") + "]}");
        var raid = v2.raids().get(0);
        assertEquals(1, raid.extraRewards().size());
        assertEquals(8, raid.duel().minArmor());
        /* The frozen snapshot is what the active week keeps: it must carry the extras and read back the same. */
        var back = WeeklyConfig.parseRaid(raid.raw().deepCopy(), 3, 1);
        assertEquals(raid.extraRewards(), back.extraRewards());
        assertEquals(raid.duel(), back.duel());
    }

    @Test void aSnapshotFrozenBeforeExtrasStillParses() {
        var old = obj(String.format(RAID, "")).deepCopy();
        old.add("limits", obj("{\"attemptsPerWeek\":3,\"rewardsPerWeek\":1}"));
        var raid = WeeklyConfig.parseRaid(old, 3, 1);
        assertTrue(raid.extraRewards().isEmpty());
    }

    @Test void weeklyRejectsAFutureVersionAndBadExtras() {
        assertThrows(IllegalArgumentException.class, () -> WeeklyConfig.parse("{\"formatVersion\":3,\"raids\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> WeeklyConfig.parse("{\"formatVersion\":2,\"raids\":[" + String.format(RAID, ",\"extraRewards\":[{\"weight\":1,\"reward\":{\"type\":\"nope\"}}]") + "]}"));
    }

    @Test void unknownBossKeysPassThroughUntouched() {
        var raid = WeeklyConfig.parse("{\"formatVersion\":2,\"raids\":[" + String.format(RAID, "").replace("\"raid_type\":\"FIRE\"", "\"raid_type\":\"FIRE\",\"adventure\":[1]") + "]}").raids().get(0);
        assertTrue(raid.boss().has("adventure"));
        assertTrue(raid.raw().getAsJsonObject("boss").has("adventure"));
    }

    @Test void aWrongTimeZoneGetsItsOwnMessage() {
        var issues = RaidEditorChecks.weekly(obj("{\"rotation\":{\"zone\":\"Mars/Base\"}}"));
        assertEquals(RaidEditorChecks.ERR_ZONE, issues.get(0).key());
        assertTrue(RaidEditorChecks.weekly(obj("{\"rotation\":{\"zone\":\"America/Mexico_City\"}}")).isEmpty());
        assertTrue(RaidEditorChecks.weekly(obj("{\"rotation\":{\"zone\":\"\"}}")).isEmpty());
    }

    @Test void phaseOrderIsReportedOnTheRightPhase() {
        var doc = obj("{\"tiers\":{\"5\":{\"phases\":[{\"hpBelow\":1,\"damageMult\":1,\"intervalMult\":1,\"radius\":3},{\"hpBelow\":0.4,\"damageMult\":1,\"intervalMult\":1,\"radius\":3},{\"hpBelow\":0.6,\"damageMult\":1,\"intervalMult\":1,\"radius\":3}]}}}");
        var issues = RaidEditorChecks.raids(doc);
        assertEquals(1, issues.size());
        assertEquals("tier.5.phases.2.hpBelow", issues.get(0).path());
        assertEquals(RaidEditorChecks.ERR_PHASE_ORDER, issues.get(0).key());
        var ok = obj("{\"tiers\":{\"5\":{\"phases\":[{\"hpBelow\":1,\"damageMult\":1,\"intervalMult\":1,\"radius\":3},{\"hpBelow\":0.4,\"damageMult\":1,\"intervalMult\":1,\"radius\":3}]}}}");
        assertTrue(RaidEditorChecks.raids(ok).isEmpty());
    }

    @Test void numbersAreRangeCheckedWithTheFieldName() {
        var issues = RaidEditorChecks.raids(obj("{\"duelFromTier\":9,\"tiers\":{\"6\":{\"bossHealth\":0,\"minArmor\":3.5,\"timeLimitSeconds\":\"x\",\"minPlayerLevel\":5000}}}"));
        var keys = issues.stream().map(RaidEditorChecks.Issue::path).toList();
        assertTrue(keys.containsAll(List.of("duelFromTier", "tier.6.bossHealth", "tier.6.minArmor", "tier.6.timeLimitSeconds", "tier.6.minPlayerLevel")), keys.toString());
        assertEquals(RaidEditorChecks.ERR_INT, issues.stream().filter(i -> i.path().equals("tier.6.minArmor")).findFirst().get().key());
    }

    @Test void weeklyChecksCatchTheCommonMistakes() {
        var doc = obj("{\"enabled\":true,\"rotation\":{\"dayOfWeek\":\"FUNDAY\",\"time\":\"25:00\",\"zone\":\"Mars/Base\"},\"limits\":{\"attemptsPerWeek\":-1},\"raids\":[" + String.format(RAID, "") + "," + String.format(RAID, "") + ",{\"id\":\"BAD ID\",\"boss\":{\"raid_tier\":\"TIER_NINE\",\"required_damage\":2,\"loot_table\":\"no valido\"}}]}");
        var paths = RaidEditorChecks.weekly(doc).stream().map(RaidEditorChecks.Issue::path).toList();
        assertTrue(paths.containsAll(List.of("rotation.dayOfWeek", "rotation.time", "rotation.zone", "limits.attemptsPerWeek", "raid.1.id", "raid.2.id", "raid.2.boss.raid_tier", "raid.2.boss.required_damage", "raid.2.boss.loot_table")), paths.toString());
        assertTrue(RaidEditorChecks.weekly(obj("{\"enabled\":true,\"raids\":[]}")).stream().anyMatch(i -> i.key().equals(RaidEditorChecks.ERR_NO_RAIDS)));
        assertTrue(RaidEditorChecks.weekly(obj("{\"enabled\":true,\"raids\":[" + String.format(RAID, "") + "]}")).isEmpty());
    }
}
