package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.pase.PaseReward;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The "extraRewards" list of a raid tier or weekly raid: the same entries as the pass extra loot ({@code weight}, {@code reward}, {@code enabled}),
 * read and written with the pass reward format. One entry is drawn per win. A random prize inside the list is refused (the list is already the draw).
 */
public final class RaidExtraTable {
  public static final int MAX = 100;
  private static final Set<String> ENTRY = Set.of("weight", "reward", "enabled");

  private RaidExtraTable() {}

  /** Throws IllegalArgumentException (LocalizedException.Argument for the reward's own problems) when anything is wrong. */
  public static List<LootTable.Entry> parse(JsonElement element, String where) {
    if (!element.isJsonArray()) throw new IllegalArgumentException(where + " debe ser una lista");
    JsonArray array = element.getAsJsonArray();
    if (array.size() > MAX) throw new IllegalArgumentException(where + ": máximo " + MAX + " premios");
    List<LootTable.Entry> out = new ArrayList<>();
    for (JsonElement e : array) {
      if (!e.isJsonObject()) throw new IllegalArgumentException(where + ": cada premio debe ser un objeto");
      JsonObject o = e.getAsJsonObject();
      for (String key : o.keySet()) if (!ENTRY.contains(key)) throw new IllegalArgumentException("Clave desconocida en " + where + ": " + key);
      if (!o.has("weight") || !o.has("reward") || !o.get("reward").isJsonObject() || !o.get("weight").isJsonPrimitive() || !o.get("weight").getAsJsonPrimitive().isNumber())
        throw new IllegalArgumentException(where + ": cada premio necesita weight (número) y reward (objeto)");
      double weight = o.get("weight").getAsDouble();
      if (weight != Math.rint(weight)) throw new IllegalArgumentException(where + ": weight debe ser un entero");
      if (weight < 1 || weight > 1_000_000) throw PaseRewardJson.bad("range", "«%s» debe estar entre %s y %s", "weight", 1, 1_000_000);
      PaseReward reward = PaseRewardJson.reward(o.getAsJsonObject("reward"));
      if (reward.kind() == PaseReward.Kind.RANDOM) throw new IllegalArgumentException(where + ": la lista ya es un sorteo, no admite un premio aleatorio");
      boolean enabled = true;
      if (o.has("enabled")) {
        if (!o.get("enabled").isJsonPrimitive() || !o.get("enabled").getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException(where + ": enabled debe ser true o false");
        enabled = o.get("enabled").getAsBoolean();
      }
      out.add(new LootTable.Entry((int) weight, reward, enabled));
    }
    return List.copyOf(out);
  }

  public static JsonArray toJson(List<LootTable.Entry> entries) {
    JsonArray array = new JsonArray();
    for (LootTable.Entry e : entries) {
      JsonObject o = new JsonObject();
      o.addProperty("weight", e.weight());
      if (!e.enabled()) o.addProperty("enabled", false);
      o.add("reward", PaseRewardJson.toJson(e.reward()));
      array.add(o);
    }
    return array;
  }
}
