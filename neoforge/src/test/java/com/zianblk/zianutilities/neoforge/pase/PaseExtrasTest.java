package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.MissionBoard;
import com.zianblk.zianutilities.core.pase.MissionDef;
import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseEngine;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PaseRules;
import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.pase.PrizeClaimer;
import com.zianblk.zianutilities.core.pase.PrizePlanner;
import com.zianblk.zianutilities.core.pase.Season;
import com.zianblk.zianutilities.core.pase.SeasonBook;
import com.zianblk.zianutilities.core.pase.SeasonRewards;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pass extras without Minecraft: page navigation, "missing XP", the roulette of the extra levels and the weekly challenges. */
class PaseExtrasTest {
  private static final String CUR = "temporada-2";
  private final UUID id = UUID.randomUUID();
  private final SeasonRewards example = PaseSeasonExample.build(200);
  private final PaseRules rules = PaseRules.defaults();

  // ---------------------------------------------------------------- navigation

  @Test void myLevelIsThePageOfTheLevelAndTheExtraPageOnceThePassIsDone() {
    assertEquals(0, PaseScreenModel.myPage(rules, 0, 0, true));
    assertEquals(2, PaseScreenModel.myPage(rules, 15, 0, true));
    assertEquals(28, PaseScreenModel.myPage(rules, 199, 0, true));
    int normal = PaseScreenModel.normalPages(rules);
    assertEquals(normal, PaseScreenModel.myPage(rules, 200, 0, true));
    assertEquals(normal + 1, PaseScreenModel.myPage(rules, 200, 8, true));
    assertEquals(normal - 1, PaseScreenModel.myPage(rules, 200, 8, false));
    assertTrue(PaseScreenModel.myPage(rules, 200, 100_000, true) < PaseScreenModel.pages(rules, true));
  }

  @Test void theFirstClaimablePageIsTheLowestPageWithAPendingPrizeOfThatSeason() {
    PlayerPase p = new PlayerPase(id);
    assertEquals(-1, PaseScreenModel.firstClaimablePage(p, rules, CUR, true));
    add(p, CUR, Prize.Track.EXTRA, 5, Prize.State.PENDING);
    assertEquals(PaseScreenModel.normalPages(rules), PaseScreenModel.firstClaimablePage(p, rules, CUR, true));
    add(p, CUR, Prize.Track.PREMIUM, 15, Prize.State.PENDING);
    assertEquals(2, PaseScreenModel.firstClaimablePage(p, rules, CUR, true));
    add(p, CUR, Prize.Track.FREE, 3, Prize.State.DELIVERED);
    add(p, "temporada-1", Prize.Track.FREE, 1, Prize.State.PENDING);
    assertEquals(2, PaseScreenModel.firstClaimablePage(p, rules, CUR, true));
    assertEquals(0, PaseScreenModel.firstClaimablePage(p, rules, "temporada-1", false));
    PlayerPase onlyExtra = new PlayerPase(id);
    add(onlyExtra, CUR, Prize.Track.EXTRA, 5, Prize.State.PENDING);
    assertEquals(-1, PaseScreenModel.firstClaimablePage(onlyExtra, rules, CUR, false), "the previous season has no extra levels");
  }

  private static void add(PlayerPase p, String season, Prize.Track track, int level, Prize.State state) {
    Prize z = new Prize(season, track, level, "0", PaseReward.item("minecraft:bread", 1, null));
    z.state = state;
    p.prizes.put(z.id, z);
  }

  // ---------------------------------------------------------------- missing XP

  @Test void missingXpCountsFromWhereThePlayerIsAndTheExtraWaitsForTheWholePass() {
    /* Level 3 with 100 XP into the next: level 5 is 2 * 800 - 100 away. */
    assertEquals(1500, PaseScreenModel.xpMissing(200, 800, 1500, false, 5, 3, 100, 0, 0));
    assertEquals(700, PaseScreenModel.xpMissing(200, 800, 1500, false, 4, 3, 100, 0, 0));
    assertEquals(0, PaseScreenModel.xpMissing(200, 800, 1500, false, 3, 3, 100, 0, 0));
    /* Extra level 2 at level 198 with 0 extra XP: 2 normal levels plus 2 extra levels. */
    assertEquals(2 * 800 + 2 * 1500, PaseScreenModel.xpMissing(200, 800, 1500, true, 2, 198, 0, 0, 0));
    assertEquals(1500, PaseScreenModel.xpMissing(200, 800, 1500, true, 2, 200, 0, 1, 0));
    assertEquals(0, PaseScreenModel.xpMissing(200, 800, 1500, true, 1, 200, 0, 1, 0));
  }

