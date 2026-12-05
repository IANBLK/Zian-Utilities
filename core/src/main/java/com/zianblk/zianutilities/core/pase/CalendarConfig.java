package com.zianblk.zianutilities.core.pase;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The connection calendar, independent of the pass: whether it runs, the length of the cycle (7 or 28 days), which days are big ones, the
 * minutes a player must be online on a day before claiming, the streak mode (missing a whole game day sends the player back to day 1), what happens after the last day
 * ({@code hold}: stay there; otherwise a new cycle starts), and the rewards of each day (the {@code free} list of the level with that number).
 * Days beyond the cycle keep their rewards in the file but are not used.
 */
public record CalendarConfig(boolean enabled, int cycleDays, Set<Integer> bigDays, int minOnlineMinutes, boolean streak, boolean hold, SeasonRewards rewards) {
  public static final int MAX_DAYS = 28, MAX_MINUTES = 1440;
  public static final Set<Integer> DEFAULT_BIG = Set.of(7, 14, 21, 28);

  public CalendarConfig {
    if (cycleDays != 7 && cycleDays != 28) throw PaseDataException.range("cycleDays", 7, 28);
    bigDays = Set.copyOf(new TreeSet<>(bigDays));
    for (int d : bigDays) if (d < 1 || d > MAX_DAYS) throw PaseDataException.range("bigDays", 1, MAX_DAYS);
    if (minOnlineMinutes < 0 || minOnlineMinutes > MAX_MINUTES) throw PaseDataException.range("minOnlineMinutes", 0, MAX_MINUTES);
    for (int d : rewards.levels().keySet()) if (d < 1 || d > MAX_DAYS) throw PaseDataException.range("day", 1, MAX_DAYS);
  }

  /** A big day inside the current cycle. */
  public boolean isBig(int day) { return day <= cycleDays && bigDays.contains(day); }

  public List<PaseReward> rewardsOf(int day) {
    SeasonRewards.Level l = rewards.level(day);
    return l == null ? List.of() : l.free();
  }

  /** The rewards of a calendar are kept in the format of a season: only the free list of each day is used. */
  public static SeasonRewards wrap(java.util.Map<Integer, List<PaseReward>> days) {
    java.util.Map<Integer, SeasonRewards.Level> levels = new java.util.TreeMap<>();
    days.forEach((d, list) -> levels.put(d, new SeasonRewards.Level(list, List.of())));
    return new SeasonRewards(100, levels, 5, List.of());
  }
}
