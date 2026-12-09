package com.zianblk.zianutilities.core.raids;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

class RewardSpecTest {
  @Test
  void defaultsPerTier() {
    assertEquals(1.0, RewardSpec.forTier(1).chance());
    assertEquals(5, RewardSpec.forTier(2).ivMin());
    assertEquals(0.90, RewardSpec.forTier(3).chance());
    assertEquals(22, RewardSpec.forTier(6).ivMin());
    assertEquals(0.45, RewardSpec.forTier(7).chance());
    assertEquals(25, RewardSpec.forTier(7).ivMin());
    assertEquals(0.40, RewardSpec.WEEKLY.chance());
    assertEquals(0, RewardSpec.forTier(7).perfectIvs());
  }

  @Test
  void chanceZeroNeverOneAlways() {
    var never = new RewardSpec(0, 0, 31, 0, 0);
    var always = new RewardSpec(1, 0, 31, 0, 0);
    var half = new RewardSpec(0.5, 0, 31, 0, 0);
    for (double r : new double[] {0, 0.3, 0.999999}) { assertFalse(never.wins(r)); assertTrue(always.wins(r)); }
    assertTrue(half.wins(0.49));
    assertFalse(half.wins(0.5));
  }

  @Test
  void ivsStayInRangeAndPerfectOnesAre31() {
    var spec = new RewardSpec(1, 10, 20, 2, 0);
    Random random = new Random(7);
    for (int n = 0; n < 2000; n++) {
      int[] ivs = spec.rollIvs(random::nextInt);
      int perfect = 0;
      for (int v : ivs) { if (v == 31) perfect++; else assertTrue(v >= 10 && v <= 20, "iv " + v); }
      assertEquals(2, perfect);
    }
  }

  @Test
  void uniformRangeReachesBothEnds() {
    var spec = new RewardSpec(1, 25, 31, 0, 0);
    Random random = new Random(3);
    boolean low = false, high = false;
    for (int n = 0; n < 500; n++) for (int v : spec.rollIvs(random::nextInt)) { assertTrue(v >= 25 && v <= 31); low |= v == 25; high |= v == 31; }
    assertTrue(low && high);
  }

  @Test
  void rejectsBadValues() {
    assertThrows(IllegalArgumentException.class, () -> new RewardSpec(1.1, 0, 31, 0, 0));
    assertThrows(IllegalArgumentException.class, () -> new RewardSpec(1, 20, 10, 0, 0));
    assertThrows(IllegalArgumentException.class, () -> new RewardSpec(1, 0, 32, 0, 0));
    assertThrows(IllegalArgumentException.class, () -> new RewardSpec(1, 0, 31, 7, 0));
    assertThrows(IllegalArgumentException.class, () -> new RewardSpec(1, 0, 31, 0, 101));
  }
}
