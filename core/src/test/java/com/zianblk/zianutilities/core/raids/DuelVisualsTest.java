package com.zianblk.zianutilities.core.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DuelVisualsTest {
    @Test void healthFollowsTheFractionButNeverReachesZero() {
        assertEquals(100.0F, DuelVisuals.visibleHealth(100F, 1.0));
        assertEquals(50.0F, DuelVisuals.visibleHealth(100F, 0.5));
        assertEquals(1.0F, DuelVisuals.visibleHealth(100F, 0.0));
        assertEquals(1.0F, DuelVisuals.visibleHealth(100F, 0.001));
        assertEquals(100.0F, DuelVisuals.visibleHealth(100F, Double.NaN));
        assertEquals(100.0F, DuelVisuals.visibleHealth(100F, 7.0));
        assertTrue(DuelVisuals.visibleHealth(0.5F, 0.0) > 0);
    }

    @Test void damageNumberIsReadable() {
        assertEquals("-7", DuelVisuals.damageText(7.0 / 200, 200));
        assertEquals("-3.5", DuelVisuals.damageText(0.0175, 200));
        assertEquals("-0.1", DuelVisuals.damageText(0.0, 200));
        assertEquals("-30", DuelVisuals.damageText(0.15, 200));
    }

    @Test void tierFiveDiamondSwordTakesAboutThreeToFivePercent() {
        double hit = 7.0 / DuelParams.defaults(5).bossHealth();
        assertTrue(hit >= 0.03 && hit <= 0.05, "hit=" + hit);
    }
}
