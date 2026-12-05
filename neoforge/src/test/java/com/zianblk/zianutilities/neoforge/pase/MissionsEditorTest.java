package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.config.WeightedList;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.pase.BoardPins;
import com.zianblk.zianutilities.core.pase.MissionBoard;
import com.zianblk.zianutilities.core.pase.MissionDef;
import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.MissionsDraft;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Mission;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Pool;
import com.zianblk.zianutilities.core.pase.PaseEngine;
import com.zianblk.zianutilities.core.pase.PaseRules;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Season;
import com.zianblk.zianutilities.core.pase.SeasonBook;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The missions and settings editor of the pass without Minecraft: every validation rule, the file round trip, and the changes made in the middle of a day or a week. */
class MissionsEditorTest {
  private static final Set<String> DIMENSIONS = Set.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");
  /** Stands for the server registries: only ids in the minecraft namespace exist. */
  private static final MissionsDraft.Checks CHECKS = new MissionsDraft.Checks() {
    @Override public boolean dimensionKnown(String dimension) { return DIMENSIONS.contains(dimension); }

    @Override public Problem filter(MissionType type, String entry) { return entry.contains("minecraft:") ? null : new Problem(-1, "k.filter", "%s", List.of(entry)); }
  };
  private final UUID id = UUID.randomUUID();

  private static MissionsDraft draft() { return PaseMissionsJson.read(PaseConfig.defaultJson()); }

  private static Mission m(String id, String type, int target, int xp, String... filter) { return new Mission(id, type, List.of(filter), target, xp, MissionDef.OVERWORLD, ""); }

  private static boolean has(MissionsDraft d, String key) { return d.validate(CHECKS).stream().anyMatch(l -> l.problem().key().equals(key)); }

  // ---------------------------------------------------------------- validation

  @Test void theFileTheModuleWritesFirstIsValidAndKeepsItsOnlyOverworldAndRawMaterialsPool() {
    MissionsDraft d = draft();
    assertTrue(d.validate(CHECKS).isEmpty());
    assertEquals(List.of(MissionDef.OVERWORLD), d.unlocked());
    assertEquals(24, d.eligible(Pool.DAILY), "the Nether and the End ones wait for the dimension to be opened");
    assertEquals(4, d.settings().perDay());
    assertEquals(4, d.settings().resetHour());
    assertEquals(1, d.settings().resetDay());
  }

