package com.zianblk.zianutilities.core.pase;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Whole horizontal blocks walked, ridden on a horse or flown with elytra, for the Travel mission. Fed once per tick. Anything that
 * looks like a teleport (a jump of more than {@link #TELEPORT} blocks in one tick), a change of dimension, a vehicle that is not a
 * horse, or an AFK player adds nothing: the position is only moved. The fractions are kept, so a slow walk still adds up.
 */
public final class TravelTracker {
  /** The most a player can legitimately move in one tick (a firework elytra is about 3); more than this is a teleport. */
  public static final double TELEPORT = 10;

  private static final class Last {
    String dimension;
    double x, z, fraction;
    int pending;
  }

  private final Map<UUID, Last> last = new HashMap<>();

  /** @param counts false while the player is AFK, in a boat, a minecart or any vehicle that is not a horse. */
  public void feed(UUID id, String dimension, double x, double z, boolean counts) {
    Last l = last.get(id);
    if (l == null || !l.dimension.equals(dimension)) {
      l = new Last();
      last.put(id, l);
      l.dimension = dimension;
      l.x = x;
      l.z = z;
      return;
    }
    double d = Math.hypot(x - l.x, z - l.z);
    l.x = x;
    l.z = z;
    if (!counts || d > TELEPORT || d <= 0) return;
    l.fraction += d;
    int whole = (int) l.fraction;
    l.fraction -= whole;
    l.pending += whole;
  }

  /** The whole blocks gained since the last call; they are taken out. */
  public int take(UUID id) {
    Last l = last.get(id);
    if (l == null || l.pending == 0) return 0;
    int n = l.pending;
    l.pending = 0;
    return n;
  }

  public void forget(UUID id) { last.remove(id); }
}
