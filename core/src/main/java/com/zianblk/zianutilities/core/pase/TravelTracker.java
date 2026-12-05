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
    float yaw, pitch;
    long turnedAt;
    int pending;
  }

  private final Map<UUID, Last> last = new HashMap<>();

  /** The camera must have moved at least this much, this recently, for the distance to count (a player pushed along by water or pistons never turns). */
  public static final long CAMERA_MILLIS = 30_000;
  static final float TURN_DEGREES = 2f;

  /** @param counts false while the player is AFK, in a boat, a minecart, any vehicle that is not a horse, or in water or lava. */
  public void feed(UUID id, String dimension, double x, double z, float yaw, float pitch, long nowMillis, boolean counts) {
    Last l = last.get(id);
    if (l == null || !l.dimension.equals(dimension)) {
      l = new Last();
      last.put(id, l);
      l.dimension = dimension;
      l.x = x;
      l.z = z;
      l.yaw = yaw;
      l.pitch = pitch;
      l.turnedAt = nowMillis;
      return;
    }
    float dyaw = Math.abs(((yaw - l.yaw) % 360f + 540f) % 360f - 180f);
    if (dyaw > TURN_DEGREES || Math.abs(pitch - l.pitch) > TURN_DEGREES) {
      l.yaw = yaw;
      l.pitch = pitch;
      l.turnedAt = nowMillis;
    }
    double d = Math.hypot(x - l.x, z - l.z);
    l.x = x;
    l.z = z;
    if (!counts || d > TELEPORT || d <= 0 || nowMillis - l.turnedAt > CAMERA_MILLIS) return;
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
