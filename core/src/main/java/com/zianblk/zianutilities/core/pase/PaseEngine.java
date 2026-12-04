package com.zianblk.zianutilities.core.pase;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The battle pass rules, with no Minecraft in it. Order of a grant: day roll, caps (day, source, boosted day), x2 inside the
 * last days of the season, then the XP fills the previous season first and the current one after; what is left past level
 * 200 becomes extra levels (current season only, at base XP, never multiplied).
 */
public final class PaseEngine {
  /** Where the per-player data lives; {@code get} creates an empty record for a new player. */
  public interface Store {
    PlayerPase get(UUID id);
  }

  /** {@code weekly}: a weekly challenge (its XP comes from the weekly cap, not the daily one). */
  public record MissionResult(MissionDef def, int progress, int target, boolean completed, GrantResult grant, boolean weekly) {
    public MissionResult(MissionDef def, int progress, int target, boolean completed, GrantResult grant) { this(def, progress, target, completed, grant, false); }

    public MissionType type() { return def.type(); }
  }

  public record MissionLine(MissionDef def, int progress, int target, int xp, boolean done) {
    public MissionType type() { return def.type(); }
  }

  /** The weekly challenges of a player: the lines, the XP earned this week and the weekly cap. */
  public record WeeklyView(List<MissionLine> lines, long xp, long cap) {}

  /** NOT_OPEN: not on today's board or already done. NOTHING: the player has none of it. CAP: today's mission XP is used up, so nothing is taken. */
  public enum DeliverStatus { DELIVERED, NOT_OPEN, NOTHING, CAP, WEEK_CAP, SAVE_FAILED, LOCKED }

  /** {@code taken} is how many items the caller must now remove; it is 0 unless the status is DELIVERED. */
  public record Delivery(DeliverStatus status, int taken, MissionResult result) {}

  public record View(
      String seasonId, int level, long xpIntoLevel, int xpPerLevel, int maxLevel, int extraLevels, int maxExtraLevels, long extraIntoLevel,
      String previousId, int previousLevel, boolean previousComplete, boolean boost, long capTotal, long capLeft, long daysLeft,
      boolean premium, List<MissionLine> missions) {}

  /** Safety bound for the level events waiting for P2 to hand out their rewards. */
  public static final int MAX_EVENTS = 1000;

  /** Where warnings go (the module points it at its log). */
  public java.util.function.Consumer<String> warn = message -> { };

  private final PaseRules rules;
  private final SeasonBook seasons;
  private final Store store;
  private final Clock clock;
  private BoardPins pins = new BoardPins();

  public PaseEngine(PaseRules rules, SeasonBook seasons, Store store, Clock clock) {
    this.rules = rules;
    this.seasons = seasons;
    this.store = store;
    this.clock = clock;
  }

  public PaseRules rules() { return rules; }

  public BoardPins pins() { return pins; }

  /** Takes over the pinned boards of the engine this one replaces (a reload), so today's and this week's missions survive it. */
  public void usePins(BoardPins previous) { this.pins = previous; }

  /** Pins today's and this week's missions as the current rules draw them. Call it on the engine that is about to be replaced. */
  public void pinNow() {
    LocalDate day = dayOf(clock.instant()), week = weekOf(clock.instant());
    pins.pinDay(day, MissionBoard.forDay(day, rules));
    pins.pinWeek(week, MissionBoard.forWeek(week, rules));
    pins.prune(day);
  }

  public SeasonBook seasons() { return seasons; }

  public Instant now() { return clock.instant(); }

  /** The game day of an instant: the calendar day in the configured zone, moved back by the reset time. */
  public LocalDate dayOf(Instant instant) {
    var local = instant.atZone(rules.zone()).toLocalDateTime();
    return local.minusHours(rules.resetTime().getHour()).minusMinutes(rules.resetTime().getMinute()).toLocalDate();
  }

  /** The first day of the game week of an instant: the last reset day (Monday by default) on or before its game day, which already counts the reset hour. */
  public LocalDate weekOf(Instant instant) {
    return dayOf(instant).with(java.time.temporal.TemporalAdjusters.previousOrSame(rules.weekly().resetDay()));
  }

  /** Moves to the next season if the current one has ended. True if it changed. */
  public boolean rollSeason() {
    return seasons.rollTo(clock.instant(), rules.seasonMonths(), rules.zone());
  }

