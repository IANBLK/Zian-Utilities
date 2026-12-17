package com.zianblk.zianutilities.core.tragaperras;

import java.util.random.RandomGenerator;

/** What the three reels show: the winning symbol three times, or a mix that never has three equal symbols. Visual only: the result was decided before. */
public final class SlotReels {
  private SlotReels() {}

  /** {@code winner} null (no prize) gives a mixed result. Values are {@link SlotSymbol#ordinal()}. */
  public static int[] reels(SlotSymbol winner, RandomGenerator random) {
    int n = SlotSymbol.values().length;
    if (winner != null) return new int[] {winner.ordinal(), winner.ordinal(), winner.ordinal()};
    int a = random.nextInt(n), b = random.nextInt(n), c = random.nextInt(n);
    if (a == b && b == c) c = (a + 1 + random.nextInt(n - 1)) % n;
    return new int[] {a, b, c};
  }
}
