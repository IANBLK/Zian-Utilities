package com.zianblk.zianutilities.core.tragaperras;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The payment journal of one player. A spin is written as DEBIT_PENDING BEFORE anything is taken; only after the payment is certain does it become
 * PAID (the prize is then created in the prize journal with the spin id, so it can exist once) or REJECTED (nothing was taken). A crash while
 * DEBIT_PENDING means nobody knows whether the payment went through: it becomes DEBIT_UNCERTAIN and blocks new spins until an admin resolves it.
 */
public final class SlotLedger {
  public enum Phase { DEBIT_PENDING, DEBIT_UNCERTAIN, PAID, REJECTED }

  public static final int KEEP_CLOSED = 50;

  public static final class Entry {
    public final UUID id;
    public final String profileId;
    public final SlotPrice price;
    /** The result drawn when the spin started (what is owed if the payment turns out to be made). */
    public final SlotPrize prize;
    public final long created;
    public Phase phase = Phase.DEBIT_PENDING;
    public String reason = "";

    public Entry(UUID id, String profileId, SlotPrice price, SlotPrize prize, long created) {
      this.id = id;
      this.profileId = profileId;
      this.price = price;
      this.prize = prize;
      this.created = created;
    }

    public boolean open() { return phase == Phase.DEBIT_PENDING || phase == Phase.DEBIT_UNCERTAIN; }
  }

  private final List<Entry> entries = new ArrayList<>();
  /** Wall-clock time (epoch ms) of this player's last paid spin, saved so a restart does not reset the wait; 0 = never. */
  public long lastSpinMillis;

  /** Ticks still to wait before the next spin (0 = may spin). A clock that went back never blocks for longer than the wait. */
  public long waitTicks(long nowMillis, int cooldownTicks) {
    long since = nowMillis - lastSpinMillis;
    if (lastSpinMillis == 0 || since < 0) return 0;
    long left = cooldownTicks * 50L - since;
    return left <= 0 ? 0 : (left + 49) / 50;
  }

  public List<Entry> entries() { return entries; }

  /** True when there is a payment nobody has settled: no new spin until it is resolved. */
  public boolean blocked() {
    for (Entry e : entries) if (e.open()) return true;
    return false;
  }

  public Entry find(UUID id) {
    for (Entry e : entries) if (e.id.equals(id)) return e;
    return null;
  }

  public Entry begin(UUID id, String profileId, SlotPrice price, SlotPrize prize, long now) {
    Entry e = new Entry(id, profileId, price, prize, now);
    entries.add(e);
    return e;
  }

  /** After a load: a payment left open by a crash is uncertain. Returns how many changed. */
  public int recover() {
    int n = 0;
    for (Entry e : entries)
      if (e.phase == Phase.DEBIT_PENDING) {
        e.phase = Phase.DEBIT_UNCERTAIN;
        e.reason = "INTERRUPTED";
        n++;
      }
    return n;
  }

  /** The last paid entry that gave something (for "last prize"); null when none. */
  public Entry lastPaid() {
    for (int i = entries.size() - 1; i >= 0; i--) if (entries.get(i).phase == Phase.PAID) return entries.get(i);
    return null;
  }

  /** Forgets the oldest closed entries; open ones are never dropped. */
  public void prune() {
    int closed = 0;
    for (int i = entries.size() - 1; i >= 0; i--)
      if (!entries.get(i).open() && ++closed > KEEP_CLOSED) entries.remove(i);
  }
}
