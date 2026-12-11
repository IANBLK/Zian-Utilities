package com.zianblk.zianutilities.core.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class DuelRulesTest {
    private static DuelParams with(int level, int armor) {
        var d = DuelParams.defaults(5);
        return new DuelParams(d.timeLimitSeconds(), d.bossHealth(), d.bossDamage(), d.attackIntervalTicks(), d.telegraphTicks(), d.maxDamagePerHitFraction(), d.cooldownMinutes(), d.phases(), level, armor);
    }

    @Test void zeroMeansNoRequirement() {
        assertEquals(DuelRules.Missing.NONE, DuelRules.missing(DuelParams.defaults(5), 0, 0));
    }

    @Test void levelAndArmorAreCheckedInThatOrder() {
        var p = with(30, 10);
        assertEquals(DuelRules.Missing.LEVEL, DuelRules.missing(p, 29, 20));
        assertEquals(DuelRules.Missing.ARMOR, DuelRules.missing(p, 30, 9));
        assertEquals(DuelRules.Missing.NONE, DuelRules.missing(p, 30, 10));
        assertEquals(DuelRules.Missing.LEVEL, DuelRules.missing(p, 0, 0));
    }

    @Test void requirementsAreRangeChecked() {
        assertThrows(IllegalArgumentException.class, () -> with(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> with(1001, 0));
        assertThrows(IllegalArgumentException.class, () -> with(0, 41));
    }

    @Test void oldEightArgumentConstructorHasNoRequirements() {
        var d = DuelParams.defaults(6);
        assertEquals(0, d.minPlayerLevel());
        assertEquals(0, d.minArmor());
        assertEquals(0, d.withoutCooldown().minArmor());
    }

    @Test void phasesMustStartAtOneAndDescendStrictly() {
        assertEquals(-1, DuelRules.firstOutOfOrder(List.of(1.0, 0.66, 0.33)));
        assertEquals(-1, DuelRules.firstOutOfOrder(List.of(1.0)));
        assertEquals(0, DuelRules.firstOutOfOrder(List.of(0.9, 0.5)));
        assertEquals(1, DuelRules.firstOutOfOrder(List.of(1.0, 1.0)));
        assertEquals(2, DuelRules.firstOutOfOrder(List.of(1.0, 0.5, 0.7)));
        assertEquals(2, DuelRules.firstOutOfOrder(List.of(1.0, 0.5, 0.5)));
    }

    @Test void bossArmorFollowsTheVanillaFormula() {
        assertEquals(4.0, DuelEngine.afterArmor(4, 0), 1e-9);
        assertEquals(1.12, DuelEngine.afterArmor(4, 20), 1e-9);
        assertEquals(100 * (1 - 4 / 25.0), DuelEngine.afterArmor(100, 20), 1e-9);
        assertEquals(2.0, DuelEngine.afterArmor(10, 30), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> new DuelParams(240, 200, 6, 50, 20, 0.15, 60, DuelParams.defaultPhases(), 0, 0, true, 31));
        assertThrows(IllegalArgumentException.class, () -> new DuelParams(240, 200, 6, 50, 20, 0.15, 60, DuelParams.defaultPhases(), 0, 0, true, -1));
    }
}
