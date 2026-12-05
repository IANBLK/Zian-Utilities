package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zianblk.zianutilities.core.pase.CalendarConfig;
import com.zianblk.zianutilities.core.pase.CalendarEngine;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PlayerCalendar;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CalendarFilesTest {
  @Test void theExampleHas28DaysWithBigDaysAndRoundTrips() {
    for (boolean coins : new boolean[] {true, false}) {
      CalendarConfig c = CalendarJson.parse(CalendarExample.json(coins));
      assertFalse(c.enabled());
      assertTrue(c.streak());
      assertFalse(c.hold());
      assertEquals(28, c.cycleDays());
      assertEquals(Set.of(7, 14, 21, 28), c.bigDays());
      for (int d = 1; d <= 28; d++) assertFalse(c.rewardsOf(d).isEmpty(), "day " + d);
      assertEquals(PaseReward.Kind.RANDOM, c.rewardsOf(21).get(c.rewardsOf(21).size() - 1).kind());
      var mon = c.rewardsOf(28).get(c.rewardsOf(28).size() - 1);
      assertEquals(PaseReward.Kind.POKEMON, mon.kind());
      assertEquals(PaseReward.Legendary.NONE, mon.pokemon().legendary());
      assertEquals(20, mon.pokemon().level());
      assertEquals(coins, c.rewards().levels().values().stream().anyMatch(l -> l.free().stream().anyMatch(r -> r.kind() == PaseReward.Kind.COINS)));
      assertEquals(CalendarJson.toJson(c), CalendarJson.toJson(CalendarJson.parse(CalendarJson.toJson(c))));
    }
  }

  @Test void badFilesAreRefused() {
    String ok = CalendarExample.json(false);
    assertThrows(RuntimeException.class, () -> CalendarJson.parse(ok.replace("\"cycleDays\": 28", "\"cycleDays\": 10")));
    assertThrows(RuntimeException.class, () -> CalendarJson.parse(ok.replace("\"formatVersion\": 1,", "\"formatVersion\": 2,")));
    assertThrows(RuntimeException.class, () -> CalendarJson.parse(ok.replace("\"onFinish\": \"restart\"", "\"onFinish\": \"loop\"")));
    assertThrows(RuntimeException.class, () -> CalendarJson.parse(ok.replace("\"minOnlineMinutes\": 0", "\"minOnlineMinutes\": 5000")));
    assertThrows(RuntimeException.class, () -> CalendarJson.parse(ok.replace("\"enabled\"", "\"enabledd\"")));
    assertThrows(RuntimeException.class, () -> CalendarJson.parse("[]"));
  }

  @Test void playerFileRoundTripsAndKeepsThePrizes() {
    CalendarConfig cfg = CalendarJson.parse(CalendarExample.json(false).replace("\"enabled\": false", "\"enabled\": true"));
    UUID id = UUID.randomUUID();
    PlayerCalendar c = new PlayerCalendar(id);
    CalendarEngine.claim(c, cfg, "2026-01-01", 5L, Set.of());
    CalendarEngine.addOnline(c, "2026-01-01", 125);
    PlayerCalendar back = CalendarStore.read(CalendarStore.write(c), id);
    assertEquals(1, back.claimed);
    assertEquals(1, back.streak);
    assertEquals("2026-01-01", back.lastDay);
    assertEquals(125, back.onlineSeconds);
    assertEquals(c.journal.prizes.keySet(), back.journal.prizes.keySet());
    assertThrows(RuntimeException.class, () -> CalendarStore.read(CalendarStore.write(c).replace("\"formatVersion\":1", "\"formatVersion\":9"), id));
    assertThrows(RuntimeException.class, () -> CalendarStore.read(CalendarStore.write(c), UUID.randomUUID()));
  }

  @Test void aPlayerWhoClaimedTodayCannotClaimAgainAfterReloadingTheFile() {
    CalendarConfig cfg = CalendarJson.parse(CalendarExample.json(false).replace("\"enabled\": false", "\"enabled\": true"));
    UUID id = UUID.randomUUID();
    PlayerCalendar c = new PlayerCalendar(id);
    CalendarEngine.claim(c, cfg, "2026-01-01", 5L, Set.of());
    PlayerCalendar back = CalendarStore.read(CalendarStore.write(c), id);
    assertEquals(CalendarEngine.Status.ALREADY, CalendarEngine.claim(back, cfg, "2026-01-01", 5L, Set.of()).status());
    assertEquals(1, back.journal.prizes.size() > 0 ? 1 : 0);
  }

  @Test void onlineMinutesAreNotWrittenEveryMinuteOnlyOnFlushClaimOrLeaving(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    var store = new CalendarStore(dir, org.slf4j.LoggerFactory.getLogger("test"));
    UUID id = UUID.randomUUID();
    PlayerCalendar c = store.get(id);
    assertTrue(store.flush());
    assertFalse(java.nio.file.Files.exists(store.playerFile(id)), "an untouched player never gets a file");
    for (int i = 0; i < 180; i++) if (CalendarEngine.addOnline(c, "2026-01-01", 1)) c.onlineChanged = true;
    assertFalse(java.nio.file.Files.exists(store.playerFile(id)), "counting minutes writes nothing by itself");
    assertTrue(c.onlineChanged);
    assertTrue(store.flush());
    assertTrue(java.nio.file.Files.exists(store.playerFile(id)));
    assertFalse(c.onlineChanged);
    c.onlineChanged = true;
    CalendarEngine.addOnline(c, "2026-01-01", 60);
    store.release(id);
    assertEquals(240, CalendarStore.read(java.nio.file.Files.readString(store.playerFile(id), java.nio.charset.StandardCharsets.UTF_8), id).onlineSeconds);
  }

  @Test void theLostStreakNoticeFlagIsSavedAndClearedByAClaim() {
    CalendarConfig cfg = CalendarJson.parse(CalendarExample.json(false).replace("\"enabled\": false", "\"enabled\": true"));
    UUID id = UUID.randomUUID();
    PlayerCalendar c = new PlayerCalendar(id);
    c.lossTold = true;
    assertTrue(CalendarStore.read(CalendarStore.write(c), id).lossTold);
    CalendarEngine.claim(c, cfg, "2026-01-01", 5L, Set.of());
    assertFalse(c.lossTold);
  }

  /** What the editor saves (the five settings of the Options tab) comes back the same after writing the file and reading it again. */
  @Test void allFiveSettingsSurviveSaveAndReload() {
    CalendarConfig base = CalendarJson.parse(CalendarExample.json(false));
    CalendarConfig changed = new CalendarConfig(true, 7, Set.of(3, 7), 15, false, true, base.rewards());
    CalendarConfig back = CalendarJson.parse(CalendarJson.toJson(changed));
    assertTrue(back.enabled());
    assertEquals(7, back.cycleDays());
    assertEquals(Set.of(3, 7), back.bigDays());
    assertEquals(15, back.minOnlineMinutes());
    assertFalse(back.streak());
    assertTrue(back.hold());
    assertEquals(base.rewards().levels().keySet(), back.rewards().levels().keySet());
    /* And a second round keeps them. */
    assertEquals(CalendarJson.toJson(back), CalendarJson.toJson(CalendarJson.parse(CalendarJson.toJson(back))));
  }
}
