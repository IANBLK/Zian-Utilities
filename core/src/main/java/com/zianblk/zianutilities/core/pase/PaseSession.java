package com.zianblk.zianutilities.core.pase;

import java.util.UUID;

/** One open pass screen: the token the client must echo, a sliding time-to-live and a minimum gap between actions. */
public final class PaseSession {
  public static final long TTL_MILLIS = 120_000;
  public static final long MIN_GAP_MILLIS = 250;

  public final UUID token = UUID.randomUUID();
  private long seen;
  private long last = Long.MIN_VALUE / 2;

  public PaseSession(long now) { this.seen = now; }

  /** True if the token is the right one and the session has not expired; refreshes the time-to-live. */
  public boolean accept(String clientToken, long now) {
    if (clientToken == null || !token.toString().equals(clientToken) || now - seen > TTL_MILLIS) return false;
    seen = now;
    return true;
  }

  /** True if this action comes too soon after the previous one (it is dropped); otherwise records it. */
  public boolean throttled(long now) {
    if (now - last < MIN_GAP_MILLIS) return true;
    last = now;
    return false;
  }
}