  /** Ends the current season now and starts the next one. */
  public Season newSeason() {
    Season cur = seasons.current();
    seasons.start(Season.ofMonths("temporada-" + (cur.number() + 1), clock.instant(), rules.seasonMonths(), rules.zone()));
    return seasons.current();
  }

  private PlayerPase open(UUID id, Instant now) {
    rollSeason();
    PlayerPase p = store.get(id);
    if (p.locked) return null;
    String today = dayOf(now).toString();
    // A clock that went back never wipes a day that already counted.
    if (!p.day.isEmpty() && LocalDate.parse(p.day).isAfter(dayOf(now).plusDays(1))) {
      warn.accept("El dia guardado del pase de " + id + " (" + p.day + ") va mas de un dia por delante de hoy (" + today + "); se reinician sus contadores de hoy");
      p.day = "";
    }
    if (p.day.isEmpty() || today.compareTo(p.day) > 0) {
      p.clearDaily();
      p.day = today;
      p.dirty = true;
      Set<String> keep = Set.of(seasons.current().id(), seasons.previous() == null ? "" : seasons.previous().id());
      p.explored.keySet().removeIf(k -> !keep.contains(k));
    }
    /* Only a later week wipes the weekly counters: a clock that went back never erases a week that counted. */
    String week = weekOf(now).toString();
    /*
     * A changed reset day can move the week key back by less than a week: the saved week (and the missions drawn for it) stay, and the counters wipe once the
     * key goes past it, so every reset day boundary resets once and never twice. Only a saved week a whole week or more ahead is a clock that jumped or a hand-edited file.
     */
    if (!p.weekStart.isEmpty() && LocalDate.parse(week).plusDays(7).compareTo(LocalDate.parse(p.weekStart)) <= 0) {
      /* A saved week ahead of the current one (a clock that jumped, a hand-edited file) must not freeze the reset: it counts as the current week. */
      warn.accept("La semana guardada del pase de " + id + " (" + p.weekStart + ") va por delante de la actual (" + week + "); se trata como la actual");
      p.weekStart = week;
      p.dirty = true;
    }
    if (p.weekStart.isEmpty() || week.compareTo(p.weekStart) > 0) {
      p.clearWeekly();
      p.weekStart = week;
      p.dirty = true;
    }
    return p;
  }

  // ------------------------------------------------------------------ XP

  /** Gives base XP from a source, respecting every cap. {@code baseXp} is before the x2. */
  public GrantResult grant(UUID id, String source, int baseXp) {
    if (baseXp <= 0) return GrantResult.NOTHING;
    Instant now = clock.instant();
    PlayerPase p = open(id, now);
    if (p == null) return new GrantResult(0, GrantResult.Limit.LOCKED, List.of());
    boolean boost = rules.inBoostWindow(seasons.current(), now);
    int m = boost ? rules.boostFactor() : 1;
    long room = rules.dailyCap() - p.baseToday;
    long sourceRoom = rules.sourceCap(source) - p.perSource.getOrDefault(source, 0);
    long finalRoom = (rules.dayFinalCap(boost) - p.finalToday) / m;
    long base = Math.min(baseXp, Math.min(room, Math.min(sourceRoom, finalRoom)));
    GrantResult.Limit limit = base >= baseXp ? GrantResult.Limit.NONE
        : (sourceRoom < room && sourceRoom <= finalRoom ? GrantResult.Limit.SOURCE : GrantResult.Limit.DAY);
    if (base <= 0) return new GrantResult(0, limit, List.of(), capNotices(p, source, boost, m));
    p.baseToday += base;
    p.finalToday += base * m;
    p.perSource.merge(source, (int) base, Integer::sum);
    p.dirty = true;
    List<LevelEvent> events = new ArrayList<>();
    long applied = distribute(p, base * m, m, true, now, events);
    addEvents(p, events);
    return new GrantResult(applied, limit, List.copyOf(events), capNotices(p, source, boost, m));
  }

  /** The day cap or the cap of this source is used up: say so once per day and per cap. */
  private List<String> capNotices(PlayerPase p, String source, boolean boost, int m) {
    List<String> out = new ArrayList<>();
    if ((rules.dailyCap() - p.baseToday <= 0 || rules.dayFinalCap(boost) - p.finalToday < m) && p.warned.add("day")) out.add("day");
    if (rules.sourceCap(source) - p.perSource.getOrDefault(source, 0) <= 0 && p.warned.add(source)) out.add(source);
    if (!out.isEmpty()) p.dirty = true;
    return out;
  }

