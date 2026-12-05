package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zianblk.zianutilities.core.config.WeightedList;
import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.config.WeightedList.Row;
import com.zianblk.zianutilities.core.pase.LevelEvent;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PaseRules;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.Prize;
import com.zianblk.zianutilities.core.pase.PrizePlanner;
import com.zianblk.zianutilities.core.pase.RewardChecks;
import com.zianblk.zianutilities.core.pase.SeasonDraft;
import com.zianblk.zianutilities.core.pase.SeasonDraft.Track;
import com.zianblk.zianutilities.core.pase.SeasonRewards;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The generic weighted list, the season draft of the pass editor and the rules that need no Minecraft. */
class SeasonDraftTest {
  private static final Set<String> LIST = Set.of("say hola");
  private final SeasonRewards example = PaseSeasonExample.build(200);

  private static Row<String> row(int weight, boolean active, int min, int max) { return new Row<>("t", weight, active, min, max, "x"); }

  private static Problem check(PaseReward r, boolean op4, Set<String> existing) { return RewardChecks.check(r, op4, LIST, existing); }

  @Test void weightMustBePositiveOnWeightedLists() {
    var l = new WeightedList<>(true, List.of(row(5, true, 0, 0), row(0, true, 0, 0), row(-3, true, 0, 0)));
    var problems = l.validate(null);
    assertEquals(List.of(1, 2), problems.stream().map(Problem::row).toList());
    assertEquals(WeightedList.ERR_WEIGHT, problems.get(0).key());
    assertTrue(new WeightedList<>(false, List.of(row(0, true, 0, 0))).validate(null).isEmpty(), "unweighted lists have no weight rule");
  }

  @Test void minAboveMaxIsRejected() {
    var problems = new WeightedList<>(false, List.of(row(1, true, 5, 2), row(1, true, 2, 2))).validate(null);
    assertEquals(1, problems.size());
    assertEquals(WeightedList.ERR_RANGE, problems.get(0).key());
    assertEquals(List.of(5, 2), problems.get(0).args());
  }

  @Test void moveRemoveAddAndEdit() {
    var l = new WeightedList<>(true, List.of(row(1, true, 0, 0).withPayload("a"), row(2, true, 0, 0).withPayload("b"), row(3, true, 0, 0).withPayload("c")));
    assertTrue(l.move(2, -1));
    assertEquals(List.of("a", "c", "b"), l.rows().stream().map(Row::payload).toList());
    assertFalse(l.move(0, -1));
    assertFalse(l.move(2, 1));
    assertTrue(l.remove(0));
    assertFalse(l.remove(5));
    l.add(row(9, true, 0, 0).withPayload("d"));
    assertTrue(l.set(0, l.get(0).withWeight(7).withActive(false)));
    assertEquals(7, l.get(0).weight());
    assertFalse(l.get(0).active());
    assertEquals(3, l.size());
  }

  @Test void zeroWeightOrInactiveRowsNeverBreakTheDraw() {
    var l = new WeightedList<>(true, List.of(row(0, true, 0, 0).withPayload("zero"), row(4, false, 0, 0).withPayload("off"), row(-1, true, 0, 0).withPayload("neg"), row(2, true, 0, 0).withPayload("ok")));
    for (long seed = 0; seed < 200; seed++) assertEquals("ok", l.draw(seed));
    assertNull(new WeightedList<>(true, List.of(row(0, true, 0, 0))).draw(1));
    assertNull(new WeightedList<String>(true, List.of()).draw(1));
    /* The same holds for the real loot table: a disabled entry is skipped. */
    var on = new LootTable.Entry(1, PaseReward.item("minecraft:dirt", 1, null));
    var off = new LootTable.Entry(50, PaseReward.item("minecraft:stone", 1, null), false);
    for (long seed = 0; seed < 100; seed++) assertEquals(on.reward(), LootTable.draw(List.of(off, on), seed));
    assertNull(LootTable.draw(List.of(off), 3));
  }

