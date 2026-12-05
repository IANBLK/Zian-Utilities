package com.zianblk.zianutilities.core.pase;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The missions already drawn for a day and a week, kept as they were drawn. The draw is a function of the date and the pool, so without
 * this a change of the pool in the middle of a day would reshuffle everybody's missions (and a deleted mission would disappear with the
 * progress made on it). The module pins the current day and week before it swaps the rules; the pinned set (with the full mission, so
 * deleting or editing it later changes nothing) stays until the next reset, and the new pool is used from the next draw.
 */
public final class BoardPins {
  private final Map<LocalDate, List<MissionDef>> days = new TreeMap<>(), weeks = new TreeMap<>();

  public synchronized List<MissionDef> day(LocalDate day) { return days.get(day); }

  public synchronized List<MissionDef> week(LocalDate weekStart) { return weeks.get(weekStart); }

  /** Keeps the first set pinned for a date: a second change on the same day never moves it. */
  public synchronized void pinDay(LocalDate day, List<MissionDef> board) { days.putIfAbsent(day, List.copyOf(board)); }

  public synchronized void pinWeek(LocalDate weekStart, List<MissionDef> board) { weeks.putIfAbsent(weekStart, List.copyOf(board)); }

  /** Forgets what can no longer be asked for (a pin is only read for the day or week a player's counters belong to). */
  public synchronized void prune(LocalDate today) {
    days.keySet().removeIf(d -> d.isBefore(today.minusDays(2)));
    weeks.keySet().removeIf(d -> d.isBefore(today.minusDays(16)));
  }

  public synchronized Map<LocalDate, List<MissionDef>> days() { return new TreeMap<>(days); }

  public synchronized Map<LocalDate, List<MissionDef>> weeks() { return new TreeMap<>(weeks); }

  public synchronized boolean isEmpty() { return days.isEmpty() && weeks.isEmpty(); }

  /** Restores what a file held (see the module). Entries are copied. */
  public synchronized void load(Map<LocalDate, List<MissionDef>> savedDays, Map<LocalDate, List<MissionDef>> savedWeeks) {
    days.clear();
    weeks.clear();
    savedDays.forEach((d, b) -> days.put(d, List.copyOf(new ArrayList<>(b))));
    savedWeeks.forEach((d, b) -> weeks.put(d, List.copyOf(new ArrayList<>(b))));
  }
}
