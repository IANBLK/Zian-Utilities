package com.zianblk.zianutilities.core.pase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Everything stored about one player. Plain mutable data; the engine is the only one that changes it (and the storage codec). */
public final class PlayerPase {
  /** XP of one season: normal XP up to levels*xpPerLevel, then extra XP (only the current season earns it). */
  public static final class Progress {
    public long xp;
    public long extraXp;
  }

  public final UUID id;
  public final Map<String, Progress> seasons = new LinkedHashMap<>();
  /** Season ids with the paid track bought. P1 only keeps the flag; P2 delivers rewards and Tebex sets it. */
  public final Set<String> premium = new LinkedHashSet<>();
  public final List<LevelEvent> events = new ArrayList<>();
  /** Rewards owed to this player and their delivery journal, by prize id. */
  public final Map<String, Prize> prizes = new LinkedHashMap<>();
  /**
   * "season|track|level" of the levels whose prizes were created when ids were list positions. Those levels are considered fully
   * planned: the planner never adds prizes to them, so a legacy prize and a new-id prize can never both pay the same reward.
   */
  public final Set<String> legacyLevels = new LinkedHashSet<>();
  /** Biomes and structures already counted, per season. */
  public final Map<String, Set<String>> explored = new LinkedHashMap<>();

  /** The game day (see the daily reset) the counters below belong to; any other day wipes them. */
  public String day = "";
  public long baseToday;
  public long finalToday;
  public final Map<String, Integer> perSource = new HashMap<>();
  public final Map<String, Integer> missionProgress = new HashMap<>();
  public final Set<String> missionDone = new HashSet<>();
  /** Today's distinct trades, "villager:level". */
  public final Set<String> trades = new HashSet<>();
  /** Caps the player was already told about today ("day" or a source name). */
  public final Set<String> warned = new HashSet<>();

  /** Set when the stored file could not be read: the engine then leaves the player alone and the file is never overwritten. */
  public boolean locked;
  public boolean dirty;

  public PlayerPase(UUID id) { this.id = id; }

  public Progress progress(String seasonId) { return seasons.computeIfAbsent(seasonId, k -> new Progress()); }

  public long xp(String seasonId) {
    Progress p = seasons.get(seasonId);
    return p == null ? 0 : p.xp;
  }

  /** What a mission delivery can change (counters, XP, level events); {@link #restore} undoes it when the delivery cannot be saved. */
  public static final class Snapshot {
    private final long baseToday, finalToday;
    private final boolean dirty;
    private final Map<String, Integer> perSource, missionProgress;
    private final Set<String> missionDone, trades, warned;
    private final Map<String, long[]> xp = new LinkedHashMap<>();
    private final List<LevelEvent> events;

    private Snapshot(PlayerPase p) {
      baseToday = p.baseToday;
      finalToday = p.finalToday;
      dirty = p.dirty;
      perSource = new HashMap<>(p.perSource);
      missionProgress = new HashMap<>(p.missionProgress);
      missionDone = new HashSet<>(p.missionDone);
      trades = new HashSet<>(p.trades);
      warned = new HashSet<>(p.warned);
      events = new ArrayList<>(p.events);
      p.seasons.forEach((k, v) -> xp.put(k, new long[] {v.xp, v.extraXp}));
    }
  }

  public Snapshot snapshot() { return new Snapshot(this); }

  public void restore(Snapshot s) {
    baseToday = s.baseToday;
    finalToday = s.finalToday;
    dirty = s.dirty;
    perSource.clear();
    perSource.putAll(s.perSource);
    missionProgress.clear();
    missionProgress.putAll(s.missionProgress);
    missionDone.clear();
    missionDone.addAll(s.missionDone);
    trades.clear();
    trades.addAll(s.trades);
    warned.clear();
    warned.addAll(s.warned);
    events.clear();
    events.addAll(s.events);
    seasons.clear();
    s.xp.forEach((k, v) -> {
      Progress pr = new Progress();
      pr.xp = v[0];
      pr.extraXp = v[1];
      seasons.put(k, pr);
    });
  }

  public void clearDaily() {
    baseToday = 0;
    finalToday = 0;
    perSource.clear();
    missionProgress.clear();
    missionDone.clear();
    trades.clear();
    warned.clear();
  }
}