  @Test void coinsMustBeInTheAveCoinsList() {
    assertNull(check(PaseReward.coins("avecoins:goldcoin", 5), false, Set.of()));
    assertNotNull(check(PaseReward.coins("avecoins:goldticket", 5), false, Set.of()));
    assertNotNull(check(PaseReward.coins("minecraft:gold_ingot", 5), true, Set.of()));
  }

  @Test void commandNeedsTheWhitelistAndOp4() {
    var cmd = PaseReward.command("say hola");
    assertNull(check(cmd, true, Set.of()));
    assertEquals(RewardChecks.ERR_OP4, check(cmd, false, Set.of()).key());
    assertNull(check(cmd, false, Set.of("say hola")), "a command already in the saved file stays for an OP 2");
    assertEquals(RewardChecks.ERR_LIST, check(PaseReward.command("op @a"), true, Set.of()).key());
    assertEquals(RewardChecks.ERR_LIST, check(PaseReward.command("op @a"), true, Set.of("op @a")).key(), "never allowed by being already in the file");
  }

  @Test void aDraftThatFailsReportsEveryProblemAndKeepsTheFileValueUntouched() {
    var d = SeasonDraft.of(example);
    assertTrue(d.validate(r -> check(r, true, Set.of())).stream().noneMatch(l -> l.problem().key().equals(RewardChecks.ERR_COIN)));
    assertTrue(d.add(Track.FREE, 3, PaseReward.command("say hola"), 1));
    assertTrue(d.add(Track.PREMIUM, 3, PaseReward.coins("avecoins:fake", 3), 1));
    assertTrue(d.add(Track.LOOT, 0, PaseReward.item("minecraft:dirt", 1, null), 5));
    assertTrue(d.setWeight(d.list(Track.LOOT, 0).size() - 1, 0));
    var problems = d.validate(r -> check(r, false, Set.of()));
    Set<String> keys = new HashSet<>();
    problems.forEach(p -> keys.add(p.problem().key()));
    assertEquals(Set.of(RewardChecks.ERR_OP4, RewardChecks.ERR_COIN, WeightedList.ERR_WEIGHT), keys);
    assertEquals(example, SeasonDraft.of(example).toRewards(), "the loaded season is not changed by the failed draft");
  }

  @Test void theDraftReachesTheLastLevelOfThePassNotThePokemonLevelCap() {
    assertEquals(50, example.levelCap(), "the file's levelCap is the Pokemon level cap");
    var d = SeasonDraft.of(example, 200);
    assertEquals(200, d.levelCap());
    assertTrue(d.add(Track.PREMIUM, 151, PaseReward.item("minecraft:apple", 1, null), 1));
    assertTrue(d.add(Track.FREE, 199, PaseReward.item("minecraft:apple", 1, null), 1));
    assertFalse(d.add(Track.FREE, 201, PaseReward.item("minecraft:apple", 1, null), 1));
    assertEquals(50, d.toRewards().levelCap(), "saving keeps the Pokemon level cap");
  }

  @Test void draftRoundTripsAndEditsKeepRewardIdsUnique() {
    assertEquals(example, SeasonDraft.of(example).toRewards());
    var d = SeasonDraft.of(example);
    int before = d.list(Track.FREE, 7).size();
    assertTrue(d.add(Track.FREE, 7, PaseReward.item("minecraft:apple", 2, "custom_name='\"X\"'"), 1));
    var rows = d.list(Track.FREE, 7).rows();
    assertEquals(before + 1, rows.size());
    Set<String> ids = new HashSet<>();
    rows.forEach(r -> assertTrue(ids.add(r.payload().id())));
    assertTrue(d.setQuantity(Track.FREE, 7, before, 64));
    assertEquals(64, d.list(Track.FREE, 7).get(before).payload().count());
    assertEquals("custom_name='\"X\"'", d.list(Track.FREE, 7).get(before).payload().components());
    assertFalse(d.setQuantity(Track.FREE, 7, before, 0));
    assertFalse(d.add(Track.FREE, 999, PaseReward.item("minecraft:apple", 1, null), 1));
    for (int i = d.list(Track.FREE, 7).size(); i < SeasonDraft.MAX_PER_LEVEL; i++) assertTrue(d.add(Track.FREE, 7, PaseReward.item("minecraft:apple", 1, null), 1));
    assertFalse(d.add(Track.FREE, 7, PaseReward.item("minecraft:apple", 1, null), 1), "the pass screen shows at most four per cell");
    assertFalse(d.changes().isEmpty());
  }

