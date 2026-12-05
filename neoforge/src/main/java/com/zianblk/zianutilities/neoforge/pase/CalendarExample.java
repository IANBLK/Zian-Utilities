package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.pase.CalendarConfig;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.PaseReward;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The example calendar written the first time: useful vanilla items every day, copper and iron AveCoins on some days, gold coins on days 7 and 14,
 * a random prize on day 21 and a random Pokemon (no legendaries, level 20) on day 28. Without AveCoins everything is vanilla. Off until an OP turns it on.
 */
final class CalendarExample {
  private static final String[][] DAYS = {
      {"minecraft:bread", "16"}, {"minecraft:torch", "32"}, {"minecraft:cooked_beef", "12"}, {"minecraft:iron_ingot", "6"}, {"minecraft:coal", "24"}, {"minecraft:arrow", "32"},
      {"minecraft:experience_bottle", "6"}, {"minecraft:golden_carrot", "8"}, {"minecraft:cooked_salmon", "12"}, {"minecraft:glass", "32"}, {"minecraft:iron_ingot", "8"}, {"minecraft:oak_log", "32"},
      {"minecraft:experience_bottle", "8"}, {"minecraft:cooked_porkchop", "12"}, {"minecraft:redstone", "24"}, {"minecraft:lapis_lazuli", "16"}, {"minecraft:cooked_chicken", "12"}, {"minecraft:bone_meal", "32"},
      {"minecraft:gold_ingot", "4"}, {"minecraft:cooked_mutton", "12"}, {"minecraft:experience_bottle", "12"}, {"minecraft:emerald", "4"}, {"minecraft:golden_apple", "1"},
      {"minecraft:diamond", "1"}, {"minecraft:ender_pearl", "2"}, {"minecraft:cooked_cod", "16"}, {"minecraft:amethyst_shard", "8"}, {"minecraft:diamond", "2"}};

  private CalendarExample() {}

  private static PaseReward item(String id, int count, String rewardId) { return PaseReward.item(id, count, null).withId(rewardId); }

  static CalendarConfig build(boolean avecoins) {
    Map<Integer, List<PaseReward>> days = new TreeMap<>();
    for (int day = 1; day <= CalendarConfig.MAX_DAYS; day++) {
      List<PaseReward> list = new ArrayList<>();
      String[] e = DAYS[day - 1];
      list.add(item(e[0], Integer.parseInt(e[1]), "base"));
      if (avecoins && day % 3 == 0 && day != 21 && day != 28) list.add(PaseReward.coins(day % 6 == 0 ? "avecoins:ironcoin" : "avecoins:coppercoin", day % 6 == 0 ? 4 : 8).withId("coins"));
      if (day == 7 || day == 14) list.add(avecoins ? PaseReward.coins("avecoins:goldcoin", day == 7 ? 2 : 4).withId("big") : item("minecraft:gold_ingot", day == 7 ? 8 : 16, "big"));
      if (day == 21) {
        List<LootTable.Entry> table = new ArrayList<>();
        table.add(new LootTable.Entry(40, PaseReward.item("minecraft:diamond", 3, null)));
        table.add(new LootTable.Entry(30, PaseReward.item("minecraft:emerald", 16, null)));
        table.add(new LootTable.Entry(20, PaseReward.item("minecraft:golden_apple", 4, null)));
        table.add(new LootTable.Entry(10, PaseReward.item("minecraft:netherite_scrap", 2, null)));
        if (avecoins) table.add(new LootTable.Entry(25, PaseReward.coins("avecoins:goldcoin", 6)));
        list.add(PaseReward.random(table).withId("big"));
      }
      if (day == 28) {
        var spec = new PaseReward.PokemonSpec(null, List.of(), PaseReward.Legendary.NONE, 20, -1, 0, false, false, false, false);
        list.add(PaseReward.pokemon(spec).withId("pokemon"));
      }
      days.put(day, list);
    }
    return new CalendarConfig(false, 28, CalendarConfig.DEFAULT_BIG, 0, true, false, CalendarConfig.wrap(days));
  }

  static String json(boolean avecoins) { return CalendarJson.toJson(build(avecoins)); }
}