  /** Admin XP: no caps, no x2, previous season first. */
  public GrantResult adminGrant(UUID id, long xp) {
    return adminGive(id, xp, true);
  }

  /** Admin levels of the current season: n * xpPerLevel XP, no caps, no x2. */
  public GrantResult adminGiveLevels(UUID id, int levels) {
    return adminGive(id, (long) levels * rules.xpPerLevel(), false);
  }

  private GrantResult adminGive(UUID id, long xp, boolean previousFirst) {
    if (xp <= 0) return GrantResult.NOTHING;
    Instant now = clock.instant();
    PlayerPase p = open(id, now);
    if (p == null) return new GrantResult(0, GrantResult.Limit.LOCKED, List.of());
    List<LevelEvent> events = new ArrayList<>();
    long applied = distribute(p, xp, 1, previousFirst, now, events);
    addEvents(p, events);
    p.dirty = true;
    return new GrantResult(applied, GrantResult.Limit.NONE, List.copyOf(events));
  }

  /** Takes XP from the current season (extra XP first). Level events already handed out stay. */
  public long adminRemove(UUID id, long xp) {
    PlayerPase p = open(id, clock.instant());
    if (p == null || xp <= 0) return 0;
    PlayerPase.Progress pr = p.progress(seasons.current().id());
    long fromExtra = Math.min(pr.extraXp, xp);
    pr.extraXp -= fromExtra;
    long fromXp = Math.min(pr.xp, xp - fromExtra);
    pr.xp -= fromXp;
    p.dirty = true;
    return fromExtra + fromXp;
  }

  private long distribute(PlayerPase p, long finalXp, int m, boolean previousFirst, Instant now, List<LevelEvent> out) {
    long left = finalXp;
    Season prev = seasons.previous();
    if (previousFirst && prev != null) left = addNormal(p, prev.id(), left, now, out);
    left = addNormal(p, seasons.current().id(), left, now, out);
    long applied = finalXp - left;
    if (left > 0) applied += addExtra(p, seasons.current().id(), left / m, now, out);
    return applied;
  }

  private long addNormal(PlayerPase p, String seasonId, long left, Instant now, List<LevelEvent> out) {
    long take = Math.min(rules.totalXp() - p.xp(seasonId), left);
    if (take <= 0) return left;
    PlayerPase.Progress pr = p.progress(seasonId);
    long before = pr.xp / rules.xpPerLevel();
    pr.xp += take;
    for (long l = before + 1; l <= pr.xp / rules.xpPerLevel(); l++) out.add(new LevelEvent(seasonId, (int) l, false, now.toEpochMilli()));
    return left - take;
  }

  private long addExtra(PlayerPase p, String seasonId, long baseXp, Instant now, List<LevelEvent> out) {
    PlayerPase.Progress pr = p.progress(seasonId);
    long take = Math.min((long) rules.maxExtraLevels() * rules.extraLevelXp() - pr.extraXp, baseXp);
    if (take <= 0) return 0;
    long before = pr.extraXp / rules.extraLevelXp();
    pr.extraXp += take;
    for (long l = before + 1; l <= pr.extraXp / rules.extraLevelXp(); l++) out.add(new LevelEvent(seasonId, (int) l, true, now.toEpochMilli()));
    return take;
  }

  private void addEvents(PlayerPase p, List<LevelEvent> events) {
    for (LevelEvent e : events) {
      if (p.events.size() >= MAX_EVENTS) {
        warn.accept("El jugador " + p.id + " tiene " + MAX_EVENTS + " eventos de nivel sin entregar; se descartan los nuevos");
        return;
      }
      p.events.add(e);
    }
  }

  // ------------------------------------------------------------------ missions

  /** Today's set, plus any pool mission this player already started or finished today (a reload may have changed the draw). */
  private List<MissionDef> board(PlayerPase p) {
    LocalDate day = LocalDate.parse(p.day);
    List<MissionDef> pinned = pins.day(day);
    List<MissionDef> out = new ArrayList<>(pinned != null ? pinned : MissionBoard.forDay(day, rules));
    for (MissionDef d : rules.missions())
      if (out.stream().noneMatch(o -> o.id().equals(d.id())) && (p.missionProgress.containsKey(d.id()) || p.missionDone.contains(d.id()))) out.add(d);
    return out;
  }