  @Test void lootEnabledFlagSurvivesTheFileAndOldFilesStillRead() {
    var d = SeasonDraft.of(example);
    assertTrue(d.setActive(0, false));
    String json = PaseRewardJson.toJson(d.toRewards());
    assertTrue(json.contains("\"enabled\": false"));
    assertFalse(PaseRewardJson.parseSeason(json, 200).loot().get(0).enabled());
    assertTrue(PaseRewardJson.parseSeason(PaseRewardJson.toJson(example), 200).loot().get(0).enabled(), "a file without the key is enabled");
    assertFalse(PaseRewardJson.toJson(example).contains("enabled"));
  }

  @Test void editingTheSeasonNeverChangesAPrizeAlreadyPlanned() {
    var rules = PaseRules.defaults();
    var player = new PlayerPase(UUID.randomUUID());
    String season = "temporada-2";
    player.progress(season).xp = 3L * rules.xpPerLevel();
    player.premium.add(season);
    PrizePlanner.sync(player, rules, List.of(season), s -> example, 1L);
    var planned = new java.util.HashMap<String, PaseReward>();
    player.prizes.values().forEach(z -> planned.put(z.id, z.reward));
    assertFalse(planned.isEmpty());
    var d = SeasonDraft.of(example);
    for (int level = 1; level <= 3; level++) {
      d.remove(Track.FREE, level, 0);
      d.add(Track.PREMIUM, level, PaseReward.item("minecraft:bedrock", 9, null), 1);
    }
    var edited = d.toRewards();
    PrizePlanner.sync(player, rules, List.of(season), s -> edited, 2L);
    planned.forEach((id, reward) -> assertEquals(reward, player.prizes.get(id).reward, "prize " + id + " keeps the reward it was planned with"));
    player.progress(season).xp = 5L * rules.xpPerLevel();
    PrizePlanner.sync(player, rules, List.of(season), s -> edited, 3L);
    Prize later = player.prizes.values().stream().filter(z -> z.level == 5 && z.track == Prize.Track.FREE).findFirst().orElseThrow();
    assertEquals(edited.level(5).free().get(0), later.reward, "what is earned from now on uses the edited rewards");
    assertNotEquals(example.level(1).free(), edited.level(1).free());
  }

  private int newPrizesAt(long addedAt, Long eventAt) {
    var rules = PaseRules.defaults();
    var player = new PlayerPase(UUID.randomUUID());
    String season = "temporada-2";
    player.progress(season).xp = 3L * rules.xpPerLevel();
    if (eventAt != null) player.events.add(new LevelEvent(season, 2, false, eventAt));
    var d = SeasonDraft.of(example);
    var added = PaseReward.item("minecraft:bedrock", 1, null).withAddedAt(addedAt);
    d.add(Track.FREE, 2, added, 1);
    String id = d.list(Track.FREE, 2).get(d.list(Track.FREE, 2).size() - 1).payload().id();
    var edited = d.toRewards();
    PrizePlanner.sync(player, rules, List.of(season), s -> edited, 5L);
    return player.prizes.containsKey(Prize.idOf(season, Prize.Track.FREE, 2, id)) ? 1 : 0;
  }

  @Test void aRewardAddedLaterIsNotGivenForLevelsReachedBefore() {
    assertEquals(0, newPrizesAt(1000, 500L), "level reached before the reward was added");
    assertEquals(1, newPrizesAt(1000, 2000L), "level reached after it was added");
    assertEquals(0, newPrizesAt(1000, null), "no level event left: it was reached long ago");
    assertEquals(1, newPrizesAt(0, null), "a reward without addedAt behaves as always");
  }

