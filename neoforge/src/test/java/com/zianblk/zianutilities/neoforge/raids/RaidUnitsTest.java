package com.zianblk.zianutilities.neoforge.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** The units of the raids editor: the JSON keeps ticks and fractions, the OP reads seconds and percent. */
class RaidUnitsTest {
    @Test void ticksReadAsSecondsAndComeBackAsTheSameTicks() {
        assertEquals("2.5", RaidUnits.SECONDS.show(50));
        assertEquals("1", RaidUnits.SECONDS.show(20));
        assertEquals("0.75", RaidUnits.SECONDS.show(15));
        for (int ticks = 5; ticks <= 1200; ticks++) assertEquals(ticks, RaidUnits.SECONDS.store(Double.parseDouble(RaidUnits.SECONDS.show(ticks))), "ticks " + ticks);
    }

    @Test void secondsTypedWithOneDecimalBecomeTheNearestTick() {
        assertEquals(50, RaidUnits.SECONDS.store(2.5));
        assertEquals(34, RaidUnits.SECONDS.store(1.7));
        assertEquals(1, RaidUnits.SECONDS.store(0.03));
    }

    @Test void fractionsReadAsPercentAndComeBack() {
        assertEquals("15", RaidUnits.PERCENT.show(0.15));
        assertEquals("0.1", RaidUnits.PERCENT.show(0.001));
        assertEquals("100", RaidUnits.PERCENT.show(1));
        for (int pct = 1; pct <= 100; pct++) assertEquals(pct / 100.0, RaidUnits.PERCENT.store(Double.parseDouble(RaidUnits.PERCENT.show(pct / 100.0))), "pct " + pct);
        assertEquals(0.155, RaidUnits.PERCENT.store(15.5));
    }

    @Test void plainValuesAreUntouched() {
        assertEquals("6", RaidUnits.PLAIN.show(6));
        assertEquals(6.5, RaidUnits.PLAIN.store(6.5));
    }

    @Test void rangeErrorsUseTheUnitTheOpSees() {
        JsonObject tier = JsonParser.parseString("{\"tiers\":{\"5\":{\"attackIntervalTicks\":2,\"telegraphTicks\":500,\"maxDamagePerHitFraction\":2}}}").getAsJsonObject();
        var issues = RaidEditorChecks.raids(tier);
        var interval = issues.stream().filter(i -> i.path().equals("tier.5.attackIntervalTicks")).findFirst().get();
        assertEquals("0.5", interval.args().get(1));
        assertEquals("60", interval.args().get(2));
        var telegraph = issues.stream().filter(i -> i.path().equals("tier.5.telegraphTicks")).findFirst().get();
        assertEquals("0.25", telegraph.args().get(1));
        assertEquals("10", telegraph.args().get(2));
        var cap = issues.stream().filter(i -> i.path().equals("tier.5.maxDamagePerHitFraction")).findFirst().get();
        assertEquals("0.1", cap.args().get(1));
        assertEquals("100", cap.args().get(2));
    }
}
