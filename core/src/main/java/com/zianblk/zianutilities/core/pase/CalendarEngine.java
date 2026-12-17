package com.zianblk.zianutilities.core.pase;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The rules of the connection calendar, with no Minecraft: one claim per game day; with the streak mode a whole missed game day (the server being alive) sends the player
 * back to day 1, without it the next claim just gives the next day; after the last day a new cycle starts at day 1 (or the calendar holds, if configured). A claim writes the claimed day and its prizes together;
 * the caller saves that before anything is given, and {@link #revert} undoes it when the save fails.
 */
public final class CalendarEngine {
  public static final String SEASON_PREFIX = "calendario-";
  /** Most prizes a day may carry on the screen (the same as a pass card). */
  public static final int MAX_REWARDS = PaseScreenModel.MAX_REWARDS;

  private CalendarEngine() {}

  public static String seasonId(int cycle) { return SEASON_PREFIX + cycle; }

  /** The extra prizes of the raids (their own journal, same safe delivery): they belong to no season either. */
  public static final String RAID_PREFIX = "raidextra-";

  /** The prizes of the slot machines (their own journal, same safe delivery). */
  public static final String SLOT_PREFIX = "tragaperras-";

  /** True for a prize that is not of a pass season (the calendar's, a raid's or a slot machine's): it needs no season file and is never pruned with the pass. */
  public static boolean isCalendarPrize(Prize z) { return z.seasonId.startsWith(SEASON_PREFIX) || z.seasonId.startsWith(RAID_PREFIX) || z.seasonId.startsWith(SLOT_PREFIX); }

  /** The game day of an instant: the calendar day in the pass zone, moved back by the reset time (same rule as the pass). */
  public static String dayOf(PaseRules rules, Instant now) {
    var local = now.atZone(rules.zone()).toLocalDateTime();
    LocalDate day = local.minusHours(rules.resetTime().getHour()).minusMinutes(rules.resetTime().getMinute()).toLocalDate();
    return day.toString();
  }

  /**
   * True when the streak mode is on and the player let a whole game day pass, in which the server was alive, without claiming. A day the server
   * was off never breaks anybody's streak; a gap longer than the {@link #ALIVE_DAYS} remembered is taken as broken.
   */
  public static boolean broken(PlayerCalendar c, CalendarConfig cfg, String today, java.util.Set<String> alive) {
    if (!cfg.streak() || c.lastDay.isEmpty() || c.lastDay.equals(today)) return false;
    LocalDate last = LocalDate.parse(c.lastDay), now = LocalDate.parse(today);
    if (!last.isBefore(now)) return false;
    if (last.plusDays(ALIVE_DAYS).isBefore(now)) return true;
    for (LocalDate d = last.plusDays(1); d.isBefore(now); d = d.plusDays(1)) if (alive.contains(d.toString())) return true;
    return false;
  }

  /** Game days the server is remembered alive. */
  public static final int ALIVE_DAYS = 60;

  /**
   * {cycle, last claimed day, 1 if the streak was lost}: where the player really is. A lost streak, or a finished cycle on the next game day (with
   * {@code hold} off), starts a new cycle at day 1 (a new number, so nothing already given is given twice and nothing pending is lost).
   */
  public static int[] position(PlayerCalendar c, CalendarConfig cfg, String today, java.util.Set<String> alive) {
    /* A finished calendar that holds stays finished: neither a lost streak nor a new day opens a new cycle (only the admin does). */
    if (c.claimed >= cfg.cycleDays() && cfg.hold()) return new int[] {c.cycle, c.claimed, 0};
    if (broken(c, cfg, today, alive)) return new int[] {c.cycle + 1, 0, 1};
    if (c.claimed >= cfg.cycleDays() && c.lastDay.compareTo(today) < 0) return new int[] {c.cycle + 1, 0, 0};
    return new int[] {c.cycle, c.claimed, 0};
  }

  /** Minutes online today (0 on another day). */
  public static int onlineMinutes(PlayerCalendar c, String today) { return today.equals(c.onlineDay) ? c.onlineSeconds / 60 : 0; }

  /** Adds online seconds to today; returns true when a whole minute was crossed (worth saving). */
  public static boolean addOnline(PlayerCalendar c, String today, int seconds) {
    if (!today.equals(c.onlineDay)) {
      c.onlineDay = today;
      c.onlineSeconds = 0;
    }
    int before = c.onlineSeconds / 60;
    c.onlineSeconds = (int) Math.min(86_400L, (long) c.onlineSeconds + seconds);
    return c.onlineSeconds / 60 != before;
  }

  public enum Status { OK, DISABLED, LOCKED, ALREADY, TOO_SOON, COMPLETED }

  /** {@code added} are the prizes this claim created; {@code previous} what {@link #revert} puts back. */
  public record Result(Status status, int day, int minutesLeft, List<Prize> added, int[] previous, String previousDay, boolean streakLost) {
    public boolean ok() { return status == Status.OK; }
  }

  private static Result no(Status s, int day, int left) { return new Result(s, day, left, List.of(), null, "", false); }

  /** Claims today's day. On OK the state and the new prizes are already in {@code c} (not saved, not delivered). */
  public static Result claim(PlayerCalendar c, CalendarConfig cfg, String today, long nowMillis, java.util.Set<String> alive) {
    if (c.locked()) return no(Status.LOCKED, 0, 0);
    if (!cfg.enabled()) return no(Status.DISABLED, 0, 0);
    /* A last claim dated after today (the clock went back) is also "already claimed": nobody claims twice because of a clock change. */
    if (today.equals(c.lastDay) || c.lastDay.compareTo(today) > 0) return no(Status.ALREADY, c.claimed, 0);
    int[] pos = position(c, cfg, today, alive);
    if (pos[1] >= cfg.cycleDays()) return no(Status.COMPLETED, c.claimed, 0);
    int online = onlineMinutes(c, today);
    if (online < cfg.minOnlineMinutes()) return no(Status.TOO_SOON, pos[1] + 1, cfg.minOnlineMinutes() - online);
    int[] before = {c.cycle, c.claimed, c.streak};
    String beforeDay = c.lastDay;
    if (pos[2] == 1) c.streak = 0;
    c.cycle = pos[0];
    c.claimed = pos[1];
    int day = c.claimed + 1;
    List<PaseReward> rewards = cfg.rewardsOf(day);
    String season = seasonId(c.cycle);
    List<Prize> added = new ArrayList<>();
    java.util.Set<String> existing = new java.util.HashSet<>(c.journal.prizes.keySet());
    PrizePlanner.add(c.journal, season, Prize.Track.FREE, day, rewards, nowMillis, Long.MAX_VALUE);
    for (Prize z : c.journal.prizes.values()) if (!existing.contains(z.id)) added.add(z);
    c.claimed = day;
    c.streak++;
    c.lossTold = false;
    c.lastDay = today;
    c.markDirty();
    return new Result(Status.OK, day, 0, added, before, beforeDay, pos[2] == 1);
  }

  /** The claim could not be saved: puts the state back and drops the prizes it created. */
  public static void revert(PlayerCalendar c, Result r) {
    if (!r.ok()) return;
    for (Prize z : r.added()) c.journal.prizes.remove(z.id);
    c.cycle = r.previous()[0];
    c.claimed = r.previous()[1];
    c.streak = r.previous()[2];
    c.lastDay = r.previousDay();
  }

  /** Admin: the next claim gives {@code day}. A new cycle number is used so the prizes of a day already given are not mistaken for this one. */
  public static void setDay(PlayerCalendar c, int day) {
    c.cycle++;
    c.claimed = day - 1;
    c.streak = day - 1;
    c.lastDay = "";
    c.markDirty();
  }

  /** Admin: starts over at day 1, the same day if it was claimed today. */
  public static void reset(PlayerCalendar c) {
    setDay(c, 1);
    c.streak = 0;
  }

  /** Delivered prizes of earlier cycles are forgotten (the cycle number never repeats, so nothing can be planned again); pending ones stay. */
  public static void prune(PlayerCalendar c) {
    String keep = seasonId(c.cycle);
    if (c.journal.prizes.values().removeIf(z -> z.state == Prize.State.DELIVERED && z.seasonId.startsWith(SEASON_PREFIX) && !z.seasonId.equals(keep))) c.markDirty();
  }

  /** The prize that matters most of a day first (the one with the id "big" or "pokemon", else the first): the screen shows its icon and name, the rest as "+N". */
  public static List<PaseReward> mainFirst(List<PaseReward> rewards) {
    int main = 0;
    for (int i = 0; i < rewards.size(); i++) {
      String id = rewards.get(i).id();
      if ("big".equals(id) || "pokemon".equals(id)) {
        main = i;
        break;
      }
    }
    if (main == 0) return rewards;
    List<PaseReward> out = new ArrayList<>(rewards);
    out.add(0, out.remove(main));
    return out;
  }

  public enum SlotState { CLAIMED, PENDING, REVIEW, TODAY, WAITING, NEXT, FUTURE }

  public record Slot(int day, SlotState state, boolean big, List<PaseReward> rewards) {}

  /** {@code canClaim}: pressing the button now would claim. {@code minutesLeft}: online minutes still missing today. */
  public record View(int cycleDays, int cycle, int claimed, boolean claimedToday, boolean canClaim, int minutesLeft, int minRequired, int pending, int review, int streak, boolean streakOn,
      boolean streakLost, boolean completed, List<Slot> slots) {}

  public static View view(PlayerCalendar c, CalendarConfig cfg, String today, java.util.Set<String> alive) {
    int[] pos = position(c, cfg, today, alive);
    int claimed = pos[1];
    boolean claimedToday = c.lastDay.compareTo(today) >= 0 && !c.lastDay.isEmpty();
    int online = onlineMinutes(c, today), left = Math.max(0, cfg.minOnlineMinutes() - online);
    boolean completed = claimed >= cfg.cycleDays() && cfg.hold();
    boolean can = cfg.enabled() && !claimedToday && left == 0 && !c.locked() && !completed;
    String season = seasonId(pos[0]);
    List<Slot> slots = new ArrayList<>();
    int pending = 0, review = 0;
    for (Prize z : c.journal.prizes.values()) {
      if (z.state == Prize.State.PENDING) pending++;
      else if (z.state == Prize.State.UNCERTAIN || z.state == Prize.State.DELIVERING) review++;
    }
    for (int d = 1; d <= cfg.cycleDays(); d++) {
      SlotState st;
      if (d <= claimed) {
        st = SlotState.CLAIMED;
        for (Prize z : c.journal.prizes.values()) {
          if (!z.seasonId.equals(season) || z.level != d) continue;
          if (z.state == Prize.State.PENDING) st = SlotState.PENDING;
          else if ((z.state == Prize.State.UNCERTAIN || z.state == Prize.State.DELIVERING) && st != SlotState.PENDING) st = SlotState.REVIEW;
        }
      } else if (d == claimed + 1) st = claimedToday ? SlotState.NEXT : can ? SlotState.TODAY : SlotState.WAITING;
      else st = SlotState.FUTURE;
      List<PaseReward> rewards = mainFirst(cfg.rewardsOf(d));
      slots.add(new Slot(d, st, cfg.isBig(d), rewards.size() > MAX_REWARDS ? rewards.subList(0, MAX_REWARDS) : rewards));
    }
    return new View(cfg.cycleDays(), pos[0], claimed, claimedToday, can, left, cfg.minOnlineMinutes(), pending, review, pos[2] == 1 ? 0 : c.streak, cfg.streak(), pos[2] == 1, completed, List.copyOf(slots));
  }
}
