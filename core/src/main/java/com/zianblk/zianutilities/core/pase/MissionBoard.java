package com.zianblk.zianutilities.core.pase;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * The daily set: the same for every player, drawn from the date alone (nothing is stored and no past day can be done late).
 * {@code perDay} missions of the pool (only those of an unlocked dimension) by weight, no id twice, different types first while there are any left.
 */
public final class MissionBoard {
  private MissionBoard() {}

  /** Last draw. Keyed by the rules instance: a reload or a dimension change builds new rules, so the entry stops matching. */
  private record Cached(LocalDate day, PaseRules rules, List<MissionDef> board) {}
  private static volatile Cached last;
  /** Same for the week (its own cache, so a daily call never evicts it). The date is the first day of the week. */
  private static volatile Cached lastWeek;

  public static List<MissionDef> forDay(LocalDate day, PaseRules rules) {
    Cached c = last;
    if (c != null && c.rules == rules && c.day.equals(day)) return c.board;
    List<MissionDef> board = draw(day, rules);
    last = new Cached(day, rules, board);
    return board;
  }

  /** The weekly set: the same for every player, drawn from the first day of the week alone (a different seed than the daily draw). */
  public static List<MissionDef> forWeek(LocalDate weekStart, PaseRules rules) {
    Cached c = lastWeek;
    if (c != null && c.rules == rules && c.day.equals(weekStart)) return c.board;
    List<MissionDef> board = draw(rules.weekly().pool(), rules.weekly().perWeek(), weekStart.toEpochDay() * 0x9E3779B97F4A7C15L + 4243, rules);
    lastWeek = new Cached(weekStart, rules, board);
    return board;
  }

  private static List<MissionDef> draw(LocalDate day, PaseRules rules) {
    return draw(rules.missions(), rules.missionsPerDay(), day.toEpochDay() * 0x9E3779B97F4A7C15L + 17, rules);
  }

  private static List<MissionDef> draw(List<MissionDef> source, int count, long seed, PaseRules rules) {
    /* Sorted by id: the draw never depends on the order of the file or of a hash map. */
    List<MissionDef> pool = new ArrayList<>();
    for (MissionDef d : source) if (d.weight() > 0 && rules.unlockedDimensions().contains(d.dimension())) pool.add(d);
    pool.sort(Comparator.comparing(MissionDef::id));
    Random random = new Random(seed);
    List<MissionDef> out = new ArrayList<>();
    Set<MissionType> used = new HashSet<>();
    while (out.size() < count && !pool.isEmpty()) {
      List<MissionDef> candidates = new ArrayList<>();
      for (MissionDef d : pool) if (!used.contains(d.type())) candidates.add(d);
      if (candidates.isEmpty()) candidates = pool;
      long total = 0;
      for (MissionDef d : candidates) total += d.weight();
      long roll = (long) (random.nextDouble() * total);
      MissionDef pick = candidates.get(candidates.size() - 1);
      for (MissionDef d : candidates) {
        if (roll < d.weight()) { pick = d; break; }
        roll -= d.weight();
      }
      out.add(pick);
      used.add(pick.type());
      pool.remove(pick);
    }
    return List.copyOf(out);
  }
}
