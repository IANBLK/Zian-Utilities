package com.zianblk.zianutilities.core.raids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AttackFxTest {
    @Test void theParticleFollowsTheMainTypeAndAnythingElseGetsTheDefault() {
        assertEquals("minecraft:flame", AttackFx.particleFor("fire"));
        assertEquals("minecraft:splash", AttackFx.particleFor("Water"));
        assertEquals("minecraft:electric_spark", AttackFx.particleFor("ELECTRIC"));
        assertEquals("minecraft:composter", AttackFx.particleFor("grass"));
        assertEquals("minecraft:snowflake", AttackFx.particleFor("ice"));
        assertEquals(AttackFx.DEFAULT_PARTICLE, AttackFx.particleFor("fighting"));
        assertEquals(AttackFx.DEFAULT_PARTICLE, AttackFx.particleFor(null));
        assertEquals(AttackFx.DEFAULT_PARTICLE, AttackFx.particleFor(""));
    }

    @Test void everyListedParticleIsAVanillaId() {
        for (String type : List.of("fire", "water", "electric", "grass", "ice", "poison", "ghost", "dark", "dragon", "flying", "psychic", "normal"))
            assertTrue(AttackFx.particleFor(type).matches("minecraft:[a-z_]+"), type);
    }

    @Test void meleeAsksForPhysicalFirstAndAreaForSpecialFirst() {
        assertEquals("physical", AttackFx.animations(AttackFx.Kind.MELEE).get(0));
        assertEquals("special", AttackFx.animations(AttackFx.Kind.AREA).get(0));
        assertEquals(List.of("cry"), AttackFx.cry());
    }

    @Test void aModelWithoutTheFirstAnimationFallsBackToTheNextOneAndThenToNothing() {
        var melee = AttackFx.animations(AttackFx.Kind.MELEE);
        assertEquals(Optional.of("physical"), AttackFx.firstAvailable(melee, Set.of("physical", "special", "cry")));
        assertEquals(Optional.of("special"), AttackFx.firstAvailable(melee, Set.of("special", "cry")));
        assertEquals(Optional.of("status"), AttackFx.firstAvailable(AttackFx.animations(AttackFx.Kind.AREA), Set.of("status", "recoil")));
        assertEquals(Optional.empty(), AttackFx.firstAvailable(melee, Set.of("cry", "recoil", "faint")));
        assertEquals(Optional.empty(), AttackFx.firstAvailable(melee, Set.of()));
    }

    @Test void attacksAlternateBetweenMeleeAndArea() {
        assertEquals(AttackFx.Kind.MELEE, AttackFx.kindOf(1));
        assertEquals(AttackFx.Kind.AREA, AttackFx.kindOf(2));
        assertEquals(AttackFx.Kind.MELEE, AttackFx.kindOf(3));
    }

    @Test void theHalfHealthCryHappensOnlyWhenTheBossCrossesTheLine() {
        assertTrue(AttackFx.crossedHalf(0.6, 0.45));
        assertTrue(AttackFx.crossedHalf(0.55, 0.5));
        assertFalse(AttackFx.crossedHalf(0.45, 0.3));
        assertFalse(AttackFx.crossedHalf(0.9, 0.6));
    }

    @Test void aLongWarningKeepsTheZoneVisibleAndTheBurstReserved() {
        assertEquals(24, AttackFx.ringPoints(20));
        assertEquals(14, AttackFx.ringPoints(40));
        assertEquals(6, AttackFx.ringPoints(200));
        assertTrue(AttackFx.ringPoints(5) <= 24 && AttackFx.ringPoints(5) >= 6);
        for (int t = 5; t <= 200; t += 5) assertTrue(AttackFx.ringPoints(t) * (t / 4 + 1) + AttackFx.BURST <= AttackFx.PARTICLES_PER_ATTACK || AttackFx.ringPoints(t) == 6, "t=" + t);
    }

    @Test void theParticleBudgetAndRangeAreBounded() {
        assertTrue(AttackFx.PARTICLES_PER_ATTACK <= 200);
        assertEquals(48.0, AttackFx.RANGE);
    }

    @Test void animationsAreOnByDefaultAndSurviveWithoutCooldown() {
        var d = DuelParams.defaults(5);
        assertTrue(d.attackAnimations());
        assertTrue(d.withoutCooldown().attackAnimations());
        var off = new DuelParams(d.timeLimitSeconds(), d.bossHealth(), d.bossDamage(), d.attackIntervalTicks(), d.telegraphTicks(), d.maxDamagePerHitFraction(), d.cooldownMinutes(), d.phases(), 0, 0, false);
        assertFalse(off.withoutCooldown().attackAnimations());
    }
}