  @Test void addedAtSurvivesTheFileAndOldFilesHaveNone() {
    var d = SeasonDraft.of(example);
    d.add(Track.FREE, 2, PaseReward.item("minecraft:apple", 1, null).withAddedAt(1234), 1);
    String json = PaseRewardJson.toJson(d.toRewards());
    assertTrue(json.contains("\"addedAt\": 1234"));
    var back = PaseRewardJson.parseSeason(json, 200);
    assertEquals(1234, back.level(2).free().get(back.level(2).free().size() - 1).addedAt());
    assertFalse(PaseRewardJson.toJson(example).contains("addedAt"));
    assertEquals(0, PaseRewardJson.parseSeason(PaseRewardJson.toJson(example), 200).level(2).free().get(0).addedAt());
    assertTrue(d.setQuantity(Track.FREE, 2, d.list(Track.FREE, 2).size() - 1, 5));
    assertEquals(1234, d.list(Track.FREE, 2).get(d.list(Track.FREE, 2).size() - 1).payload().addedAt(), "editing the quantity keeps addedAt");
  }

  @Test void unavailableLootEntriesNeverComeOutOfTheRoll() {
    var gone = PaseReward.item("ghostmod:ruby", 1, null);
    var ok = PaseReward.item("minecraft:dirt", 1, null);
    var season = new SeasonRewards(10, java.util.Map.of(), 5, List.of(new LootTable.Entry(50, gone), new LootTable.Entry(1, ok))).withUnavailableLootOff(r -> r.equals(gone));
    for (long seed = 0; seed < 100; seed++) assertEquals(ok, LootTable.draw(season.loot(), seed));
  }

  /** Rewards of level 2 added at 1000 (premium track), for a player who reached level 2 at {@code reached} (null = event gone) and bought the premium at {@code bought} (null = unknown). */
  private boolean paidPrize(Long reached, Long bought) {
    var rules = PaseRules.defaults();
    var player = new PlayerPase(UUID.randomUUID());
    String season = "temporada-2";
    player.progress(season).xp = 3L * rules.xpPerLevel();
    player.premium.add(season);
    if (bought != null) player.premiumSince.put(season, bought);
    if (reached != null) player.events.add(new LevelEvent(season, 2, false, reached));
    var d = SeasonDraft.of(example);
    d.add(Track.PREMIUM, 2, PaseReward.item("minecraft:bedrock", 1, null).withAddedAt(1000), 1);
    String id = d.list(Track.PREMIUM, 2).get(d.list(Track.PREMIUM, 2).size() - 1).payload().id();
    var edited = d.toRewards();
    PrizePlanner.sync(player, rules, List.of(season), s -> edited, 5L);
    return player.prizes.containsKey(Prize.idOf(season, Prize.Track.PREMIUM, 2, id));
  }

  @Test void aLatePremiumGetsTheRewardsAddedBeforeItWasBought() {
    assertTrue(paidPrize(null, 2000L), "reached the level before, bought after the reward was added");
    assertFalse(paidPrize(null, 500L), "bought and reached before");
    assertFalse(paidPrize(null, null), "premium bought before premiumSince existed");
    assertTrue(paidPrize(3000L, 500L), "reached the level after the reward was added");
  }

  @Test void aPrizePlannedFromALaterLevelStaysAfterTheEventsAreCleared() {
    var rules = PaseRules.defaults();
    var player = new PlayerPase(UUID.randomUUID());
    String season = "temporada-2";
    var d = SeasonDraft.of(example);
    d.add(Track.FREE, 2, PaseReward.item("minecraft:bedrock", 1, null).withAddedAt(1000), 1);
    String id = d.list(Track.FREE, 2).get(d.list(Track.FREE, 2).size() - 1).payload().id();
    var edited = d.toRewards();
    player.progress(season).xp = 3L * rules.xpPerLevel();
    player.events.add(new LevelEvent(season, 2, false, 3000));
    PrizePlanner.sync(player, rules, List.of(season), s -> edited, 5L);
    player.events.clear();
    PrizePlanner.sync(player, rules, List.of(season), s -> edited, 6L);
    assertTrue(player.prizes.containsKey(Prize.idOf(season, Prize.Track.FREE, 2, id)));
  }

