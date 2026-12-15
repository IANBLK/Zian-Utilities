package com.zianblk.zianutilities.neoforge.riding;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

class RidingSettingsTest {
  @Test void anOlderFileWithoutTheSwitchKeepsFlightAllowed() {
    var s = new Gson().fromJson("{\"enabled\":true,\"speedPercent\":65,\"staminaPercent\":60}", RidingPolicy.Settings.class);
    assertFalse(s.flightBlocked());
    assertEquals(65, s.speedPercent());
  }

  @Test void theSwitchIsReadBack() {
    var gson = new Gson();
    assertTrue(gson.fromJson(gson.toJson(new RidingPolicy.Settings(true, 65, 60, true)), RidingPolicy.Settings.class).flightBlocked());
  }
}
