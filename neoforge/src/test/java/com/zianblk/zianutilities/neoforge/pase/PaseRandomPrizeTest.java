package com.zianblk.zianutilities.neoforge.pase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.PaseDataException;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.pase.PaseRules;
import com.zianblk.zianutilities.core.pase.PaseScreenModel;
import com.zianblk.zianutilities.core.pase.PlayerPase;
import com.zianblk.zianutilities.core.pase.PrizePlanner;
import com.zianblk.zianutilities.core.pase.RewardChecks;
import com.zianblk.zianutilities.core.pase.SeasonDraft;
import com.zianblk.zianutilities.core.pase.SeasonRewards;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaseRandomPrizeTest {
  private static PaseReward random(String id) {
    return PaseReward.random(List.of(new LootTable.Entry(1, PaseReward.item("minecraft:diamond", 1, null)), new LootTable.Entry(3, PaseReward.coins("avecoins:goldcoin", 5)))).withId(id);
  }

  @Test void aRandomPrizeRoundTripsThroughTheSeasonFile() {
    var level = new SeasonRewards.Level(List.of(random("r1")), List.of());
    var season = new SeasonRewards(100, Map.of(1, level), 5, List.of());
    SeasonRewards back = PaseRewardJson.parseSeason(PaseRewardJson.toJson(season), 200);
    assertEquals(season.level(1).free().get(0).table(), back.level(1).free().get(0).table());
    assertEquals(PaseReward.Kind.RANDOM, back.level(1).free().get(0).kind());
  }

  @Test void aRandomPrizeNeedsOptionsAndCannotNest() {
    assertThrows(PaseDataException.class, () -> PaseReward.random(List.of()));
    var inner = new LootTable.Entry(1, random("x"));
    assertThrows(PaseDataException.class, () -> PaseReward.random(List.of(inner)));
  }

  @Test void thePlannerDrawsOnceAndTheJournalKeepsTheResult() {
    UUID id = UUID.randomUUID();
    var rules = PaseRules.defaults();
    var season = new SeasonRewards(100, Map.of(1, new SeasonRewards.Level(List.of(random("r1")), List.of())), 5, List.of());
    PlayerPase p = new PlayerPase(id);
    p.progress("s1").xp = rules.xpPerLevel();
    assertEquals(1, PrizePlanner.sync(p, rules, List.of("s1"), s -> season, 1L));
    var prize = p.prizes.values().iterator().next();
    assertNotEquals(PaseReward.Kind.RANDOM, prize.reward.kind(), "the diary holds what was drawn, never the draw");
    PaseReward first = prize.reward;
    assertEquals(0, PrizePlanner.sync(p, rules, List.of("s1"), s -> season, 2L));
    assertEquals(first, p.prizes.values().iterator().next().reward);
    PlayerPase other = new PlayerPase(id);
    other.progress("s1").xp = rules.xpPerLevel();
    PrizePlanner.sync(other, rules, List.of("s1"), s -> season, 9L);
    assertEquals(first, other.prizes.values().iterator().next().reward, "the same player, season and prize always draw the same");
  }

  @Test void everyOptionComesUpAcrossPlayersAndTheWeightsShowInTheCounts() {
    var rules = PaseRules.defaults();
    var season = new SeasonRewards(100, Map.of(1, new SeasonRewards.Level(List.of(random("r1")), List.of())), 5, List.of());
    int diamonds = 0, coins = 0;
    for (int i = 0; i < 400; i++) {
      PlayerPase p = new PlayerPase(UUID.randomUUID());
      p.progress("s1").xp = rules.xpPerLevel();
      PrizePlanner.sync(p, rules, List.of("s1"), s -> season, 1L);
      if (p.prizes.values().iterator().next().reward.kind() == PaseReward.Kind.ITEM) diamonds++;
      else coins++;
    }
    assertTrue(diamonds > 40 && diamonds < 160, "about 25 %: " + diamonds);
    assertTrue(coins > diamonds);
  }

  @Test void aSwitchedOffOptionNeverComesOut() {
    var table = List.of(new LootTable.Entry(5, PaseReward.item("minecraft:diamond", 1, null), false), new LootTable.Entry(1, PaseReward.coins("avecoins:goldcoin", 5)));
    for (int i = 0; i < 50; i++) assertEquals(PaseReward.Kind.COINS, LootTable.draw(table, i).kind());
    assertNull(LootTable.draw(List.of(new LootTable.Entry(5, PaseReward.coins("avecoins:goldcoin", 5), false)), 1));
  }

  @Test void theScreenGetsTheOptionsWithTheirWeightsAndNeverACommand() {
    var table = List.of(new LootTable.Entry(1, PaseReward.item("minecraft:diamond", 2, null)), new LootTable.Entry(3, PaseReward.command("give {player} stone")));
    var shown = PaseScreenModel.reward(PaseReward.random(table));
    assertEquals(PaseScreenModel.Kind.RANDOM, shown.kind());
    assertEquals(2, shown.choices().size());
    assertEquals(3, shown.choices().get(1).weight());
    assertEquals(PaseScreenModel.Kind.HIDDEN, shown.choices().get(1).reward().kind());
    assertEquals("", shown.choices().get(1).reward().text());
  }

  @Test void aCommandInsideNeedsTheWhitelistAndOp4LikeAnyOther() {
    var withCommand = PaseReward.random(List.of(new LootTable.Entry(1, PaseReward.command("give {player} stone"))));
    assertNotNull(RewardChecks.checkForAdd(withCommand, false, Set.of("give {player} stone")));
    assertNull(RewardChecks.checkForAdd(withCommand, true, Set.of("give {player} stone")));
    assertNotNull(RewardChecks.checkForAdd(withCommand, true, Set.of()));
  }

  @Test void aRandomPrizeWithNoActiveOptionIsRefusedByTheEditor() {
    var off = PaseReward.random(List.of(new LootTable.Entry(1, PaseReward.coins("avecoins:goldcoin", 5), false)));
    assertEquals(RewardChecks.ERR_RANDOM_EMPTY, RewardChecks.checkForAdd(off, true, Set.of()).key());
    assertNull(RewardChecks.checkForAdd(random("r"), true, Set.of()));
  }

  @Test void anUnreadableCommandFileThrowsInsteadOfBeingTreatedAsEmpty(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    var file = dir.resolve("commands.json");
    assertEquals(List.of(), PaseRewards.readCommandList(file));
    java.nio.file.Files.writeString(file, "{ esto no es json");
    assertThrows(RuntimeException.class, () -> PaseRewards.readCommandList(file));
    java.nio.file.Files.writeString(file, PaseRewardJson.whitelistToJson(List.of("say hola")));
    assertEquals(List.of("say hola"), PaseRewards.readCommandList(file));
  }

  @Test void theExtraLootTableRefusesARandomPrize() {
    var draft = SeasonDraft.of(new SeasonRewards(100, Map.of(), 5, List.of()));
    assertFalse(draft.add(SeasonDraft.Track.LOOT, 0, random("r"), 5));
    assertTrue(draft.add(SeasonDraft.Track.FREE, 3, random("r"), 1));
    assertTrue(draft.add(SeasonDraft.Track.PREMIUM, 3, random("r"), 1));
  }

  @Test void ivRangeIsWrittenAndOldFilesStillRead() {
    var spec = new PaseReward.PokemonSpec(null, List.of(), PaseReward.Legendary.ONLY, 40, -1, 0, true, true, false, false, 20, 31);
    var json = PaseRewardJson.toJson(PaseReward.pokemon(spec));
    assertEquals(20, json.get("iv_min").getAsInt());
    assertFalse(json.has("iv_max"), "31 is the default and is not written");
    assertEquals(spec, PaseRewardJson.reward(json).pokemon());
    var old = JsonParser.parseString("{\"type\":\"pokemon\",\"species\":\"pikachu\",\"level\":10,\"ivs\":31}").getAsJsonObject();
    var read = PaseRewardJson.reward(old).pokemon();
    assertEquals(0, read.ivMin());
    assertEquals(31, read.ivMax());
    assertEquals(31, read.ivs());
    var camel = JsonParser.parseString("{\"type\":\"pokemon\",\"level\":10,\"ivMin\":5,\"ivMax\":9}").getAsJsonObject();
    assertEquals(5, PaseRewardJson.reward(camel).pokemon().ivMin());
    assertEquals(9, PaseRewardJson.reward(camel).pokemon().ivMax());
  }

  private static void assertNotEquals(Object a, Object b, String why) { assertFalse(a.equals(b), why); }
}