  /** This week's challenges, plus any pool challenge this player already started or finished this week (a reload may have changed the draw). */
  /** The last week start parsed (the draw itself is cached in {@link MissionBoard#forWeek}), so the date is not parsed on every event. */
  private String weekText = "";
  private LocalDate weekDate;

  private List<MissionDef> weekBoard(PlayerPase p) {
    if (!p.weekStart.equals(weekText)) {
      weekDate = LocalDate.parse(p.weekStart);
      weekText = p.weekStart;
    }
    List<MissionDef> pinned = pins.week(weekDate);
    List<MissionDef> out = new ArrayList<>(pinned != null ? pinned : MissionBoard.forWeek(weekDate, rules));
    for (MissionDef d : rules.weekly().pool())
      if (out.stream().noneMatch(o -> o.id().equals(d.id())) && (p.weeklyProgress.containsKey(d.id()) || p.weeklyDone.contains(d.id()))) out.add(d);
    return out;
  }

  /** True if today's set has a mission of this type the player has not finished. */
  public boolean missionOpen(UUID id, MissionType type) { return missionOpen(id, type, d -> true); }

  public boolean missionOpen(UUID id, MissionType type, java.util.function.Predicate<MissionDef> matches) {
    PlayerPase p = open(id, clock.instant());
    if (p == null) return false;
    for (MissionDef d : board(p)) if (d.type() == type && !p.missionDone.contains(d.id()) && matches.test(d)) return true;
    for (MissionDef d : weekBoard(p)) if (d.type() == type && !p.weeklyDone.contains(d.id()) && matches.test(d)) return true;
    return false;
  }

  /** Counts progress on every open mission of this type that {@code matches}. {@code distinctKey} (a villager and its level, say) only counts once a day per mission. */
  public List<MissionResult> progressAll(UUID id, MissionType type, int amount, String distinctKey, java.util.function.Predicate<MissionDef> matches) {
    PlayerPase p = open(id, clock.instant());
    List<MissionResult> out = new ArrayList<>();
    if (p == null || amount <= 0 || type == MissionType.DELIVER_ITEMS) return out;
    for (MissionDef def : board(p)) {
      if (def.type() != type || !matches.test(def)) continue;
      MissionResult r = advance(p, def, amount, distinctKey);
      if (r != null) out.add(r);
    }
    for (MissionDef def : weekBoard(p)) {
      if (def.type() != type || !matches.test(def)) continue;
      MissionResult r = advanceWeekly(p, def, amount, distinctKey);
      if (r != null) out.add(r);
    }
    return out;
  }

  /** The first result of {@link #progressAll} with no filter, or null if it does not apply. */
  public MissionResult progress(UUID id, MissionType type, int amount, String distinctKey) {
    List<MissionResult> all = progressAll(id, type, amount, distinctKey, d -> true);
    return all.isEmpty() ? null : all.get(0);
  }

  private MissionResult advance(PlayerPase p, MissionDef def, int amount, String distinctKey) {
    String k = def.id();
    if (p.missionDone.contains(k)) return null;
    if (distinctKey != null && !p.trades.add(k + ":" + distinctKey)) return null;
    int now = Math.min(def.target(), p.missionProgress.getOrDefault(k, 0) + amount);
    p.missionProgress.put(k, now);
    p.dirty = true;
    if (now < def.target()) return new MissionResult(def, now, def.target(), false, GrantResult.NOTHING);
    p.missionDone.add(k);
    return new MissionResult(def, now, def.target(), true, grant(p.id, PaseRules.MISSION, def.xp()));
  }

  private MissionResult advanceWeekly(PlayerPase p, MissionDef def, int amount, String distinctKey) {
    String k = def.id();
    if (p.weeklyDone.contains(k)) return null;
    if (distinctKey != null && !p.weeklyTrades.add(k + ":" + distinctKey)) return null;
    int now = Math.min(def.target(), p.weeklyProgress.getOrDefault(k, 0) + amount);
    p.weeklyProgress.put(k, now);
    p.dirty = true;
    if (now < def.target()) return new MissionResult(def, now, def.target(), false, GrantResult.NOTHING, true);
    p.weeklyDone.add(k);
    return new MissionResult(def, now, def.target(), true, grantWeekly(p, def.xp()), true);
  }

