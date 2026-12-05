package com.zianblk.zianutilities.core.pase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.Predicate;

/** Which species a random Pokemon prize can give, with no Minecraft: the legendary filter, the generation filter, and a deterministic pick. */
public final class PokemonPicker {
  /** One species the server knows: its id and whether it is legendary or mythical. */
  public record Candidate(String id, boolean legendary) {}

  private PokemonPicker() {}

  /** {@code base}: every species when the spec has no pool, else the species of the pool. {@code denied}: the generation filter (null = ignore it). Sorted by id. */
  public static List<String> candidates(List<Candidate> base, PaseReward.PokemonSpec spec, Predicate<String> denied) {
    List<String> out = new ArrayList<>();
    for (Candidate c : base) {
      if (spec.legendary() == PaseReward.Legendary.ONLY && !c.legendary()) continue;
      if (spec.legendary() == PaseReward.Legendary.NONE && c.legendary()) continue;
      if (denied != null && denied.test(c.id())) continue;
      out.add(c.id());
    }
    out.sort(Comparator.naturalOrder());
    return out;
  }

  /** The same seed always gives the same species. {@code sorted} must not be empty. */
  public static String pick(List<String> sorted, long seed) { return sorted.get(new SplittableRandom(seed).nextInt(sorted.size())); }

  /** The IV of one stat: {@code ivMin} to {@code ivMax}, inclusive, from a seeded random. */
  public static int iv(SplittableRandom random, int ivMin, int ivMax) { return ivMin >= ivMax ? ivMin : ivMin + random.nextInt(ivMax - ivMin + 1); }
}
