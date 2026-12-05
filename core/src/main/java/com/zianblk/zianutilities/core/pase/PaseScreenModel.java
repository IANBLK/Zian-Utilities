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
  public static final int PAGE_SIZE = 7;
  public static final int MAX_REWARDS = 4;
  /** Longest text of a reward (an item id, a species, a currency). */
  public static final int MAX_TEXT = 64;

  /**
   * NONE: no reward here. FUTURE: not reached. LOCKED: paid track the player does not own. AVAILABLE: claimable. CLAIMED. REVIEW: an admin must look.
   * RETRY: a delivery was tried and could not be done (a full inventory, say): the player claims again. Only add at the end.
   */
  public enum CellState { NONE, FUTURE, LOCKED, AVAILABLE, CLAIMED, REVIEW, RETRY }

  /** ITEM (text = id, amount = count), COINS (currency, amount), POKEMON (species or empty for a random one, level), HIDDEN (a command or a loot roll: nothing is revealed). */
  public enum Kind { ITEM, COINS, POKEMON, HIDDEN, RANDOM }

  /**
   * RANDOM has no text: its {@code choices} are what the draw can give with their weights (the screen shows "?" and lists them with their chance).
   * Commands inside a random prize stay HIDDEN.
   */
  public record Reward(Kind kind, String text, long amount, List<Choice> choices, int flags, int ivMin, int ivMax) {
    /** {@code flags} of a Pokemon: the marks the card shows. */
    public static final int SHINY = 1, ALPHA = 2, LEGENDARY_ONLY = 4, LEGENDARY_NONE = 8;

    public Reward {
      choices = List.copyOf(choices);
    }

    public Reward(Kind kind, String text, long amount, List<Choice> choices) { this(kind, text, amount, choices, 0, 0, 31); }

    public Reward(Kind kind, String text, long amount) { this(kind, text, amount, List.of()); }

    public boolean has(int flag) { return (flags & flag) != 0; }
  }

  /** One possible result of a random prize and its weight. */
  public record Choice(Reward reward, int weight) {}

  /** The options of a random prize a packet carries. */
  public static final int MAX_CHOICES = PaseReward.MAX_TABLE;

  public record Cell(CellState state, List<Reward> rewards) {
    public Cell { rewards = List.copyOf(rewards); }
  }

  public record Row(int level, Cell free, Cell paid) {}

  /** {@code available} is false when the season has no valid rewards file: the cells are then empty and the screen says so. */
  public record Page(int index, int pages, boolean extra, boolean available, List<Row> rows) {}

  /** Filler entries a roulette carries for the animation at most. */
  public static final int MAX_FILLERS = 24;

  /**
   * What the roulette of an extra-level prize shows. The server already decided the prize (the planner drew it and the journal holds it) and
   * delivered it before this exists: it is only a picture. {@code fillers} are other entries of the loot table for the spinning strip, empty
   * when there is nothing to animate (the option is off, or a retry).
   */
  public record Roulette(int level, boolean delivered, Reward result, List<Reward> fillers) {
    public Roulette { fillers = List.copyOf(fillers); }
  }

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

  /**
   * The page of the level the player is on: the page that holds it, or, once every normal level is done, the extra page of the extra level in
   * progress (the current season only).
   */
  public static int myPage(PaseRules rules, int level, int extraLevels, boolean current) {
    if (!current || level < rules.levels() || rules.maxExtraLevels() == 0) return pageOfLevel(rules, level);
    int extra = Math.max(1, Math.min(rules.maxExtraLevels(), extraLevels));
    return normalPages(rules) + (extra - 1) / PAGE_SIZE;
  }

  /** The first page, in page order, with a prize waiting for this player in that season; -1 when there is none. */
  public static int firstClaimablePage(PlayerPase p, PaseRules rules, String seasonId, boolean current) {
    int best = -1, pages = pages(rules, current);
    for (Prize z : p.prizes.values()) {
      if (!z.seasonId.equals(seasonId) || z.state != Prize.State.PENDING) continue;
      int page = (z.track == Prize.Track.EXTRA ? normalPages(rules) : 0) + (Math.max(1, z.level) - 1) / PAGE_SIZE;
      if (page < pages && (best < 0 || page < best)) best = page;
    }
    return best;
  }

  /**
   * XP still missing to reach {@code row} (a normal level, or an extra level when {@code extra}), counted from where the player is: the whole
   * rest of the normal levels comes first for an extra one. Never negative.
   */
  public static long xpMissing(int levels, int xpPerLevel, int extraLevelXp, boolean extra, int row, int level, long xpInto, int extraLevels, long extraInto) {
    long normal = Math.max(0, (long) (extra ? levels : row) * xpPerLevel - ((long) level * xpPerLevel + xpInto));
    if (!extra) return normal;
    return normal + Math.max(0, (long) row * extraLevelXp - ((long) extraLevels * extraLevelXp + extraInto));
  }

  /** Prizes this player has tried to deliver and could not (they wait for another claim). */
  public static long blocked(PlayerPase p) {
    return p.prizes.values().stream().filter(PaseScreenModel::isBlocked).count();
  }

  /** Pending after a delivery that was tried and refused (not a restart resume or an admin reopening). */
  static boolean isBlocked(Prize z) {
    return z.refused();
  }

  /**
   * The roulette of a claim, or null. The first extra-level prize this claim delivered; if there is none, the first extra prize that stayed
   * pending (so the player sees it waits). {@code spin} false (option off) sends no fillers: the screen shows the prize at once.
   */
  public static Roulette roulette(PrizeClaimer.Report report, SeasonRewards rewards, boolean spin) {
    Prize pick = null;
    boolean delivered = true;
    for (Prize z : report.delivered()) if (z.track == Prize.Track.EXTRA) { pick = z; break; }
    if (pick == null) {
      delivered = false;
      for (Prize z : report.blocked()) if (z.track == Prize.Track.EXTRA && z.state == Prize.State.PENDING) { pick = z; break; }
    }
    if (pick == null) return null;
    List<Reward> fillers = new ArrayList<>();
    if (spin && delivered && rewards != null && !rewards.loot().isEmpty()) {
      var random = new java.util.SplittableRandom(pick.id.hashCode() * 31L + 7);
      for (int i = 0; i < MAX_FILLERS; i++) fillers.add(reward(rewards.loot().get(random.nextInt(rewards.loot().size())).reward()));
    }
    return new Roulette(pick.level, delivered, reward(pick.reward), fillers);
  }

  /**
   * A single card claim asked by the client: the track (0 free, 1 premium, 2 extra) and level must exist in that season, and the paid ones need the
   * premium (the extra roll only exists in the current season). Anything else is refused: the server never trusts the card the client says it clicked.
   */
  public static Prize.Track checkClaim(PaseRules rules, boolean current, boolean premiumOwned, int track, int level) {
    if (track < 0 || track >= Prize.Track.values().length) throw new IllegalArgumentException("track " + track);
    Prize.Track t = Prize.Track.values()[track];
    if (t == Prize.Track.EXTRA ? !current || level < 1 || level > rules.maxExtraLevels() : level < 1 || level > rules.levels()) throw new IllegalArgumentException("level " + level);
    if (t != Prize.Track.FREE && !premiumOwned) throw new IllegalArgumentException("premium required");
    return t;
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
    boolean retry = prizes.stream().anyMatch(PaseScreenModel::isBlocked);
    return new Cell(pending ? (retry ? CellState.RETRY : CellState.AVAILABLE) : review ? CellState.REVIEW : delivered ? CellState.CLAIMED : CellState.AVAILABLE, rewards);
  }

  private static List<Reward> compact(List<PaseReward> list) {
    List<Reward> out = new ArrayList<>();
    for (PaseReward r : list) {
      if (out.size() >= MAX_REWARDS) break;
      out.add(reward(r));
    }
    return out;
  }

  /** One reward as the screen gets it: a command is never revealed. */
  public static Reward reward(PaseReward r) {
    return switch (r.kind()) {
      case ITEM -> new Reward(Kind.ITEM, cut(r.item()), r.count());
      case COINS -> new Reward(Kind.COINS, cut(r.currency()), r.amount());
      case POKEMON -> {
        var k = r.pokemon();
        int flags = (k.shiny() ? Reward.SHINY : 0) | (k.alpha() ? Reward.ALPHA : 0) | (k.legendary() == PaseReward.Legendary.ONLY ? Reward.LEGENDARY_ONLY : 0) | (k.legendary() == PaseReward.Legendary.NONE ? Reward.LEGENDARY_NONE : 0);
        yield new Reward(Kind.POKEMON, k.species() == null ? "" : cut(k.species()), k.level(), List.of(), flags, k.ivs() >= 0 ? k.ivs() : k.ivMin(), k.ivs() >= 0 ? k.ivs() : k.ivMax());
      }
      case COMMAND -> new Reward(Kind.HIDDEN, "", 0);
      case RANDOM -> {
        List<Choice> choices = new ArrayList<>();
        for (LootTable.Entry e : r.table()) if (e.enabled() && choices.size() < MAX_CHOICES) choices.add(new Choice(reward(e.reward()), e.weight()));
        yield new Reward(Kind.RANDOM, "", choices.size(), choices);
      }
    };
  }

  private static String cut(String s) { return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s; }

  /** Seconds until the next daily reset: the next time the reset hour comes in the pass zone. */
  public static long secondsToReset(PaseRules rules, Instant now) {
    var zoned = now.atZone(rules.zone());
    var next = zoned.toLocalDate().atTime(rules.resetTime()).atZone(rules.zone());
    if (!next.toInstant().isAfter(now)) next = zoned.toLocalDate().plusDays(1).atTime(rules.resetTime()).atZone(rules.zone());
    return Math.max(0, next.toInstant().getEpochSecond() - now.getEpochSecond());
  }

  /** Seconds until the next weekly reset: the next time the reset day comes at the reset hour in the pass zone. */
  public static long secondsToWeeklyReset(PaseRules rules, Instant now) {
    var zoned = now.atZone(rules.zone());
    var next = zoned.toLocalDate().atTime(rules.resetTime()).atZone(rules.zone()).with(java.time.temporal.TemporalAdjusters.nextOrSame(rules.weekly().resetDay()));
    if (!next.toInstant().isAfter(now)) next = next.plusWeeks(1);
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
