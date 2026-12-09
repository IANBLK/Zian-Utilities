package com.zianblk.zianutilities.core.raids;

import java.util.List;

/** Checks the in-game editor and the duel start share. Pure data: no Minecraft. */
public final class DuelRules {
    public enum Missing { NONE, LEVEL, ARMOR }

    private DuelRules() {}

    /** What the player lacks to start the duel; 0 in the params means no requirement. Nothing is spent when this is not NONE. */
    public static Missing missing(DuelParams params, int experienceLevel, int armorPoints) {
        if (experienceLevel < params.minPlayerLevel()) return Missing.LEVEL;
        if (armorPoints < params.minArmor()) return Missing.ARMOR;
        return Missing.NONE;
    }

    /**
     * The index of the first phase that breaks the order the editor demands (the first one at 1.0, every next one strictly lower), or -1.
     * The runtime sorts phases anyway; the editor refuses a list that is not in order so what the admin sees is what runs.
     */
    public static int firstOutOfOrder(List<Double> hpBelow) {
        for (int i = 0; i < hpBelow.size(); i++) {
            double v = hpBelow.get(i);
            if (i == 0 ? v != 1.0 : !(v < hpBelow.get(i - 1))) return i;
        }
        return -1;
    }
}