  // ---------------------------------------------------------------- roulette

  /** A gateway that refuses while {@code full} and counts how many times it really gave. */
  private static final class Gate implements PrizeClaimer.Gateway {
    boolean full;
    int gave;

    @Override public String check(Prize prize) { return full ? "INVENTORY_FULL" : null; }

    @Override public PrizeClaimer.Outcome give(Prize prize) {
      gave++;
      return PrizeClaimer.Outcome.delivered();
    }
  }

  private PlayerPase premiumPlayer() {
    PlayerPase p = new PlayerPase(id);
    p.progress(CUR).xp = rules.totalXp();
    p.progress(CUR).extraXp = 5L * rules.extraLevelXp();
    p.premium.add(CUR);
    PrizePlanner.sync(p, rules, List.of(CUR), s -> example, 1L);
    return p;
  }

  private PrizeClaimer.Report claim(PlayerPase p, Gate gate, int limit) {
    return PrizeClaimer.claim(p, gate, pl -> { }, m -> { }, 2L, limit);
  }

  @Test void theRouletteShowsTheOneThePlannerAlreadyDrewAndNeverDrawsAgain() {
    PlayerPase p = premiumPlayer();
    Prize extra = p.prizes.get(Prize.idOf(CUR, Prize.Track.EXTRA, 5, "0"));
    PaseReward drawn = LootTable.draw(example.loot(), LootTable.seed(id, CUR, 5));
    assertEquals(PaseScreenModel.reward(drawn), PaseScreenModel.reward(extra.reward));
    Gate gate = new Gate();
    PaseScreenModel.Roulette r = PaseScreenModel.roulette(claim(p, gate, Integer.MAX_VALUE), example, true);
    assertEquals(5, r.level());
    assertTrue(r.delivered());
    assertEquals(PaseScreenModel.reward(drawn), r.result());
    assertEquals(PaseScreenModel.MAX_FILLERS, r.fillers().size());
    /* The same claim again picks no roulette: the prize is delivered and nothing is left to show. */
    assertNull(PaseScreenModel.roulette(claim(p, gate, Integer.MAX_VALUE), example, true));
  }

  @Test void withTheOptionOffTheResultComesWithoutFillersAndACommandIsNeverRevealed() {
    PlayerPase p = premiumPlayer();
    PaseScreenModel.Roulette r = PaseScreenModel.roulette(claim(p, new Gate(), Integer.MAX_VALUE), example, false);
    assertTrue(r.delivered());
    assertTrue(r.fillers().isEmpty());
    SeasonRewards withCommand = new SeasonRewards(50, example.levels(), 5, List.of(new LootTable.Entry(1, PaseReward.command("say secreto {player}"))));
    PlayerPase q = new PlayerPase(UUID.randomUUID());
    q.progress(CUR).xp = rules.totalXp();
    q.progress(CUR).extraXp = 5L * rules.extraLevelXp();
    q.premium.add(CUR);
    PrizePlanner.sync(q, rules, List.of(CUR), s -> withCommand, 1L);
    PaseScreenModel.Roulette c = PaseScreenModel.roulette(claim(q, new Gate(), Integer.MAX_VALUE), withCommand, true);
    assertEquals(PaseScreenModel.Kind.HIDDEN, c.result().kind());
    assertTrue(c.fillers().stream().allMatch(f -> f.kind() == PaseScreenModel.Kind.HIDDEN));
  }

