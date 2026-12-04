package com.zianblk.zianutilities.core.pase;

import java.util.List;
import java.util.Map;

/** The rewards of one season: per level, two tracks, and the loot table of the extra levels (paid track only). */
public record SeasonRewards(int levelCap, Map<Integer, Level> levels, int extraEvery, List<LootTable.Entry> loot) {
  public record Level(List<PaseReward> free, List<PaseReward> premium) {
    public Level {
      free = List.copyOf(free);
      premium = List.copyOf(premium);
    }
  }

  public SeasonRewards {
    if (levelCap < 1 || levelCap > 100) throw PaseDataException.range("levelCap", 1, 100);
    if (extraEvery < 1) throw PaseDataException.range("every", 1, 1_000_000);
    levels = Map.copyOf(levels);
    loot = List.copyOf(loot);
  }

  /** The same season with the loot entries {@code unavailable} says cannot be given (a removed mod) switched off, so they never come out of the roll. */
  public SeasonRewards withUnavailableLootOff(java.util.function.Predicate<PaseReward> unavailable) {
    List<LootTable.Entry> out = new java.util.ArrayList<>();
    for (LootTable.Entry e : loot) out.add(unavailable.test(e.reward()) ? new LootTable.Entry(e.weight(), e.reward(), false) : e);
    return new SeasonRewards(levelCap, levels, extraEvery, out);
  }

  public Level level(int n) { return levels.get(n); }
}
