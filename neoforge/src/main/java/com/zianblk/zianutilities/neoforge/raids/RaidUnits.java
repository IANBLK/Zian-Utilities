package com.zianblk.zianutilities.neoforge.raids;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The units the raids editor shows to the OP. The JSON keeps ticks and fractions; the screen shows seconds and percent, and this class converts both ways
 * (pure, no Minecraft). Decimals are exact: 50 ticks are 2.5 s, 0.15 is 15 %.
 */
public enum RaidUnits {
  /** The value as stored. */
  PLAIN,
  /** Stored in ticks (20 per second), shown in seconds. */
  SECONDS,
  /** Stored as a fraction (0 to 1), shown as percent. */
  PERCENT;

  /** The value as the OP reads it, without trailing zeros ("2.5", "15", "0.75"). */
  public String show(double stored) {
    BigDecimal v = BigDecimal.valueOf(stored);
    BigDecimal shown = switch (this) {
      case PLAIN -> v;
      case SECONDS -> v.divide(BigDecimal.valueOf(20));
      case PERCENT -> v.movePointRight(2);
    };
    shown = shown.stripTrailingZeros();
    return shown.signum() == 0 ? "0" : shown.toPlainString();
  }

  /** What to store for a value the OP typed: whole ticks (the nearest one) or a fraction. */
  public double store(double typed) {
    BigDecimal v = BigDecimal.valueOf(typed);
    return switch (this) {
      case PLAIN -> typed;
      case SECONDS -> v.multiply(BigDecimal.valueOf(20)).setScale(0, RoundingMode.HALF_UP).doubleValue();
      case PERCENT -> v.movePointLeft(2).doubleValue();
    };
  }
}
