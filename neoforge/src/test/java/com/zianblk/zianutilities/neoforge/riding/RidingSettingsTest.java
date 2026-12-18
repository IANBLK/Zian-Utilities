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

  @Test void theOldFileKeepsItsNumbersAndANewerOneIsRefused() {
    var old = RidingPolicy.parse("{\"enabled\":true,\"speedPercent\":65,\"staminaPercent\":60,\"flightBlocked\":true}");
    assertEquals(65, old.speedPercent());
    assertEquals(60, old.staminaPercent());
    assertTrue(old.flightBlocked());
    assertEquals(old, RidingPolicy.parse(RidingPolicy.write(old)));
    assertTrue(RidingPolicy.write(old).contains("\"formatVersion\": 2"));
    assertThrows(IllegalArgumentException.class, () -> RidingPolicy.parse("{\"formatVersion\":3,\"enabled\":true,\"speedPercent\":65,\"staminaPercent\":60}"));
  }

  @Test void theLimitAppliesToFlyingRunningAndSwimming() {
    var s = new RidingPolicy.Settings(true, 50, 60);
    var up = new net.minecraft.world.phys.Vec3(2, 1, 4);
    var air = RidingPolicy.scale(s, com.cobblemon.mod.common.api.riding.RidingStyle.AIR, up);
    var water = RidingPolicy.scale(s, com.cobblemon.mod.common.api.riding.RidingStyle.LIQUID, up);
    var land = RidingPolicy.scale(s, com.cobblemon.mod.common.api.riding.RidingStyle.LAND, up);
    assertEquals(new net.minecraft.world.phys.Vec3(1, .5, 2), air);
    assertEquals(new net.minecraft.world.phys.Vec3(1, .5, 2), water);
    assertEquals(new net.minecraft.world.phys.Vec3(1, 1, 2), land, "on land the jump is not cut");
    var fall = new net.minecraft.world.phys.Vec3(2, -1, 4);
    assertEquals(-1, RidingPolicy.scale(s, com.cobblemon.mod.common.api.riding.RidingStyle.AIR, fall).y, "falling is never slowed");
    assertSame(up, RidingPolicy.scale(s, null, up), "a mount nobody steers is untouched");
    assertSame(up, RidingPolicy.scale(new RidingPolicy.Settings(false, 50, 60), com.cobblemon.mod.common.api.riding.RidingStyle.LAND, up));
  }

  @Test void theSwitchIsReadBack() {
    var gson = new Gson();
    assertTrue(gson.fromJson(gson.toJson(new RidingPolicy.Settings(true, 65, 60, true)), RidingPolicy.Settings.class).flightBlocked());
  }
}
