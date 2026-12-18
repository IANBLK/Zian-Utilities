package com.zianblk.zianutilities.core.tragaperras;

import java.util.List;
import java.util.random.RandomGenerator;

/** The weighted roll of a spin. The "no prize" row is one more row, so a spin can give nothing. */
public final class SlotDraw {
  private SlotDraw() {}

  /** Index of the row that came out. Every weight must be positive (the config validation guarantees it); otherwise it refuses instead of guessing. */
  public static int choose(List<SlotPrize> prizes, RandomGenerator random) {
    if (prizes.isEmpty()) throw new IllegalArgumentException("empty prize table");
    long total = 0;
    for (SlotPrize p : prizes) {
      if (p.weight() <= 0) throw new IllegalArgumentException("every row needs a positive weight");
      total += p.weight();
    }
    long roll = random.nextLong(total);
    for (int i = 0; i < prizes.size(); i++) {
      roll -= prizes.get(i).weight();
      if (roll < 0) return i;
    }
    throw new IllegalStateException("the roll fell in no row");
  }

  /** Chance in percent of row {@code i} (the "no prize" row included); 0 for a bad index or an empty table. */
  public static double percent(SlotProfile profile, int i) {
    long total = profile.totalWeight();
    if (i < 0 || i >= profile.prizes().size() || total <= 0) return 0;
    return 100.0 * profile.prizes().get(i).weight() / total;
  }
}
