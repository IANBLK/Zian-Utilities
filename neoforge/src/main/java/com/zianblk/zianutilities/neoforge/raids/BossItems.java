package com.zianblk.zianutilities.neoforge.raids;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/**
 * The item ids a weekly boss carries (held_item of the boss and its nested boss, key, currency). Raid Dens puts them in packets: an id that this server does not
 * know makes the encoder throw "Unknown item" and the player is disconnected on entering, so they are checked against the registry before the boss is ever built.
 */
final class BossItems {
  private BossItems() {}

  /** The first item id that is not in the item registry, or null when all are known. */
  static String unknown(JsonObject boss) {
    String bad = unknownIn(boss.get("pokemon"), "held_item");
    if (bad == null) bad = unknownIn(boss.get("boss"), "held_item");
    if (bad == null) bad = unknownIn(boss, "key");
    if (bad == null) bad = unknownIn(boss, "currency");
    return bad;
  }

  private static String unknownIn(JsonElement owner, String key) {
    if (owner == null || !owner.isJsonObject() || !owner.getAsJsonObject().has(key)) return null;
    JsonElement e = owner.getAsJsonObject().get(key);
    if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) return null;
    String text = e.getAsString().trim();
    int bracket = text.indexOf('[');
    String id = bracket >= 0 ? text.substring(0, bracket) : text;
    if (id.isEmpty()) return null;
    ResourceLocation rl = ResourceLocation.tryParse(id.indexOf(':') >= 0 ? id : "minecraft:" + id);
    return rl != null && BuiltInRegistries.ITEM.containsKey(rl) ? null : text;
  }
}
