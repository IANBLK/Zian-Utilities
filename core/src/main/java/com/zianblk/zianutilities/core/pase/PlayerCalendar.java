package com.zianblk.zianutilities.core.pase;

import java.util.UUID;

/**
 * What is stored about one player's calendar: the cycle number, the last day of the cycle claimed (0 = none), the game day of the last
 * claim, today's online seconds, and the delivery journal (a {@link PlayerPase} used only for its prizes, so the same safe journal as the pass runs).
 */
public final class PlayerCalendar {
  public final UUID id;
  public int cycle = 1;
  public int claimed;
  /** Claims in a row (only meaningful with the streak mode on). */
  public int streak;
  public String lastDay = "";
  public String onlineDay = "";
  public int onlineSeconds;
  public final PlayerPase journal;

  public PlayerCalendar(UUID id) {
    this.id = id;
    this.journal = new PlayerPase(id);
  }

  public boolean locked() { return journal.locked; }

  public boolean dirty() { return journal.dirty; }

  public void markDirty() { journal.dirty = true; }
}
