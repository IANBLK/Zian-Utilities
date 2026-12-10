package com.zianblk.zianutilities.core.raids;

import java.util.function.IntUnaryOperator;

/**
 * What a raid gives as its Pokemon prize: the chance that the player gets it, the range each IV is rolled in, how many IVs
 * are guaranteed at 31 and, optionally, the level (0 = what Raid Dens decides). It replaces the "ivs" (perfect IVs) of the Raid Dens tier.
 */
public record RewardSpec(double chance, int ivMin, int ivMax, int perfectIvs, int level) {
  /** The weekly raid: below half of the chances, no guaranteed perfect IVs. */
  public static final RewardSpec WEEKLY = new RewardSpec(0.40, 25, 31, 0, 0);
  private static final double[] TIER_CHANCE = {1.0, 1.0, 0.90, 0.80, 0.70, 0.60, 0.45};
  private static final int[] TIER_MIN = {0, 5, 10, 15, 18, 22, 25};

  public RewardSpec {
    if (!(chance >= 0 && chance <= 1)) throw new IllegalArgumentException("rewardChance must be 0..1");
    if (ivMin < 0 || ivMin > 31) throw new IllegalArgumentException("rewardIvMin must be 0..31");
    if (ivMax < ivMin || ivMax > 31) throw new IllegalArgumentException("rewardIvMax must be between rewardIvMin and 31");
    if (perfectIvs < 0 || perfectIvs > 6) throw new IllegalArgumentException("rewardPerfectIvs must be 0..6");
    if (level < 0 || level > 100) throw new IllegalArgumentException("rewardLevel must be 1..100 (0 = Raid Dens)");
  }

  /** The default of a tier (1 to 7). */
  public static RewardSpec forTier(int tier) {
    int i = Math.max(1, Math.min(7, tier)) - 1;
    return new RewardSpec(TIER_CHANCE[i], TIER_MIN[i], 31, 0, 0);
  }

  /** The chance roll: 0 never, 1 always, otherwise a roll below the chance wins. */
  public boolean wins(double roll) { return chance > 0 && (chance >= 1 || roll < chance); }

  /** Six IVs (HP, Atk, Def, SpA, SpD, Spe): perfectIvs random stats at 31, the others uniform in [ivMin, ivMax]. nextInt(bound) gives 0..bound-1. */
  public int[] rollIvs(IntUnaryOperator nextInt) {
    int[] out = new int[6];
    for (int i = 0; i < 6; i++) out[i] = ivMin + nextInt.applyAsInt(ivMax - ivMin + 1);
    int[] order = {0, 1, 2, 3, 4, 5};
    for (int i = 5; i > 0; i--) {
      int j = nextInt.applyAsInt(i + 1);
      int t = order[i]; order[i] = order[j]; order[j] = t;
    }
    for (int i = 0; i < perfectIvs; i++) out[order[i]] = 31;
    return out;
  }
}
