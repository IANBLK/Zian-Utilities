package com.zianblk.zianutilities.core.tragaperras;

import java.util.List;

/**
 * A machine setup: price, wait between spins per player and prize table. Machines only store the id. {@code alwaysWins}: the table has no "no prize" row,
 * so every spin gives one of the prizes; otherwise it must have one.
 */
public record SlotProfile(String id, String name, SlotPrice price, int cooldownTicks, List<SlotPrize> prizes, boolean alwaysWins) {
  public static final int MIN_COOLDOWN = 20, MAX_COOLDOWN = 72_000;

  public SlotProfile {
    prizes = List.copyOf(prizes);
  }

  public SlotProfile(String id, String name, SlotPrice price, int cooldownTicks, List<SlotPrize> prizes) { this(id, name, price, cooldownTicks, prizes, false); }

  public long totalWeight() {
    long total = 0;
    for (SlotPrize p : prizes) total += p.weight();
    return total;
  }

  public SlotProfile withPrizes(List<SlotPrize> list) { return new SlotProfile(id, name, price, cooldownTicks, list, alwaysWins); }
}
