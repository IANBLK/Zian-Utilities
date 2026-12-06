package com.zianblk.zianutilities.core.raids;

import java.util.Locale;

/** What the player sees of a duel hit: the visible health of the boss entity and the floating damage number. No Minecraft types. */
public final class DuelVisuals {
    private DuelVisuals() {}

    /** Health the boss entity shows for a duel health fraction: proportional, but never 0 (the duel decides when the boss falls, not the entity). */
    public static float visibleHealth(float maxHealth, double hpFraction) {
        if (!(maxHealth > 1.0F)) return Math.max(maxHealth, 0.01F);
        double f = Double.isNaN(hpFraction) ? 1.0 : Math.max(0.0, Math.min(1.0, hpFraction));
        return (float) Math.max(1.0, maxHealth * f);
    }

    /** Duel health points removed by a hit as text: "-7", "-3.5". Whole numbers show without decimals; tiny values show at least "-0.1". */
    public static String damageText(double removedFraction, double bossHealth) {
        double points = Math.max(0.1, removedFraction * bossHealth);
        double rounded = Math.round(points * 10.0) / 10.0;
        return rounded == Math.rint(rounded) ? String.format(Locale.ROOT, "-%d", (long) rounded) : String.format(Locale.ROOT, "-%.1f", rounded);
    }
}