  /**
   * XP of a weekly challenge: outside the daily cap and the mission cap, with its own cap per week. No x2: it is a decision (the boost belongs
   * to the daily XP, and a x2 on 1,000 XP challenges would double the weekly cap's worth); change it here if that ever turns around.
   * Previous season first like every other source. Reaching the weekly cap tells the player once per grant ("week").
   */
  private GrantResult grantWeekly(PlayerPase p, int xp) {
    long take = Math.min(xp, Math.max(0, rules.weekly().weeklyCap() - p.weeklyXp));
    if (take <= 0) return new GrantResult(0, GrantResult.Limit.SOURCE, List.of(), List.of("week"));
    p.weeklyXp += take;
    p.dirty = true;
    List<LevelEvent> events = new ArrayList<>();
    long applied = distribute(p, take, 1, true, clock.instant(), events);
    addEvents(p, events);
    return new GrantResult(applied, take < xp ? GrantResult.Limit.SOURCE : GrantResult.Limit.NONE, List.copyOf(events), take < xp ? List.of("week") : List.of());
  }

  /**
   * Hands in items for a delivery mission. {@code have} is how many matching items the player carries. It takes at most what is
   * missing, records the progress, saves, and only then tells the caller to remove {@code taken} items. If the save fails the
   * in-memory state goes back to what it was, so a failed delivery gives neither progress nor XP.
   */
  public Delivery deliver(UUID id, String missionId, int have, PrizeClaimer.Saver saver) {
    PlayerPase p = open(id, clock.instant());
    if (p == null) return new Delivery(DeliverStatus.LOCKED, 0, null);
    MissionDef def = null;
    for (MissionDef d : board(p)) if (d.id().equals(missionId) && d.type() == MissionType.DELIVER_ITEMS && !p.missionDone.contains(d.id())) def = d;
    MissionDef weeklyDef = null;
    if (def == null) for (MissionDef d : weekBoard(p)) if (d.id().equals(missionId) && d.type() == MissionType.DELIVER_ITEMS && !p.weeklyDone.contains(d.id())) weeklyDef = d;
    if (def == null && weeklyDef != null) return deliverWeekly(p, weeklyDef, have, saver);
    if (def == null) return new Delivery(DeliverStatus.NOT_OPEN, 0, null);
    int n = Math.min(have, def.target() - p.missionProgress.getOrDefault(def.id(), 0));
    if (n <= 0) return new Delivery(DeliverStatus.NOTHING, 0, null);
    boolean boost = rules.inBoostWindow(seasons.current(), clock.instant());
    int m = boost ? rules.boostFactor() : 1;
    if (rules.dailyCap() - p.baseToday <= 0 || rules.sourceCap(PaseRules.MISSION) - p.perSource.getOrDefault(PaseRules.MISSION, 0) <= 0
        || rules.dayFinalCap(boost) - p.finalToday < m) return new Delivery(DeliverStatus.CAP, 0, null);
    PlayerPase.Snapshot before = p.snapshot();
    MissionResult r = advance(p, def, n, null);
    try {
      saver.save(p);
    } catch (IOException | RuntimeException failure) {
      p.restore(before);
      warn.accept("No se pudo guardar la entrega de " + id + " (" + def.id() + "): " + failure);
      return new Delivery(DeliverStatus.SAVE_FAILED, 0, null);
    }
    return new Delivery(DeliverStatus.DELIVERED, n, r);
  }

  private Delivery deliverWeekly(PlayerPase p, MissionDef def, int have, PrizeClaimer.Saver saver) {
    int n = Math.min(have, def.target() - p.weeklyProgress.getOrDefault(def.id(), 0));
    if (n <= 0) return new Delivery(DeliverStatus.NOTHING, 0, null);
    if (p.weeklyXp >= rules.weekly().weeklyCap()) return new Delivery(DeliverStatus.WEEK_CAP, 0, null);
    PlayerPase.Snapshot before = p.snapshot();
    MissionResult r = advanceWeekly(p, def, n, null);
    try {
      saver.save(p);
    } catch (IOException | RuntimeException failure) {
      p.restore(before);
      warn.accept("No se pudo guardar la entrega semanal de " + p.id + " (" + def.id() + "): " + failure);
      return new Delivery(DeliverStatus.SAVE_FAILED, 0, null);
    }
    return new Delivery(DeliverStatus.DELIVERED, n, r);
  }

