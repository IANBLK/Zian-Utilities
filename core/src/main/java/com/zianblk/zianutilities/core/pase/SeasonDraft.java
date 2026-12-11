package com.zianblk.zianutilities.core.pase;

import com.zianblk.zianutilities.core.config.WeightedList;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.config.WeightedList.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/**
 * What an OP is editing: the rewards of one season as editable lists (free and paid track of each level, and the loot table of the
 * extra levels). Nothing here touches the file: the server validates the draft and saves it. Changing a draft never changes a Prize
 * already planned for a player (a Prize carries its own copy of the reward).
 */
public final class SeasonDraft {
  public enum Track { FREE, PREMIUM, LOOT }

  /** Same limit as the pass screen cell: more rewards in one level would not be shown. */
  public static final int MAX_PER_LEVEL = PaseScreenModel.MAX_REWARDS, MAX_LOOT = 200;

  public record Located(Track track, int level, Problem problem) {}

  private final int levelCap, levels, extraEvery;
  private final Map<Integer, WeightedList<PaseReward>> free = new TreeMap<>(), premium = new TreeMap<>();
  private final WeightedList<PaseReward> loot;
  private final List<String> changes = new ArrayList<>();

  private SeasonDraft(int levelCap, int levels, int extraEvery, WeightedList<PaseReward> loot) {
    this.levelCap = levelCap;
    this.levels = levels;
    this.extraEvery = extraEvery;
    this.loot = loot;
  }

  /** Draft of a season whose pass has the Pokemon level cap of the file ({@code levelCap}) and as many levels as the file's cap (tests only). */
  public static SeasonDraft of(SeasonRewards s) { return of(s, s.levelCap()); }

  /** {@code passLevels} is the length of the pass (the configured levels); {@code SeasonRewards.levelCap} is the Pokemon level cap, a different thing. */
  public static SeasonDraft of(SeasonRewards s, int passLevels) {
    List<Row<PaseReward>> entries = new ArrayList<>();
    for (LootTable.Entry e : s.loot()) entries.add(new Row<>(e.reward().kind().name().toLowerCase(java.util.Locale.ROOT), e.weight(), e.enabled(), 0, 0, e.reward()));
    SeasonDraft d = new SeasonDraft(s.levelCap(), passLevels, s.extraEvery(), new WeightedList<>(true, entries));
    s.levels().forEach((n, lv) -> {
      d.free.put(n, rows(lv.free()));
      d.premium.put(n, rows(lv.premium()));
    });
    return d;
  }

  private static WeightedList<PaseReward> rows(List<PaseReward> rewards) {
    List<Row<PaseReward>> out = new ArrayList<>();
    for (PaseReward r : rewards) out.add(row(r, 1));
    return new WeightedList<>(false, out);
  }

  private static Row<PaseReward> row(PaseReward r, int weight) { return new Row<>(r.kind().name().toLowerCase(java.util.Locale.ROOT), weight, true, 0, 0, r); }

  /** How many levels the pass has (the editor shows and accepts 1 to this). */
  public int levelCap() { return levels; }

  public int extraEvery() { return extraEvery; }

  /** The list of a track; a level without rewards gets an empty one. The loot table ignores {@code level}. */
  public WeightedList<PaseReward> list(Track track, int level) {
    if (track == Track.LOOT) return loot;
    return (track == Track.FREE ? free : premium).computeIfAbsent(level, n -> new WeightedList<>(false, List.of()));
  }

  /** What was done in this draft, one short text per change (the summary of the change log). */
  public List<String> changes() { return List.copyOf(changes); }

  private boolean valid(Track track, int level) { return track == Track.LOOT || (level >= 1 && level <= levels); }

  private String where(Track track, int level) { return track == Track.LOOT ? "loot" : track.name().toLowerCase(java.util.Locale.ROOT) + " " + level; }

  /** Adds a reward at the end of the list; a level reward gets a new unique id (it is part of the prize id). False when the list is full or the level does not exist. */
  public boolean add(Track track, int level, PaseReward reward, int weight) {
    if (!valid(track, level) || (track == Track.LOOT && reward.kind() == PaseReward.Kind.RANDOM)) return false;
    var list = list(track, level);
    if (list.size() >= (track == Track.LOOT ? MAX_LOOT : MAX_PER_LEVEL)) return false;
    list.add(row(track == Track.LOOT ? reward.withId(null) : reward.withId(newId(list)), weight));
    changes.add("añadir " + where(track, level) + " " + describe(reward));
    return true;
  }