  @Test void idsMustBeUniqueAndNotEmptyEvenBetweenTheDailyAndTheWeeklyPool() {
    MissionsDraft d = draft();
    assertEquals(MissionsDraft.ERR_ID_EMPTY, d.checkNew(Pool.DAILY, m("", "fish", 5, 100), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_ID_EMPTY, d.checkNew(Pool.DAILY, m("  ".trim(), "fish", 5, 100), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_ID, d.checkNew(Pool.DAILY, m("con espacios", "fish", 5, 100), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_ID_DUP, d.checkNew(Pool.DAILY, m("mine-iron", "fish", 5, 100), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_ID_DUP, d.checkNew(Pool.WEEKLY, m("mine-iron", "fish", 5, 100), -1, CHECKS).key(), "a delivery only carries the id");
    assertNull(d.checkNew(Pool.DAILY, m("mine-iron", "fish", 5, 100), 0, CHECKS), "editing a row keeps its own id");
    assertTrue(d.add(Pool.DAILY, m("mine-iron", "fish", 5, 100), 10), "the model stores it; the save still refuses it");
    assertTrue(has(d, MissionsDraft.ERR_ID_DUP));
    MissionsDraft e = draft();
    e.add(Pool.DAILY, m("", "fish", 5, 100), 10);
    assertTrue(has(e, MissionsDraft.ERR_ID_EMPTY));
  }

  @Test void theWeightOfAnActiveMissionMustBePositiveButAnInactiveOneMayRest() {
    MissionsDraft d = draft();
    assertTrue(d.setNumber(Pool.DAILY, 0, "weight", 0));
    assertTrue(has(d, WeightedList.ERR_WEIGHT));
    assertTrue(d.setActive(Pool.DAILY, 0, false));
    assertFalse(has(d, WeightedList.ERR_WEIGHT), "weight 0 on an inactive mission is fine");
    assertTrue(d.setNumber(Pool.DAILY, 0, "weight", -4));
    assertTrue(has(d, MissionsDraft.ERR_WEIGHT_MAX), "a negative weight could not be read back from the file");
    assertTrue(d.setNumber(Pool.DAILY, 0, "weight", 1_000_000));
    assertTrue(has(d, MissionsDraft.ERR_WEIGHT_MAX));
    assertTrue(d.setNumber(Pool.DAILY, 0, "weight", 7));
    assertTrue(d.validate(CHECKS).isEmpty());
  }

  @Test void theGoalMustBeAtLeastOneAndTheXpNotNegativeNorAboveTheCapOfItsPool() {
    MissionsDraft d = draft();
    d.setNumber(Pool.DAILY, 1, "target", 0);
    assertTrue(has(d, MissionsDraft.ERR_TARGET));
    d.setNumber(Pool.DAILY, 1, "target", 5);
    d.setNumber(Pool.DAILY, 2, "xp", -1);
    assertTrue(has(d, MissionsDraft.ERR_XP));
    d.setNumber(Pool.DAILY, 2, "xp", 4001);
    assertTrue(has(d, MissionsDraft.ERR_XP), "above the daily cap of the pass");
    d.setNumber(Pool.DAILY, 2, "xp", 0);
    assertTrue(d.validate(CHECKS).isEmpty(), "0 XP is allowed");
    d.setSetting("weeklyCap", 500);
    assertTrue(has(d, MissionsDraft.ERR_XP), "the weekly challenges of 1,000 XP no longer fit a weekly cap of 500");
  }

  @Test void anUnknownTypeAFilterThatDoesNotExistAndAFilterOnAKindWithoutOneAreRefused() {
    MissionsDraft d = draft();
    assertEquals(MissionsDraft.ERR_TYPE, d.checkNew(Pool.DAILY, m("x", "teleport", 5, 100), -1, CHECKS).key());
    assertEquals("k.filter", d.checkNew(Pool.DAILY, m("x", "breakBlocks", 5, 100, "mod:nope"), -1, CHECKS).key(), "the server registries decide");
    assertNull(d.checkNew(Pool.DAILY, m("x", "breakBlocks", 5, 100, "minecraft:stone", "#minecraft:iron_ores"), -1, CHECKS));
    assertEquals(MissionsDraft.ERR_FILTER_SYNTAX, d.checkNew(Pool.DAILY, m("x", "breakBlocks", 5, 100, "Not An Id"), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_FILTER_TYPE, d.checkNew(Pool.DAILY, m("x", "fish", 5, 100, "minecraft:stone"), -1, CHECKS).key());
    String[] many = new String[17];
    java.util.Arrays.fill(many, "minecraft:stone");
    assertEquals(MissionsDraft.ERR_FILTER_MANY, d.checkNew(Pool.DAILY, m("x", "breakBlocks", 5, 100, many), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_TARGET, d.checkNew(Pool.DAILY, m("x", "fish", 0, 100), -1, CHECKS).key());
    assertEquals(MissionsDraft.ERR_XP, d.checkNew(Pool.DAILY, m("x", "fish", 5, -1), -1, CHECKS).key());
    Mission longName = new Mission("x", "fish", List.of(), 5, 100, MissionDef.OVERWORLD, "n".repeat(65));
    assertEquals(MissionsDraft.ERR_NAME, d.checkNew(Pool.DAILY, longName, -1, CHECKS).key());
  }

  @Test void aDimensionTheServerDoesNotHaveIsRefusedInAMissionAndInTheOpenList() {
    MissionsDraft d = draft();
    Mission mars = new Mission("x", "fish", List.of(), 5, 100, "minecraft:mars", "");
    assertEquals(MissionsDraft.ERR_DIM, d.checkNew(Pool.DAILY, mars, -1, CHECKS).key());
    Mission bad = new Mission("x", "fish", List.of(), 5, 100, "Not A Dimension", "");
    assertEquals(MissionsDraft.ERR_DIM_BAD, d.checkNew(Pool.DAILY, bad, -1, CHECKS).key());
    assertTrue(d.setDimension("minecraft:mars", true));
    assertTrue(has(d, MissionsDraft.ERR_DIM));
    assertTrue(d.setDimension("minecraft:mars", false));
    assertTrue(d.setDimension("the_nether", true), "no namespace means minecraft");
    assertEquals(List.of(MissionDef.OVERWORLD, "minecraft:the_nether"), d.unlocked());
    assertFalse(d.setDimension("minecraft:the_nether", true), "already open");
    assertFalse(d.setDimension("Not A Dimension", true));
    assertTrue(d.validate(CHECKS).isEmpty());
  }

  @Test void missionsPerDayCannotPassTheActiveMissionsThatCanBeDrawn() {
    MissionsDraft d = draft();
    var rows = d.list(Pool.DAILY).rows();
    for (int i = 3; i < rows.size(); i++) d.setActive(Pool.DAILY, i, false);
    assertEquals(3, d.eligible(Pool.DAILY));
    assertTrue(has(d, MissionsDraft.ERR_PER_DAY), "4 per day with 3 missions that can come up");
    assertEquals(MissionsDraft.S_PER_DAY, d.validate(CHECKS).stream().filter(l -> l.problem().key().equals(MissionsDraft.ERR_PER_DAY)).findFirst().orElseThrow().problem().row());
    d.setSetting("perDay", 3);
    assertTrue(d.validate(CHECKS).isEmpty());
    d.setSetting("perDay", 4);
    d.setActive(Pool.DAILY, 24, true);
    assertEquals(3, d.eligible(Pool.DAILY), "an active Nether mission cannot be drawn while the Nether is closed");
    assertTrue(has(d, MissionsDraft.ERR_PER_DAY));
    d.setDimension("minecraft:the_nether", true);
    assertEquals(4, d.eligible(Pool.DAILY), "opening the Nether gives it more to draw from");
    assertTrue(d.validate(CHECKS).isEmpty());
    d.setSetting("perDay", 9);
    assertTrue(has(d, MissionsDraft.ERR_PER_RANGE));
    d.setSetting("perDay", -1);
    assertTrue(has(d, MissionsDraft.ERR_PER_RANGE));
    MissionsDraft w = draft();
    w.setSetting("perWeek", 11);
    assertTrue(has(w, MissionsDraft.ERR_PER_RANGE));
    w.setSetting("perWeek", 3);
    for (int i = 2; i < w.list(Pool.WEEKLY).size(); i++) w.setActive(Pool.WEEKLY, i, false);
    assertTrue(has(w, MissionsDraft.ERR_PER_WEEK), "3 a week with 2 challenges that can come up");
  }

  @Test void thePoolsKeepAtMostTwoHundredRowsEach() {
    MissionsDraft d = draft();
    int added = 0;
    while (d.add(Pool.WEEKLY, m("n" + added, "fish", 5, 100), 10)) added++;
    assertEquals(MissionsDraft.MAX_ROWS, d.list(Pool.WEEKLY).size());
    assertTrue(added > 0);
  }

  @Test void bothCapsMustBePositiveAndTheDailyOneStaysInsideTheShareOfTheDailyCap() {
    MissionsDraft d = draft();
    assertEquals(1400, d.dailyCapMax());
    d.setSetting("dailyCap", 0);
    assertTrue(has(d, MissionsDraft.ERR_DAILY_CAP));
    d.setSetting("dailyCap", -5);
    assertTrue(has(d, MissionsDraft.ERR_DAILY_CAP));
    d.setSetting("dailyCap", 1401);
    assertTrue(has(d, MissionsDraft.ERR_DAILY_CAP));
    d.setSetting("dailyCap", 1400);
    d.setSetting("weeklyCap", 0);
    assertTrue(has(d, MissionsDraft.ERR_WEEKLY_CAP));
    d.setSetting("weeklyCap", -1);
    assertTrue(has(d, MissionsDraft.ERR_WEEKLY_CAP));
    d.setSetting("weeklyCap", 10_000_001);
    assertTrue(has(d, MissionsDraft.ERR_WEEKLY_CAP));
    d.setSetting("weeklyCap", 3000);
    assertTrue(d.validate(CHECKS).isEmpty());
  }

  @Test void theResetHourIsBetweenZeroAndTwentyThreeAndTheDayIsAWeekday() {
    MissionsDraft d = draft();
    for (int bad : new int[] {-1, 24, 99}) {
      d.setSetting("resetHour", bad);
      assertTrue(has(d, MissionsDraft.ERR_HOUR), "hour " + bad);
    }
    d.setSetting("resetHour", 23);
    d.setSetting("resetDay", 0);
    assertTrue(has(d, MissionsDraft.ERR_DAY));
    d.setSetting("resetDay", 8);
    assertTrue(has(d, MissionsDraft.ERR_DAY));
    d.setSetting("resetDay", 7);
    assertTrue(d.validate(CHECKS).isEmpty());
    assertFalse(d.setSetting("zone", 1), "a setting the editor does not own");
  }

  // ---------------------------------------------------------------- the file

  @Test void theDraftOfTheDefaultFileWritesBackAFileThatMeansExactlyTheSame() {
    String text = PaseMissionsJson.write(PaseConfig.defaultJson(), draft());
    assertEquals(PaseConfig.defaults().rules(), PaseConfig.parse(text).rules());
    assertTrue(text.endsWith("\n"));
  }

  @Test void aSaveChangesOnlyWhatTheEditorOwnsKeepsDisabledMissionsAndTheOtherSettings() {
    JsonObject o = JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
    o.getAsJsonObject("afk").addProperty("seconds", 99);
    o.getAsJsonObject("daily").addProperty("zone", "UTC");
    o.getAsJsonObject("missions").getAsJsonArray("pool").get(0).getAsJsonObject().addProperty("enabled", false);
    o.getAsJsonObject("missions").getAsJsonArray("pool").get(1).getAsJsonObject().addProperty("name", "Oro, pero «con nombre»");
    String original = o.toString();
    MissionsDraft d = PaseMissionsJson.read(original);
    assertFalse(d.list(Pool.DAILY).get(0).active(), "the module drops a disabled mission, the editor keeps it");
    d.setNumber(Pool.DAILY, 2, "target", 99);
    d.setNumber(Pool.DAILY, 2, "xp", 410);
    d.setActive(Pool.DAILY, 3, false);
    assertNull(d.checkNew(Pool.DAILY, m("brand-new", "breakBlocks", 12, 300, "minecraft:stone"), -1, CHECKS));
    d.add(Pool.DAILY, m("brand-new", "breakBlocks", 12, 300, "minecraft:stone"), 7);
    d.setDimension("minecraft:the_nether", true);
    d.setSetting("perDay", 3);
    d.setSetting("perWeek", 2);
    d.setSetting("dailyCap", 1000);
    d.setSetting("weeklyCap", 2500);
    d.setSetting("resetHour", 6);
    d.setSetting("resetDay", 3);
    d.setSetting("rouletteEnabled", 0);
    assertTrue(d.validate(CHECKS).isEmpty());
    String text = PaseMissionsJson.write(original, d);
    PaseConfig c = PaseConfig.parse(text);
    PaseRules r = c.rules();
    assertEquals(99, c.afkSeconds(), "what the editor does not own is untouched");
    assertEquals(ZoneId.of("UTC"), r.zone());
    assertEquals(3, r.missionsPerDay());
    assertEquals(2, r.weekly().perWeek());
    assertEquals(1000, r.sourceCaps().get(PaseRules.MISSION));
    assertEquals(2500, r.weekly().weeklyCap());
    assertEquals(6, r.resetTime().getHour());
    assertEquals(java.time.DayOfWeek.WEDNESDAY, r.weekly().resetDay());
    assertFalse(c.rouletteEnabled());
    assertEquals(List.of(MissionDef.OVERWORLD, "minecraft:the_nether"), r.unlockedDimensions());
    assertTrue(r.missions().stream().noneMatch(x -> x.id().equals("mine-iron")), "disabled stays out of the rules");
    MissionDef edited = r.missions().stream().filter(x -> x.id().equals("mine-copper")).findFirst().orElseThrow();
    assertEquals(99, edited.target());
    assertEquals(410, edited.xp());
    assertTrue(r.missions().stream().noneMatch(x -> x.id().equals("mine-coal")), "deactivated");
    assertEquals("brand-new", r.missions().get(r.missions().size() - 1).id());
    assertEquals(7, r.missions().get(r.missions().size() - 1).weight());
    assertEquals("Oro, pero «con nombre»", r.missions().stream().filter(x -> x.id().equals("mine-gold")).findFirst().orElseThrow().name());
    /* And a second look at the file still has the disabled ones, with their switch off. */
    MissionsDraft again = PaseMissionsJson.read(text);
    assertFalse(again.list(Pool.DAILY).get(0).active());
    assertFalse(again.list(Pool.DAILY).get(3).active());
    assertEquals(d.list(Pool.DAILY).size(), again.list(Pool.DAILY).size());
  }

  @Test void aFileOfAnotherVersionOrWithABrokenValueIsNotEdited() {
    String future = PaseConfig.defaultJson().replace("\"formatVersion\": 3", "\"formatVersion\": 4");
    assertThrows(RuntimeException.class, () -> PaseMissionsJson.read(future));
    assertThrows(RuntimeException.class, () -> PaseMissionsJson.read("{ not json"));
    MissionsDraft d = draft();
    d.setSetting("perDay", 3);
    assertTrue(d.validate(CHECKS).isEmpty());
    /* A value the draft let through but the module's own parser refuses never reaches the disk: the save parses the new text first. */
    String text = PaseMissionsJson.write(PaseConfig.defaultJson(), d).replace("\"perDay\": 3", "\"perDay\": 30");
    assertThrows(IllegalArgumentException.class, () -> PaseConfig.parse(text));
  }

  // ---------------------------------------------------------------- changes in the middle of a day or a week

  private static PaseRules rules(Consumer<JsonObject> change) {
    JsonObject o = JsonParser.parseString(PaseConfig.defaultJson().replace("\"zone\": \"\"", "\"zone\": \"UTC\"")).getAsJsonObject();
    change.accept(o);
    return PaseConfig.parse(o.toString()).rules();
  }

  private static JsonObject mission(String id, String type, int target, int xp) {
    JsonObject o = new JsonObject();
    o.addProperty("id", id);
    o.addProperty("type", type);
    o.addProperty("target", target);
    o.addProperty("xp", xp);
    o.addProperty("weight", 10);
    return o;
  }

  private static void pools(JsonObject o, int perDay, JsonObject[] daily, int perWeek, JsonObject[] weekly) {
    JsonArray d = new JsonArray(), w = new JsonArray();
    for (JsonObject x : daily) d.add(x);
    for (JsonObject x : weekly) w.add(x);
    o.getAsJsonObject("missions").addProperty("perDay", perDay);
    o.getAsJsonObject("missions").add("pool", d);
    o.getAsJsonObject("weekly").addProperty("perWeek", perWeek);
    o.getAsJsonObject("weekly").add("pool", w);
  }

  /** The module's reload: the engine of the old rules pins today and this week, and the new engine takes the pins over. */
  private final class World {
    final AtomicReference<Instant> now;
    final Map<UUID, PlayerPase> players = new HashMap<>();
    final SeasonBook book = new SeasonBook(Season.ofMonths("temporada-2", Instant.parse("2026-12-01T00:00:00Z"), 2, ZoneOffset.UTC), Season.ofMonths("temporada-1", Instant.parse("2026-10-01T00:00:00Z"), 2, ZoneOffset.UTC));
    final Clock clock;
    PaseEngine engine;

    World(PaseRules r, String start) {
      now = new AtomicReference<>(Instant.parse(start));
      clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
      };
      engine = new PaseEngine(r, book, uuid -> players.computeIfAbsent(uuid, PlayerPase::new), clock);
    }

    void reload(PaseRules next) {
      engine.pinNow();
      PaseEngine e = new PaseEngine(next, book, uuid -> players.computeIfAbsent(uuid, PlayerPase::new), clock);
      e.usePins(engine.pins());
      engine = e;
    }

    PlayerPase player() { return players.computeIfAbsent(id, PlayerPase::new); }

    List<String> today() { return engine.view(id).missions().stream().map(l -> l.def().id()).toList(); }

    List<String> week() { return engine.weekly(id).lines().stream().map(l -> l.def().id()).toList(); }
  }

  private static JsonObject[] list(JsonObject... all) { return all; }

  @Test void theMissionsDrawnForTodayStayWhenThePoolChangesAndADeletedOneCanStillBeFinishedOnce() {
    PaseRules before = rules(o -> pools(o, 2, list(mission("a-kill", "killMobs", 10, 300), mission("b-fish", "fish", 10, 300), mission("c-trade", "trade", 10, 300), mission("d-explore", "explore", 10, 300)), 0, list()));
    World w = new World(before, "2026-12-09T10:00:00Z");
    List<String> drawn = w.today();
    assertEquals(2, drawn.size());
    MissionDef mine = MissionBoard.forDay(LocalDate.parse("2026-12-09"), before).get(0);
    w.engine.progressAll(id, mine.type(), 4, null, d -> true);
    assertEquals(4, w.engine.view(id).missions().get(0).progress());
    /* The admin deletes the whole pool and adds another one: today's set is untouched, the progress too. */
    w.reload(rules(o -> pools(o, 1, list(mission("z-new", "breedAnimals", 3, 200)), 0, list())));
    assertEquals(drawn, w.today());
    assertEquals(4, w.engine.view(id).missions().stream().filter(l -> l.def().id().equals(mine.id())).findFirst().orElseThrow().progress());
    var done = w.engine.progressAll(id, mine.type(), 6, null, d -> true);
    assertEquals(1, done.size());
    assertTrue(done.get(0).completed());
    assertEquals(300, done.get(0).grant().applied(), "the deleted mission still pays its own XP, once");
    assertTrue(w.engine.progressAll(id, mine.type(), 6, null, d -> true).isEmpty(), "and is not paid again");
    /* The next day the new pool is drawn. */
    w.now.set(Instant.parse("2026-12-10T04:00:00Z"));
    assertEquals(List.of("z-new"), w.today());
  }

  @Test void aMissionThatIsDeactivatedOrEditedMidDayKeepsItsOldGoalAndXpUntilTheReset() {
    PaseRules before = rules(o -> pools(o, 1, list(mission("only", "killMobs", 10, 300)), 0, list()));
    World w = new World(before, "2026-12-09T10:00:00Z");
    w.engine.progressAll(id, MissionType.KILL_MOBS, 9, null, d -> true);
    w.reload(rules(o -> pools(o, 0, list(mission("only", "killMobs", 50, 999)), 0, list())));
    var line = w.engine.view(id).missions().get(0);
    assertEquals(1, w.engine.view(id).missions().size(), "never twice, even with another goal");
    assertEquals(10, line.target());
    assertEquals(300, line.xp());
    var done = w.engine.progressAll(id, MissionType.KILL_MOBS, 1, null, d -> true);
    assertEquals(300, done.get(0).grant().applied());
    w.reload(rules(o -> pools(o, 0, list(), 0, list())));
    assertEquals(List.of("only"), w.today(), "a second change on the same day does not move the pin");
    w.now.set(Instant.parse("2026-12-10T04:00:00Z"));
    assertEquals(List.of(), w.today());
  }

  @Test void theWeeklyChallengesOfThisWeekStayToo() {
    PaseRules before = rules(o -> pools(o, 0, list(), 2, list(mission("w-a", "killMobs", 10, 1000), mission("w-b", "fish", 10, 1000), mission("w-c", "trade", 10, 1000))));
    World w = new World(before, "2026-12-09T10:00:00Z");
    List<String> drawn = w.week();
    assertEquals(2, drawn.size());
    MissionDef first = MissionBoard.forWeek(LocalDate.parse("2026-12-07"), before).get(0);
    w.engine.progressAll(id, first.type(), 3, null, d -> true);
    w.reload(rules(o -> pools(o, 0, list(), 1, list(mission("w-other", "explore", 2, 1000)))));
    assertEquals(drawn, w.week());
    assertEquals(3, w.engine.weekly(id).lines().stream().filter(l -> l.def().id().equals(first.id())).findFirst().orElseThrow().progress());
    w.now.set(Instant.parse("2026-12-14T04:00:00Z"));
    assertEquals(List.of("w-other"), w.week());
  }

  @Test void thePinsComeBackFromTheFileAfterARestartAndOnlyCoverTheirOwnDay(@TempDir Path dir) {
    PaseRules before = rules(o -> pools(o, 2, list(mission("a-kill", "killMobs", 10, 300), mission("b-fish", "fish", 10, 300), mission("c-trade", "trade", 10, 300)), 1, list(mission("w-a", "killMobs", 10, 1000))));
    World w = new World(before, "2026-12-09T10:00:00Z");
    List<String> drawn = w.today();
    w.engine.pinNow();
    PaseBoardStore.save(dir, w.engine.pins());
    BoardPins restored = new BoardPins();
    assertTrue(PaseBoardStore.load(dir, restored));
    World after = new World(rules(o -> pools(o, 1, list(mission("z-new", "breedAnimals", 3, 200)), 1, list(mission("w-z", "fish", 2, 1000)))), "2026-12-09T11:00:00Z");
    after.engine.usePins(restored);
    assertEquals(drawn, after.today());
    assertEquals(List.of("w-a"), after.week());
    after.now.set(Instant.parse("2026-12-10T05:00:00Z"));
    assertEquals(List.of("z-new"), after.today());
    assertNull(restored.day(LocalDate.parse("2026-12-10")));
  }

  @Test void aBoardsFileFromANewerVersionIsIgnoredAndNeverOverwritten(@TempDir Path dir) throws Exception {
    Path file = PaseBoardStore.file(dir);
    java.nio.file.Files.writeString(file, "{\"formatVersion\": 9, \"days\": {}, \"weeks\": {}}");
    BoardPins pins = new BoardPins();
    assertFalse(PaseBoardStore.load(dir, pins));
    assertTrue(pins.isEmpty());
    PaseBoardStore.save(dir, pins);
    assertTrue(java.nio.file.Files.readString(file).contains("\"formatVersion\": 9"));
    java.nio.file.Files.writeString(file, "{ broken");
    assertFalse(PaseBoardStore.load(dir, pins));
    assertTrue(pins.isEmpty());
  }

  /** Counters of a player that earned XP from one source today. */
  private long baseToday(World w) {
    w.engine.view(id);
    return w.player().baseToday;
  }

  @Test void movingTheDailyResetLaterNeverResetsTwiceNorLetsTheSameDayBePaidAgain() {
    World w = new World(rules(o -> { }), "2026-12-09T04:30:00Z");
    assertEquals(1600, w.engine.grant(id, "boss", 1600).applied());
    w.now.set(Instant.parse("2026-12-09T05:00:00Z"));
    w.reload(rules(o -> o.getAsJsonObject("daily").addProperty("resetTime", "06:00")));
    assertEquals(1600, baseToday(w), "the change itself resets nothing");
    assertEquals(0, w.engine.grant(id, "boss", 1600).applied(), "and the boss cap of the day is still spent");
    w.now.set(Instant.parse("2026-12-09T06:00:00Z"));
    assertEquals(1600, baseToday(w), "the old boundary of 04:00 already passed, the new one of 06:00 is the same game day");
    w.now.set(Instant.parse("2026-12-10T05:59:00Z"));
    assertEquals(1600, baseToday(w), "no reset one minute before the new hour");
    w.now.set(Instant.parse("2026-12-10T06:00:00Z"));
    assertEquals(0, baseToday(w), "one reset at the new hour");
    assertEquals(1600, w.engine.grant(id, "boss", 1600).applied());
    w.now.set(Instant.parse("2026-12-10T12:00:00Z"));
    assertEquals(1600, baseToday(w), "and not a second one");
  }

  @Test void movingTheDailyResetEarlierResetsOnceAtTheFirstNewBoundaryAndNeverSkipsIt() {
    World w = new World(rules(o -> o.getAsJsonObject("daily").addProperty("resetTime", "06:00")), "2026-12-08T06:30:00Z");
    assertEquals(1600, w.engine.grant(id, "boss", 1600).applied());
    w.now.set(Instant.parse("2026-12-09T05:00:00Z"));
    assertEquals(1600, baseToday(w), "still the game day of the 8th under 06:00");
    w.reload(rules(o -> o.getAsJsonObject("daily").addProperty("resetTime", "04:00")));
    assertEquals(0, baseToday(w), "the boundary of 04:00 had passed: it resets, once");
    assertEquals(1600, w.engine.grant(id, "boss", 1600).applied());
    w.now.set(Instant.parse("2026-12-09T06:00:00Z"));
    assertEquals(1600, baseToday(w), "the old 06:00 boundary does not reset a second time");
    w.now.set(Instant.parse("2026-12-10T04:00:00Z"));
    assertEquals(0, baseToday(w), "and the next day resets at the new hour");
  }

  @Test void movingTheWeeklyResetDayKeepsTheWeekAndItsMissionsUntilTheFirstNewBoundary() {
    PaseRules monday = rules(o -> pools(o, 0, list(), 1, list(mission("w-kill", "killMobs", 10, 1000))));
    World w = new World(monday, "2026-12-09T12:00:00Z");
    w.engine.progressAll(id, MissionType.KILL_MOBS, 4, null, d -> true);
    assertEquals("2026-12-07", w.player().weekStart);
    /* Wednesday: the reset day moves to Friday. The week key would go back to the 4th: it stays on the 7th, with its counters and its missions. */
    w.reload(rules(o -> {
      pools(o, 0, list(), 1, list(mission("w-kill", "killMobs", 10, 1000)));
      o.getAsJsonObject("weekly").addProperty("resetDay", "FRIDAY");
    }));
    assertEquals(List.of("w-kill"), w.week());
    assertEquals(4, w.engine.weekly(id).lines().get(0).progress());
    assertEquals("2026-12-07", w.player().weekStart, "no warning-and-rewind: the saved week is only one week or less ahead");
    w.now.set(Instant.parse("2026-12-11T03:59:00Z"));
    assertEquals(4, w.engine.weekly(id).lines().get(0).progress());
    w.now.set(Instant.parse("2026-12-11T04:00:00Z"));
    assertEquals(0, w.engine.weekly(id).lines().get(0).progress(), "the first Friday resets, once");
    assertEquals("2026-12-11", w.player().weekStart);
    w.engine.progressAll(id, MissionType.KILL_MOBS, 2, null, d -> true);
    w.now.set(Instant.parse("2026-12-14T04:00:00Z"));
    assertEquals(2, w.engine.weekly(id).lines().get(0).progress(), "the old Monday boundary does not reset again");
    w.now.set(Instant.parse("2026-12-18T04:00:00Z"));
    assertEquals(0, w.engine.weekly(id).lines().get(0).progress());
  }

  @Test void movingTheWeeklyResetDayToAnEarlierOneResetsOnceAndASavedWeekAWholeWeekAheadStillCountsAsTheCurrent() {
    World w = new World(rules(o -> pools(o, 0, list(), 1, list(mission("w-kill", "killMobs", 10, 1000)))), "2026-12-10T12:00:00Z");
    w.engine.progressAll(id, MissionType.KILL_MOBS, 4, null, d -> true);
    w.reload(rules(o -> {
      pools(o, 0, list(), 1, list(mission("w-kill", "killMobs", 10, 1000)));
      o.getAsJsonObject("weekly").addProperty("resetDay", "WEDNESDAY");
    }));
    assertEquals(0, w.engine.weekly(id).lines().get(0).progress(), "Wednesday's boundary was already behind: one reset now");
    assertEquals("2026-12-09", w.player().weekStart);
    w.engine.progressAll(id, MissionType.KILL_MOBS, 3, null, d -> true);
    w.now.set(Instant.parse("2026-12-15T12:00:00Z"));
    assertEquals(3, w.engine.weekly(id).lines().get(0).progress(), "and not again before the next Wednesday");
    w.player().weekStart = "2099-01-05";
    assertEquals(3, w.engine.weekly(id).lines().get(0).progress());
    assertEquals("2026-12-09", w.player().weekStart);
  }

  @Test void onlyMovingTheResetEarlierOrTheDayBackwardsResetsRightNowAndItNeedsTheSameDraftTwice() {
    java.time.LocalTime four = java.time.LocalTime.of(4, 0), six = java.time.LocalTime.of(6, 0);
    java.time.DayOfWeek mon = java.time.DayOfWeek.MONDAY;
    Instant thursday = Instant.parse("2026-12-10T12:00:00Z"), early = Instant.parse("2026-12-09T05:00:00Z");
    ZoneId utc = ZoneOffset.UTC;
    assertEquals(List.of(false, true), asList(MissionsDraft.resetsNow(thursday, utc, four, mon, four, java.time.DayOfWeek.WEDNESDAY)), "the Wednesday boundary already passed");
    assertEquals(List.of(false, false), asList(MissionsDraft.resetsNow(thursday, utc, four, mon, four, java.time.DayOfWeek.FRIDAY)), "Friday is still ahead");
    assertEquals(List.of(false, false), asList(MissionsDraft.resetsNow(early, utc, four, mon, six, mon)), "later hour: nothing resets now");
    assertEquals(List.of(true, false), asList(MissionsDraft.resetsNow(early, utc, six, mon, four, mon)), "earlier hour: the boundary of 04:00 passed");
    assertEquals(List.of(false, false), asList(MissionsDraft.resetsNow(early, utc, four, mon, four, mon)));
    MissionsDraft d = draft();
    String before = d.signature();
    assertEquals(before, draft().signature(), "the same draft gives the same signature");
    d.setSetting("resetDay", 3);
    String asked = d.signature();
    assertFalse(before.equals(asked));
    d.setSetting("perDay", 3);
    assertFalse(asked.equals(d.signature()), "any other edit asks again");
  }

  private static List<Boolean> asList(boolean[] v) { return List.of(v[0], v[1]); }

  @Test void aDisabledMissionWithAHugeIdOrFilterIsRefusedWhenTheEditorOpensIt() {
    JsonObject o = JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
    JsonObject first = o.getAsJsonObject("missions").getAsJsonArray("pool").get(0).getAsJsonObject();
    first.addProperty("enabled", false);
    com.google.gson.JsonArray filter = new com.google.gson.JsonArray();
    filter.add("minecraft:" + "x".repeat(150));
    first.add("filter", filter);
    assertThrows(RuntimeException.class, () -> PaseMissionsJson.read(o.toString()));
  }

  @Test void pinsOnlyKeepTheLatestDaysAndWeeks() {
    BoardPins pins = new BoardPins();
    List<MissionDef> one = List.of(MissionDef.of("a", MissionType.FISH, 1, 1, 1));
    for (int i = 0; i < 30; i++) {
      pins.pinDay(LocalDate.parse("2026-11-01").plusDays(i), one);
      pins.pinWeek(LocalDate.parse("2026-11-01").plusDays(i), one);
    }
    pins.prune(LocalDate.parse("2026-11-30"));
    assertNull(pins.day(LocalDate.parse("2026-11-20")));
    assertNotNull(pins.day(LocalDate.parse("2026-11-29")));
    assertNull(pins.week(LocalDate.parse("2026-11-01")));
    assertNotNull(pins.week(LocalDate.parse("2026-11-20")));
    pins.pinDay(LocalDate.parse("2026-11-29"), List.of());
    assertEquals(one, pins.day(LocalDate.parse("2026-11-29")), "the first pin of a date wins");
  }
}