  @Test void aFullInventoryLeavesTheCardPendingAndARetryDeliversExactlyOnce() {
    PlayerPase p = premiumPlayer();
    for (Prize z : p.prizes.values()) if (z.track != Prize.Track.EXTRA) z.state = Prize.State.DELIVERED;
    Gate gate = new Gate();
    gate.full = true;
    PaseScreenModel.Roulette pending = PaseScreenModel.roulette(claim(p, gate, Integer.MAX_VALUE), example, true);
    assertFalse(pending.delivered());
    assertTrue(pending.fillers().isEmpty());
    assertEquals(0, gate.gave);
    assertEquals(1, PaseScreenModel.blocked(p));
    var page = PaseScreenModel.page(p, rules, example, CUR, true, PaseScreenModel.normalPages(rules));
    assertEquals(PaseScreenModel.CellState.RETRY, page.rows().get(4).paid().state());
    /* The player makes room and retries through the same claim. */
    gate.full = false;
    PaseScreenModel.Roulette done = PaseScreenModel.roulette(claim(p, gate, Integer.MAX_VALUE), example, true);
    assertTrue(done.delivered());
    assertEquals(pending.result(), done.result());
    assertEquals(1, gate.gave);
    assertEquals(0, PaseScreenModel.blocked(p));
    assertNull(PaseScreenModel.roulette(claim(p, gate, Integer.MAX_VALUE), example, true));
    assertEquals(1, gate.gave);
    assertEquals(PaseScreenModel.CellState.CLAIMED, PaseScreenModel.page(p, rules, example, CUR, true, PaseScreenModel.normalPages(rules)).rows().get(4).paid().state());
  }

  // ---------------------------------------------------------------- weekly challenges

  private static PaseConfig config(Consumer<JsonObject> change) {
    JsonObject o = JsonParser.parseString(PaseConfig.defaultJson().replace("\"zone\": \"\"", "\"zone\": \"UTC\"")).getAsJsonObject();
    change.accept(o);
    return PaseConfig.parse(o.toString());
  }

  private static JsonObject mission(String id, String type, int target, int xp, String dim) {
    JsonObject m = new JsonObject();
    m.addProperty("id", id);
    m.addProperty("type", type);
    m.addProperty("target", target);
    m.addProperty("xp", xp);
    m.addProperty("weight", 10);
    if (dim != null) m.addProperty("requiresDimension", dim);
    return m;
  }

  private static void weekly(JsonObject o, int perWeek, int cap, JsonObject... pool) {
    JsonObject w = o.getAsJsonObject("weekly");
    w.addProperty("perWeek", perWeek);
    w.addProperty("weeklyCap", cap);
    JsonArray a = new JsonArray();
    for (JsonObject m : pool) a.add(m);
    w.add("pool", a);
  }

  /** An engine at a moving instant. */
  private final class Rig {
    final AtomicReference<Instant> now;
    final Map<UUID, PlayerPase> players = new HashMap<>();
    final PaseEngine engine;

    Rig(PaseRules r, String start) {
      now = new AtomicReference<>(Instant.parse(start));
      var book = new SeasonBook(Season.ofMonths(CUR, Instant.parse("2026-12-01T00:00:00Z"), 2, ZoneOffset.UTC), Season.ofMonths("temporada-1", Instant.parse("2026-10-01T00:00:00Z"), 2, ZoneOffset.UTC));
      Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
      };
      engine = new PaseEngine(r, book, uuid -> players.computeIfAbsent(uuid, PlayerPase::new), clock);
    }