  public boolean remove(Track track, int level, int index) {
    if (!valid(track, level) || index < 0 || index >= list(track, level).size()) return false;
    changes.add("quitar " + where(track, level) + " " + describe(list(track, level).get(index).payload()));
    return list(track, level).remove(index);
  }

  public boolean move(Track track, int level, int index, int delta) {
    if (!valid(track, level)) return false;
    boolean moved = list(track, level).move(index, delta);
    if (moved) changes.add("mover " + where(track, level) + " fila " + (index + 1));
    return moved;
  }

  /** Loot table only. */
  public boolean setWeight(int index, int weight) {
    if (index < 0 || index >= loot.size()) return false;
    loot.set(index, loot.get(index).withWeight(weight));
    changes.add("peso loot fila " + (index + 1) + " = " + weight);
    return true;
  }

  /** Loot table only. */
  public boolean setActive(int index, boolean active) {
    if (index < 0 || index >= loot.size()) return false;
    loot.set(index, loot.get(index).withActive(active));
    changes.add((active ? "activar" : "desactivar") + " loot fila " + (index + 1));
    return true;
  }

  /** Items and coins: a new count or amount (kept as it is when the reward has none or the value is out of range). */
  public boolean setQuantity(Track track, int level, int index, long quantity) {
    if (!valid(track, level) || index < 0 || index >= list(track, level).size()) return false;
    Row<PaseReward> row = list(track, level).get(index);
    PaseReward r = row.payload();
    if (quantity < 1 || quantity > Integer.MAX_VALUE) return false;
    try {
      PaseReward next = switch (r.kind()) {
        case ITEM -> PaseReward.item(r.item(), (int) quantity, r.components()).withId(r.id()).withAddedAt(r.addedAt());
        case COINS -> PaseReward.coins(r.currency(), quantity).withId(r.id()).withAddedAt(r.addedAt());
        default -> null;
      };
      if (next == null) return false;
      list(track, level).set(index, row.withPayload(next));
      changes.add("cantidad " + where(track, level) + " fila " + (index + 1) + " = " + quantity);
      return true;
    } catch (PaseDataException outOfRange) {
      return false;
    }
  }

  private static String describe(PaseReward r) {
    return switch (r.kind()) {
      case ITEM -> r.item() + " x" + r.count();
      case COINS -> r.currency() + " x" + r.amount();
      case COMMAND -> "comando";
      case POKEMON -> "pokemon";
      case RANDOM -> "premio aleatorio";
    };
  }

  private static String newId(WeightedList<PaseReward> list) {
    var random = ThreadLocalRandom.current();
    while (true) {
      String id = "e" + Long.toString(random.nextLong(36L * 36 * 36 * 36 * 36, 36L * 36 * 36 * 36 * 36 * 36), 36);
      boolean used = false;
      for (Row<PaseReward> r : list.rows()) used |= id.equals(r.payload().id());
      if (!used) return id;
    }
  }

  /** Every problem of the draft with where it is; empty means it can be saved. {@code check} reports the problem of one reward (null = fine). */
  public List<Located> validate(Function<PaseReward, Problem> check) {
    List<Located> out = new ArrayList<>();
    free.forEach((n, l) -> l.validate(r -> check.apply(r.payload())).forEach(p -> out.add(new Located(Track.FREE, n, p))));
    premium.forEach((n, l) -> l.validate(r -> check.apply(r.payload())).forEach(p -> out.add(new Located(Track.PREMIUM, n, p))));
    loot.validate(r -> check.apply(r.payload())).forEach(p -> out.add(new Located(Track.LOOT, 0, p)));
    return out;
  }

  /** The season to write. Call only when {@link #validate} found nothing. */
  public SeasonRewards toRewards() {
    Map<Integer, SeasonRewards.Level> levels = new TreeMap<>();
    Map<Integer, Boolean> numbers = new HashMap<>();
    free.keySet().forEach(n -> numbers.put(n, true));
    premium.keySet().forEach(n -> numbers.put(n, true));
    for (int n : numbers.keySet()) levels.put(n, new SeasonRewards.Level(payloads(free.get(n)), payloads(premium.get(n))));
    List<LootTable.Entry> entries = new ArrayList<>();
    for (Row<PaseReward> r : loot.rows()) entries.add(new LootTable.Entry(r.weight(), r.payload(), r.active()));
    return new SeasonRewards(levelCap, levels, extraEvery, entries);
  }

  private static List<PaseReward> payloads(WeightedList<PaseReward> l) {
    List<PaseReward> out = new ArrayList<>();
    if (l != null) for (Row<PaseReward> r : l.rows()) out.add(r.payload());
    return out;
  }
}
