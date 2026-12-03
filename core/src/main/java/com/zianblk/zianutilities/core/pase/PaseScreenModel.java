package com.zianblk.zianutilities.core.pase;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What the pass screen shows, with no Minecraft and no drawing: the levels are cut in pages of {@link #PAGE_SIZE} (the
 * normal levels first, then the extra ones of the current season) and every cell is a compact state plus at most
 * {@link #MAX_REWARDS} rewards, so a packet never carries the 200 levels, and never a command or NBT.
 */
public final class PaseScreenModel {
  public static final int PAGE_SIZE = 10;
  public static final int MAX_REWARDS = 4;
  /** Longest text of a reward (an item id, a species, a currency). */
  public static final int MAX_TEXT = 64;

  /** NONE: no reward here. FUTURE: not reached. LOCKED: paid track the player does not own. AVAILABLE: claimable. CLAIMED. REVIEW: an admin must look. */
  public enum CellState { NONE, FUTURE, LOCKED, AVAILABLE, CLAIMED, REVIEW }

  /** ITEM (text = id, amount = count), COINS (currency, amount), POKEMON (species or empty for a random one, level), HIDDEN (a command or a loot roll: nothing is revealed). */
  public enum Kind { ITEM, COINS, POKEMON, HIDDEN }

  public record Reward(Kind kind, String text, long amount) {}

  public record Cell(CellState state, List<Reward> rewards) {
    public Cell { rewards = List.copyOf(rewards); }
  }

  public record Row(int level, Cell free, Cell paid) {}

  /** {@code available} is false when the season has no valid rewards file: the cells are then empty and the screen says so. */
  public record Page(int index, int pages, boolean extra, boolean available, List<Row> rows) {}

  private PaseScreenModel() {}

  public static int normalPages(PaseRules rules) { return Math.ceilDiv(rules.levels(), PAGE_SIZE); }

  /** Pages of a season: the previous one has no extra levels. */
  public static int pages(PaseRules rules, boolean current) {
    return normalPages(rules) + (current ? Math.ceilDiv(rules.maxExtraLevels(), PAGE_SIZE) : 0);
  }

  /** The page that holds the level the player is working on. */
  public static int pageOfLevel(PaseRules rules, int level) {
    return Math.max(0, Math.min(normalPages(rules) - 1, (Math.max(1, level) - 1) / PAGE_SIZE));
  }

  /** A page asked by the client: anything outside the range is refused, never clamped silently. */
  public static int checkPage(int page, int pages) {
    if (page < 0 || page >= pages) throw new IllegalArgumentException("page " + page);
    return page;
  }

  public static Page page(PlayerPase p, PaseRules rules, SeasonRewards rewards, String seasonId, boolean current, int page) {
    int pages = pages(rules, current);
    checkPage(page, pages);
    boolean extra = page >= normalPages(rules);
    int first = (extra ? page - normalPages(rules) : page) * PAGE_SIZE + 1;
    int last = Math.min(first + PAGE_SIZE - 1, extra ? rules.maxExtraLevels() : rules.levels());
    PlayerPase.Progress pr = p.seasons.get(seasonId);
    long reached = pr == null ? 0 : extra ? pr.extraXp / rules.extraLevelXp() : Math.min(rules.levels(), pr.xp / rules.xpPerLevel());
    boolean premium = p.premium.contains(seasonId);
    Prize.Track freeTrack = Prize.Track.FREE, paidTrack = extra ? Prize.Track.EXTRA : Prize.Track.PREMIUM;
    Map<String, List<Prize>> byLevel = new java.util.HashMap<>();
    for (Prize z : p.prizes.values()) if (z.seasonId.equals(seasonId) && z.level >= first && z.level <= last) byLevel.computeIfAbsent(z.track + "|" + z.level, k -> new ArrayList<>()).add(z);
    List<Row> rows = new ArrayList<>();
    for (int level = first; level <= last; level++) {
      Cell free;
      Cell paid;
      if (extra) {
        free = new Cell(CellState.NONE, List.of());
        boolean roll = rewards != null && level % rewards.extraEvery() == 0;
        paid = roll ? cell(p, seasonId, paidTrack, level, List.of(new Reward(Kind.HIDDEN, "", 0)), level <= reached, premium, byLevel) : new Cell(CellState.NONE, List.of());
      } else {
        SeasonRewards.Level entry = rewards == null ? null : rewards.level(level);
        free = cell(p, seasonId, freeTrack, level, entry == null ? List.of() : compact(entry.free()), level <= reached, true, byLevel);
        paid = cell(p, seasonId, paidTrack, level, entry == null ? List.of() : compact(entry.premium()), level <= reached, premium, byLevel);
      }
      rows.add(new Row(level, free, paid));
    }
    return new Page(page, pages, extra, rewards != null, List.copyOf(rows));
  }

  private static Cell cell(PlayerPase p, String seasonId, Prize.Track track, int level, List<Reward> rewards, boolean reached, boolean owned, Map<String, List<Prize>> byLevel) {
    if (rewards.isEmpty()) return new Cell(CellState.NONE, rewards);
    if (!owned) return new Cell(CellState.LOCKED, rewards);
    if (!reached) return new Cell(CellState.FUTURE, rewards);
    List<Prize> prizes = byLevel.getOrDefault(track + "|" + level, List.of());
    if (prizes.isEmpty()) return new Cell(p.legacyLevels.contains(Prize.levelKey(seasonId, track, level)) ? CellState.CLAIMED : CellState.AVAILABLE, rewards);
    boolean pending = false, review = false, delivered = true;
    for (Prize z : prizes) {
      pending |= z.state == Prize.State.PENDING;
      review |= z.state == Prize.State.UNCERTAIN || z.state == Prize.State.DELIVERING;
      delivered &= z.state == Prize.State.DELIVERED;
    }
    return new Cell(pending ? CellState.AVAILABLE : review ? CellState.REVIEW : delivered ? CellState.CLAIMED : CellState.AVAILABLE, rewards);
  }

  private static List<Reward> compact(List<PaseReward> list) {
    List<Reward> out = new ArrayList<>();
    for (PaseReward r : list) {
      if (out.size() >= MAX_REWARDS) break;
      out.add(switch (r.kind()) {
        case ITEM -> new Reward(Kind.ITEM, cut(r.item()), r.count());
        case COINS -> new Reward(Kind.COINS, cut(r.currency()), r.amount());
        case POKEMON -> new Reward(Kind.POKEMON, r.pokemon().species() == null ? "" : cut(r.pokemon().species()), r.pokemon().level());
        case COMMAND -> new Reward(Kind.HIDDEN, "", 0);
      });
    }
    return out;
  }

  private static String cut(String s) { return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s; }

  /** Seconds until the next daily reset: the next time the reset hour comes in the pass zone. */
  public static long secondsToReset(PaseRules rules, Instant now) {
    var zoned = now.atZone(rules.zone());
    var next = zoned.toLocalDate().atTime(rules.resetTime()).atZone(rules.zone());
    if (!next.toInstant().isAfter(now)) next = zoned.toLocalDate().plusDays(1).atTime(rules.resetTime()).atZone(rules.zone());
    return Math.max(0, next.toInstant().getEpochSecond() - now.getEpochSecond());
  }

  /** Cells claimable now (the button is enabled when this is above zero). */
  public static long claimable(PlayerPase p) { return PrizePlanner.pending(p); }

  /** The previous season is offered while it is not completed or still has prizes waiting. */
  public static boolean previousOffered(PlayerPase p, PaseRules rules, Season previous) {
    if (previous == null) return false;
    if (p.xp(previous.id()) < rules.totalXp()) return true;
    return p.prizes.values().stream().anyMatch(z -> z.seasonId.equals(previous.id()) && z.state == Prize.State.PENDING);
  }
}