  /** A biome or structure seen for the first time this season; only counts (and is only marked) while an explore mission is open. */
  public List<MissionResult> explore(UUID id, String key) { return explore(id, key, d -> true); }

  public List<MissionResult> explore(UUID id, String key, java.util.function.Predicate<MissionDef> matches) {
    PlayerPase p = open(id, clock.instant());
    if (p == null || !missionOpen(id, MissionType.EXPLORE, matches)) return List.of();
    Set<String> seen = p.explored.computeIfAbsent(seasons.current().id(), s -> new LinkedHashSet<>());
    if (!seen.add(key)) return List.of();
    p.dirty = true;
    return progressAll(id, MissionType.EXPLORE, 1, null, matches);
  }

  // ------------------------------------------------------------------ views and admin

  public View view(UUID id) {
    Instant now = clock.instant();
    PlayerPase p = open(id, now);
    if (p == null) return null;
    Season cur = seasons.current();
    boolean boost = rules.inBoostWindow(cur, now);
    int m = boost ? rules.boostFactor() : 1;
    PlayerPase.Progress pr = p.seasons.getOrDefault(cur.id(), new PlayerPase.Progress());
    int per = rules.xpPerLevel();
    long capTotal = Math.min((long) rules.dailyCap() * m, rules.dayFinalCap(boost));
    long capLeft = Math.max(0, Math.min((rules.dailyCap() - p.baseToday) * m, rules.dayFinalCap(boost) - p.finalToday));
    Season prev = seasons.previous();
    long prevXp = prev == null ? 0 : p.xp(prev.id());
    List<MissionLine> lines = new ArrayList<>();
    for (MissionDef d : board(p))
      lines.add(new MissionLine(d, p.missionProgress.getOrDefault(d.id(), 0), d.target(), d.xp(), p.missionDone.contains(d.id())));
    long days = Math.max(0, (Duration.between(now, cur.end()).toHours() + 23) / 24);
    return new View(cur.id(), (int) (pr.xp / per), pr.xp % per, per, rules.levels(), (int) (pr.extraXp / rules.extraLevelXp()), rules.maxExtraLevels(),
        pr.extraXp % rules.extraLevelXp(), prev == null ? null : prev.id(), (int) (prevXp / per), prevXp >= rules.totalXp(), boost, capTotal, capLeft, days,
        p.premium.contains(cur.id()), List.copyOf(lines));
  }

  /** The weekly challenges of a player right now, or null if the player's file is locked. */
  public WeeklyView weekly(UUID id) {
    PlayerPase p = open(id, clock.instant());
    if (p == null) return null;
    List<MissionLine> lines = new ArrayList<>();
    for (MissionDef d : weekBoard(p))
      lines.add(new MissionLine(d, p.weeklyProgress.getOrDefault(d.id(), 0), d.target(), d.xp(), p.weeklyDone.contains(d.id())));
    return new WeeklyView(List.copyOf(lines), p.weeklyXp, rules.weekly().weeklyCap());
  }

  /** Marks the paid track of a season. P2 calls this from the Tebex command. */
  public boolean setPremium(UUID id, String seasonId, boolean value) {
    PlayerPase p = open(id, clock.instant());
    if (p == null) return false;
    boolean changed = value ? p.premium.add(seasonId) : p.premium.remove(seasonId);
    if (value) p.premiumSince.putIfAbsent(seasonId, clock.millis());
    else p.premiumSince.remove(seasonId);
    p.dirty |= changed;
    return changed;
  }

  /** Level events waiting for their reward; P2 drains them after delivering. */
  public List<LevelEvent> pendingEvents(UUID id) {
    return List.copyOf(store.get(id).events);
  }

  /** Clears today's caps, mission progress, trades and the explored list of the current season. */
  public void resetDaily(UUID id) {
    PlayerPase p = open(id, clock.instant());
    if (p == null) return;
    p.clearDaily();
    p.explored.remove(seasons.current().id());
    p.dirty = true;
  }
}