  @Test void premiumSinceIsOptionalInTheStateFile() {
    var p = new PlayerPase(UUID.randomUUID());
    String old = PaseStateJson.writePlayer(p);
    assertFalse(old.contains("premiumSince"));
    assertTrue(PaseStateJson.readPlayer(old, p.id).premiumSince.isEmpty());
    p.premium.add("temporada-2");
    p.premiumSince.put("temporada-2", 1234L);
    assertEquals(1234L, PaseStateJson.readPlayer(PaseStateJson.writePlayer(p), p.id).premiumSince.get("temporada-2"));
  }

  @Test void aNewCommandRowNeverGetsTheExistingCommandException() {
    var cmd = PaseReward.command("say hola");
    assertEquals(RewardChecks.ERR_OP4, RewardChecks.checkForAdd(cmd, false, LIST).key());
    assertNull(RewardChecks.checkForAdd(cmd, true, LIST));
  }

  @Test void onlyTheRowsOnScreenGetTheirFullStack() {
    int sent = 0;
    for (int level = 1; level <= 100; level++)
      for (int row = 0; row < 4; row++) if (PaseEditor.wantsStack(Track.FREE, 7, 0, Track.FREE, level, row) || PaseEditor.wantsStack(Track.FREE, 7, 0, Track.PREMIUM, level, row)) sent++;
    assertEquals(4, sent, "100 levels x 4 items: only the focused level");
    int loot = 0;
    for (int row = 0; row < 200; row++) if (PaseEditor.wantsStack(Track.LOOT, 1, 30, Track.LOOT, 0, row)) loot++;
    assertEquals(PaseEditor.STACK_WINDOW, loot);
  }

  @Test void backupIsSkippedWhenTheNewestCopyIsIdentical(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    var file = dir.resolve("f.json");
    java.nio.file.Files.writeString(file, "one");
    var h = new com.zianblk.zianutilities.core.config.ConfigHistory(file, dir.resolve("b"), dir.resolve("c.jsonl"), 10, java.time.Clock.systemUTC());
    assertNotNull(h.backupIfChanged());
    assertNull(h.backupIfChanged(), "same content as the newest copy");
    java.nio.file.Files.writeString(file, "two");
    assertNotNull(h.backupIfChanged());
    java.nio.file.Files.writeString(file, "three");
    assertTrue(h.undoLast());
    assertEquals("two", java.nio.file.Files.readString(file));
  }

  @Test void safeUndoKeepsAHandEditAndGoesBackToTheSavedStateBeforeIt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    var file = dir.resolve("f.json");
    var h = new com.zianblk.zianutilities.core.config.ConfigHistory(file, dir.resolve("b"), dir.resolve("c.jsonl"), 10, java.time.Clock.systemUTC());
    java.nio.file.Files.writeString(file, "A");
    h.backupIfChanged();
    java.nio.file.Files.writeString(file, "B");
    java.nio.file.Files.writeString(file, "C-by-hand");
    assertTrue(h.undoSafely());
    assertEquals("A", java.nio.file.Files.readString(file), "restores the copy taken before the editor's save, not the copy of the current state");
    assertTrue(h.undoSafely());
    assertEquals("C-by-hand", java.nio.file.Files.readString(file), "the hand edit was kept and can be recovered");
    assertFalse(new com.zianblk.zianutilities.core.config.ConfigHistory(dir.resolve("g.json"), dir.resolve("b2"), dir.resolve("c2.jsonl"), 10, java.time.Clock.systemUTC()).undoSafely());
  }

  @Test void modelTextsAreInTheLanguageFiles() throws Exception {
    for (var name : new String[] {"es_es.json", "en_us.json", "es_mx.json"}) {
      var json = com.google.gson.JsonParser.parseString(new String(SeasonDraftTest.class.getResourceAsStream("/assets/zianutilities/lang/" + name).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
      for (String[] t : RewardChecks.TEXTS) assertTrue(json.has(t[0]), name + " " + t[0]);
      if (name.startsWith("es_")) for (String[] t : RewardChecks.TEXTS) assertEquals(t[1], json.get(t[0]).getAsString());
    }
  }
}
