package com.zianblk.zianutilities.core.tragaperras;

import java.util.List;

/** A machine setup: price, wait between spins per player and prize table. Machines only store the id. */
public record SlotProfile(String id, String name, SlotPrice price, int cooldownTicks, List<SlotPrize> prizes) {
  public static final int MIN_COOLDOWN = 20, MAX_COOLDOWN = 72_000;

  public SlotProfile {
    prizes = List.copyOf(prizes);
  }

  public long totalWeight() {
    long total = 0;
    for (SlotPrize p : prizes) total += p.weight();
    return total;
  }

  public SlotProfile withPrizes(List<SlotPrize> list) { return new SlotProfile(id, name, price, cooldownTicks, list); }
}