    PlayerPase player() { return players.computeIfAbsent(id, PlayerPase::new); }
  }

  @Test void theWeekStartsOnTheResetDayAtTheDailyResetHour() {
    PaseRules r = config(o -> { }).rules();
    Rig rig = new Rig(r, "2026-12-07T03:59:00Z");
    assertEquals(java.time.DayOfWeek.MONDAY, r.weekly().resetDay());
    assertEquals(LocalDate.parse("2026-11-30"), rig.engine.weekOf(Instant.parse("2026-12-07T03:59:00Z")));
    assertEquals(LocalDate.parse("2026-12-07"), rig.engine.weekOf(Instant.parse("2026-12-07T04:00:00Z")));
    assertEquals(LocalDate.parse("2026-12-07"), rig.engine.weekOf(Instant.parse("2026-12-13T23:00:00Z")));
    assertEquals(LocalDate.parse("2026-12-07"), rig.engine.weekOf(Instant.parse("2026-12-14T03:59:59Z")));
    assertEquals(LocalDate.parse("2026-12-14"), rig.engine.weekOf(Instant.parse("2026-12-14T04:00:00Z")));
    /* Another reset day and hour: Thursday 06:30. */
    PaseRules thursday = config(o -> {
      o.getAsJsonObject("weekly").addProperty("resetDay", "thursday");
      o.getAsJsonObject("daily").addProperty("resetTime", "06:30");
    }).rules();
    Rig t = new Rig(thursday, "2026-12-10T12:00:00Z");
    assertEquals(LocalDate.parse("2026-12-03"), t.engine.weekOf(Instant.parse("2026-12-10T06:29:00Z")));
    assertEquals(LocalDate.parse("2026-12-10"), t.engine.weekOf(Instant.parse("2026-12-10T06:30:00Z")));
    assertEquals(7 * 86400 - 19800, PaseScreenModel.secondsToWeeklyReset(thursday, Instant.parse("2026-12-03T12:00:00Z")));
  }

  @Test void secondsToTheWeeklyResetCountDownToTheNextResetDay() {
    PaseRules r = config(o -> { }).rules();
    assertEquals(3600, PaseScreenModel.secondsToWeeklyReset(r, Instant.parse("2026-12-07T03:00:00Z")));
    assertEquals(7 * 86400 - 3600, PaseScreenModel.secondsToWeeklyReset(r, Instant.parse("2026-12-07T05:00:00Z")));
    assertEquals(6 * 86400 + 4 * 3600, PaseScreenModel.secondsToWeeklyReset(r, Instant.parse("2026-12-08T00:00:00Z")));
  }

  @Test void theWeeklyDrawIsTheSameAllWeekDiffersBetweenWeeksAndOnlyOpensTheUnlockedDimensions() {
    PaseRules r = config(o -> { }).rules();
    LocalDate w1 = LocalDate.parse("2026-12-07");
    var first = MissionBoard.forWeek(w1, r);
    assertEquals(3, first.size());
    assertEquals(first, MissionBoard.forWeek(w1, r));
    assertEquals(3, first.stream().map(MissionDef::type).distinct().count());
    Set<List<String>> sets = new HashSet<>();
    for (int i = 0; i < 12; i++) {
      var board = MissionBoard.forWeek(w1.plusWeeks(i), r);
      sets.add(board.stream().map(MissionDef::id).toList());
      assertTrue(board.stream().allMatch(d -> d.dimension().equals(MissionDef.OVERWORLD)), "only the overworld is open");
    }
    assertTrue(sets.size() > 3, "the weeks differ");
    PaseRules all = config(o -> o.getAsJsonObject("missions").add("unlockedDimensions", JsonParser.parseString("[\"minecraft:overworld\",\"minecraft:the_nether\",\"minecraft:the_end\"]"))).rules();
    boolean other = false;
    for (int i = 0; i < 40; i++) other |= MissionBoard.forWeek(w1.plusWeeks(i), all).stream().anyMatch(d -> !d.dimension().equals(MissionDef.OVERWORLD));
    assertTrue(other, "the Nether and the End come up once opened");
    assertTrue(rules.weekly().pool().stream().filter(d -> d.dimension().equals(MissionDef.OVERWORLD)).allMatch(d -> d.xp() == 1000));
  }

  @Test void aWeeklyChallengePaysOutsideTheDailyCapsWithItsOwnWeeklyCap() {
    PaseRules r = config(o -> weekly(o, 2, 1500, mission("w-kill", "killMobs", 5, 1000, null), mission("w-fish", "fish", 3, 1000, null))).rules();
    Rig rig = new Rig(r, "2026-12-09T12:00:00Z");
    PlayerPase p = rig.player();
    var done = rig.engine.progressAll(id, MissionType.KILL_MOBS, 5, null, d -> true);
    var weeklyDone = done.stream().filter(PaseEngine.MissionResult::weekly).toList();
    assertEquals(1, weeklyDone.size());
    assertTrue(weeklyDone.get(0).completed());
    assertEquals(1000, weeklyDone.get(0).grant().applied());
    assertEquals(1000, p.xp("temporada-1"), "the XP fills the previous season first, like every source");
    assertEquals(0, p.baseToday, "the daily cap is untouched");
    assertTrue(p.perSource.isEmpty(), "and so is the mission cap");
    /* The second one only gets what is left of the week. */
    var second = rig.engine.progressAll(id, MissionType.FISH, 3, null, d -> true);
    assertEquals(500, second.stream().filter(PaseEngine.MissionResult::weekly).findFirst().orElseThrow().grant().applied());
    assertEquals(1500, p.weeklyXp);
    assertEquals(1500, p.xp("temporada-1"));
    var view = rig.engine.weekly(id);
    assertEquals(1500, view.xp());
    assertEquals(1500, view.cap());
    assertTrue(view.lines().stream().allMatch(PaseEngine.MissionLine::done));
    /* The cap of the week does not eat the daily one: a normal grant still gets all its XP. */
    assertEquals(1600, rig.engine.grant(id, "boss", 1600).applied());
    assertEquals(1600, p.baseToday);
  }

  @Test void theWeekResetsOnMondayAtTheResetHourAndKeepsTheProgressBefore() {
    PaseRules r = config(o -> weekly(o, 1, 3000, mission("w-kill", "killMobs", 10, 1000, null))).rules();
    Rig rig = new Rig(r, "2026-12-07T10:00:00Z");
    rig.engine.progressAll(id, MissionType.KILL_MOBS, 4, null, d -> true);
    assertEquals(4, rig.engine.weekly(id).lines().get(0).progress());
    rig.now.set(Instant.parse("2026-12-14T03:59:00Z"));
    assertEquals(4, rig.engine.weekly(id).lines().get(0).progress(), "still the same week one minute before the reset");
    rig.now.set(Instant.parse("2026-12-14T04:00:00Z"));
    assertEquals(0, rig.engine.weekly(id).lines().get(0).progress());
    assertEquals(0, rig.engine.weekly(id).xp());
    assertEquals("2026-12-14", rig.player().weekStart);
    /* A clock that goes back never wipes the week that counted. */
    rig.engine.progressAll(id, MissionType.KILL_MOBS, 2, null, d -> true);
    rig.now.set(Instant.parse("2026-12-10T10:00:00Z"));
    assertEquals(2, rig.engine.weekly(id).lines().get(0).progress());
  }

  @Test void aTradeCountsOncePerVillagerAndLevelAllWeekEvenAfterTheDailyReset() {
    PaseRules r = config(o -> weekly(o, 1, 3000, mission("w-trade", "trade", 3, 1000, null))).rules();
    Rig rig = new Rig(r, "2026-12-08T10:00:00Z");
    rig.engine.progressAll(id, MissionType.TRADE, 1, "aldeano:1", d -> true);
    rig.engine.progressAll(id, MissionType.TRADE, 1, "aldeano:1", d -> true);
    rig.now.set(Instant.parse("2026-12-09T10:00:00Z"));
    rig.engine.progressAll(id, MissionType.TRADE, 1, "aldeano:1", d -> true);
    assertEquals(1, rig.engine.weekly(id).lines().get(0).progress());
    rig.engine.progressAll(id, MissionType.TRADE, 1, "aldeano:2", d -> true);
    assertEquals(2, rig.engine.weekly(id).lines().get(0).progress());
  }

  @Test void aWeeklyDeliveryThatCannotBeSavedGivesNeitherProgressNorXp() {
    PaseRules r = config(o -> weekly(o, 1, 3000, mission("w-give", "deliverItems", 64, 1000, null))).rules();
    Rig rig = new Rig(r, "2026-12-09T12:00:00Z");
    PlayerPase p = rig.player();
    var failed = rig.engine.deliver(id, "w-give", 64, pl -> { throw new IOException("disco lleno"); });
    assertEquals(PaseEngine.DeliverStatus.SAVE_FAILED, failed.status());
    assertEquals(0, failed.taken());
    assertTrue(p.weeklyProgress.isEmpty());
    assertEquals(0, p.weeklyXp);
    assertEquals(0, p.xp("temporada-1") + p.xp(CUR));
    var ok = rig.engine.deliver(id, "w-give", 70, pl -> { });
    assertEquals(PaseEngine.DeliverStatus.DELIVERED, ok.status());
    assertEquals(64, ok.taken());
    assertTrue(ok.result().weekly() && ok.result().completed());
    assertEquals(1000, p.weeklyXp);
    assertEquals(PaseEngine.DeliverStatus.NOT_OPEN, rig.engine.deliver(id, "w-give", 64, pl -> { }).status());
  }

  @Test void dailyAndWeeklyIdsCannotCollide() {
    assertThrows(IllegalArgumentException.class, () -> config(o -> weekly(o, 1, 3000, mission("fish", "fish", 3, 100, null))));
    assertTrue(rules.missions().stream().noneMatch(d -> rules.weekly().pool().stream().anyMatch(w -> w.id().equals(d.id()))));
  }

  @Test void theWeeklySectionIsValidated() {
    assertThrows(IllegalArgumentException.class, () -> config(o -> o.getAsJsonObject("weekly").addProperty("resetDay", "lunes")));
    assertThrows(IllegalArgumentException.class, () -> config(o -> o.getAsJsonObject("weekly").addProperty("perWeek", 9)));
    assertThrows(IllegalArgumentException.class, () -> config(o -> o.getAsJsonObject("weekly").addProperty("weeklyCap", -1)));
    assertThrows(IllegalArgumentException.class, () -> config(o -> o.getAsJsonObject("weekly").addProperty("surprise", 1)));
    assertThrows(IllegalArgumentException.class, () -> config(o -> o.getAsJsonObject("ui").addProperty("rouletteEnabled", "yes")));
    assertTrue(config(o -> { }).rouletteEnabled());
    assertFalse(config(o -> o.getAsJsonObject("ui").addProperty("rouletteEnabled", false)).rouletteEnabled());
    assertEquals(3, config(o -> { }).rules().weekly().perWeek());
    assertEquals(3000, config(o -> { }).rules().weekly().weeklyCap());
  }

  // ---------------------------------------------------------------- config migration 2 -> 3

  private static String v2Text() {
    JsonObject o = JsonParser.parseString(PaseConfig.defaultJson()).getAsJsonObject();
    o.addProperty("formatVersion", 2);
    o.remove("weekly");
    o.remove("ui");
    o.getAsJsonObject("missions").addProperty("perDay", 6);
    return o.toString();
  }

  @Test void aVersionTwoFileGetsTheDefaultWeeklySectionAndKeepsItsSettings() {
    PaseConfig c = PaseConfig.parse(v2Text());
    assertEquals(6, c.rules().missionsPerDay());
    assertEquals(PaseRules.Weekly.defaults(), c.rules().weekly());
    assertTrue(c.rouletteEnabled());
  }

  @Test void aVersionTwoFileMigratesOnDiskKeepingABackupAndNeverOverwritingAnOlderOne(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("zianutilities-pase.json");
    String v2 = v2Text();
    Files.writeString(file, v2);
    Files.writeString(dir.resolve("zianutilities-pase.json.bak"), "old backup");
    PaseConfig c = PaseConfig.load(file);
    assertEquals(6, c.rules().missionsPerDay());
    assertEquals("old backup", Files.readString(dir.resolve("zianutilities-pase.json.bak")));
    assertEquals(v2, Files.readString(dir.resolve("zianutilities-pase.json.bak2")));
    JsonObject written = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    assertEquals(3, written.get("formatVersion").getAsInt());
    assertTrue(written.has("weekly") && written.has("ui"));
    assertEquals(c.rules(), PaseConfig.load(file).rules());
    assertFalse(Files.exists(dir.resolve("zianutilities-pase.json.bak3")), "a file already on version 3 is not migrated again");
  }

  @Test void aBrokenVersionTwoFileFailsClosedAndIsLeftAlone(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("zianutilities-pase.json");
    String broken = v2Text().replace("\"perDay\":6", "\"perDay\":\"muchas\"");
    Files.writeString(file, broken);
    assertThrows(IllegalArgumentException.class, () -> PaseConfig.load(file));
    assertEquals(broken, Files.readString(file));
    assertFalse(Files.exists(dir.resolve("zianutilities-pase.json.bak")));
    /* A version 2 file cannot already carry the weekly section: it is not understood, not silently overwritten. */
    JsonObject both = JsonParser.parseString(v2Text()).getAsJsonObject();
    both.add("weekly", new JsonObject());
    assertThrows(IllegalArgumentException.class, () -> PaseConfig.parse(both.toString()));
  }

  @Test void thePlayerFileKeepsTheWeeklyCountersAndAnOlderOneReadsAsEmpty() {
    PlayerPase p = new PlayerPase(id);
    p.weekStart = "2026-12-07";
    p.weeklyXp = 1000;
    p.weeklyProgress.put("w-kill", 40);
    p.weeklyDone.add("w-fish");
    p.weeklyTrades.add("w-trade:abc:2");
    PlayerPase back = PaseStateJson.readPlayer(PaseStateJson.writePlayer(p), id);
    assertEquals("2026-12-07", back.weekStart);
    assertEquals(1000, back.weeklyXp);
    assertEquals(Map.of("w-kill", 40), back.weeklyProgress);
    assertEquals(Set.of("w-fish"), back.weeklyDone);
    assertEquals(Set.of("w-trade:abc:2"), back.weeklyTrades);
    JsonObject old = JsonParser.parseString(PaseStateJson.writePlayer(p)).getAsJsonObject();
    for (String k : List.of("weekStart", "weeklyXp", "weeklyProgress", "weeklyDone", "weeklyTrades")) old.remove(k);
    PlayerPase empty = PaseStateJson.readPlayer(old.toString(), id);
    assertEquals("", empty.weekStart);
    assertTrue(empty.weeklyProgress.isEmpty() && empty.weeklyDone.isEmpty() && empty.weeklyTrades.isEmpty());
    assertNotEquals(0, p.weeklyXp);
  }
  @Test void aBadWeeklyFieldInThePlayerFileFailsClosed() {
    PlayerPase p = new PlayerPase(id);
    p.weekStart = "2026-12-07";
    p.weeklyProgress.put("w-kill", 4);
    JsonObject base = JsonParser.parseString(PaseStateJson.writePlayer(p)).getAsJsonObject();
    JsonObject badDate = base.deepCopy();
    badDate.addProperty("weekStart", "la semana que viene");
    assertThrows(RuntimeException.class, () -> PaseStateJson.readPlayer(badDate.toString(), id));
    JsonObject negative = base.deepCopy();
    negative.getAsJsonObject("weeklyProgress").addProperty("w-kill", -3);
    assertThrows(IllegalArgumentException.class, () -> PaseStateJson.readPlayer(negative.toString(), id));
    JsonObject legacyKey = base.deepCopy();
    legacyKey.getAsJsonObject("weeklyProgress").addProperty("FISH", 5);
    assertEquals(5, PaseStateJson.readPlayer(legacyKey.toString(), id).weeklyProgress.get("fish"), "the ids go through the same mapping as the daily ones");
  }

  @Test void thePlayerFileIsVersionThreeReadsVersionTwoAndRefusesNewerWithoutRewriting() {
    PlayerPase p = new PlayerPase(id);
    assertEquals(3, JsonParser.parseString(PaseStateJson.writePlayer(p)).getAsJsonObject().get("formatVersion").getAsInt());
    JsonObject v2 = JsonParser.parseString(PaseStateJson.writePlayer(p)).getAsJsonObject();
    v2.addProperty("formatVersion", 2);
    for (String k : List.of("weekStart", "weeklyXp", "weeklyProgress", "weeklyDone", "weeklyTrades")) v2.remove(k);
    assertEquals("", PaseStateJson.readPlayer(v2.toString(), id).weekStart);
    JsonObject future = JsonParser.parseString(PaseStateJson.writePlayer(p)).getAsJsonObject();
    future.addProperty("formatVersion", 4);
    assertThrows(IllegalArgumentException.class, () -> PaseStateJson.readPlayer(future.toString(), id));
  }

  @Test void aSavedWeekAheadOfTheCurrentOneCountsAsTheCurrentAndDoesNotFreezeTheReset() {
    PaseRules r = config(o -> weekly(o, 1, 3000, mission("w-kill", "killMobs", 10, 1000, null))).rules();
    Rig rig = new Rig(r, "2026-12-09T12:00:00Z");
    PlayerPase p = rig.player();
    rig.engine.progressAll(id, MissionType.KILL_MOBS, 3, null, d -> true);
    p.weekStart = "2099-01-05";
    assertEquals(3, rig.engine.weekly(id).lines().get(0).progress(), "the counters are kept");
    assertEquals("2026-12-07", p.weekStart);
    rig.now.set(Instant.parse("2026-12-14T04:00:00Z"));
    assertEquals(0, rig.engine.weekly(id).lines().get(0).progress(), "and the next week still resets them");
  }

  @Test void theWeeklyCapHasItsOwnMessageAndAFullCapRefusesADeliveryWithoutTakingAnything() {
    PaseRules r = config(o -> weekly(o, 2, 1000, mission("w-kill", "killMobs", 5, 1000, null), mission("w-give", "deliverItems", 64, 1000, null))).rules();
    Rig rig = new Rig(r, "2026-12-09T12:00:00Z");
    PlayerPase p = rig.player();
    var done = rig.engine.progressAll(id, MissionType.KILL_MOBS, 5, null, d -> true);
    assertEquals(List.of(), done.stream().filter(PaseEngine.MissionResult::weekly).findFirst().orElseThrow().grant().caps(), "exactly the cap is not yet over it");
    var refused = rig.engine.deliver(id, "w-give", 64, pl -> { throw new AssertionError("nothing must be saved"); });
    assertEquals(PaseEngine.DeliverStatus.WEEK_CAP, refused.status());
    assertEquals(0, refused.taken());
    assertTrue(p.weeklyProgress.getOrDefault("w-give", 0) == 0);
    assertEquals(1000, p.weeklyXp);
    assertTrue(PaseMessages.capReached("week", "04:00").getString().contains("semanal"));
    assertNotEquals(PaseMessages.deliverCap().getString(), PaseMessages.deliverWeekCap().getString());
  }

  @Test void aPrizeOnlyCountsAsRefusedAfterARealRefusalNotAResumeOrAnAdminReopening() {
    Prize z = new Prize("temporada-1", Prize.Track.EXTRA, 5, "0", PaseReward.item("minecraft:elytra", 1, null));
    z.attempts = 1;
    z.reason = "INVENTORY_FULL";
    assertTrue(z.refused());
    z.reason = Prize.RESUME;
    assertFalse(z.refused());
    z.reason = Prize.ADMIN_REDELIVER;
    assertFalse(z.refused());
  }

  @Test void aPlayerArgumentTakesAUuidOrAName() {
    java.util.UUID id = java.util.UUID.randomUUID();
    assertEquals(id, PaseCommands.playerId(id.toString().toUpperCase(java.util.Locale.ROOT), n -> null), "Tebex sends the UUID");
    assertEquals(id, PaseCommands.playerId("Ian", n -> n.equals("Ian") ? id : null));
    assertNull(PaseCommands.playerId("Nadie", n -> null));
    assertNull(PaseCommands.playerId("1-1-1-1-1", n -> null), "not a canonical UUID: it is treated as a name");
  }

  @Test void aManualPremiumTransactionIsValidAndIdempotentKeyed() {
    String tx = PaseCommands.manualTransaction();
    assertTrue(tx.startsWith("manual-"));
    assertTrue(PaseTransactions.validId(tx));
    assertTrue(tx.matches("manual-[0-9]{8}-[0-9]{9}-[0-9a-f]{4}"), "milliseconds and a random suffix: " + tx);
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (int i = 0; i < 20; i++) seen.add(PaseCommands.manualTransaction());
    assertTrue(seen.size() >= 19, "two grants in the same millisecond almost never collide");
  }

  @Test void aPassCannotHaveMoreThan10000Levels() {
    var d = PaseRules.defaults();
    assertThrows(IllegalArgumentException.class, () -> new PaseRules(PaseRules.MAX_LEVELS + 1, d.xpPerLevel(), d.dailyCap(), d.boostCap(), d.boostFactor(), d.boostDays(), d.extraLevelXp(), d.maxExtraLevels(), d.resetTime(), d.zone(), d.seasonMonths(), d.streakEnabled(), d.sourceCaps(), d.missionsPerDay(), d.missions()));
  }
}
