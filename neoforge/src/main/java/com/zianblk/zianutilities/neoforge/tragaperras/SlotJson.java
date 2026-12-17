package com.zianblk.zianutilities.neoforge.tragaperras;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.tragaperras.SlotConfig;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.core.tragaperras.SlotSymbol;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads and writes config/zianutilities-tragaperras.json (formatVersion 2; 1 is read as every profile able to lose, the only kind it had). A file that is not valid JSON, has no formatVersion, comes from a newer
 * version or has an unknown type throws: the module then stays closed and the file is never touched.
 */
public final class SlotJson {
  private SlotJson() {}

  public static SlotConfig parse(String text) {
    JsonObject o = JsonParser.parseString(text).getAsJsonObject();
    if (!o.has("formatVersion")) throw new IllegalArgumentException("falta formatVersion");
    int v = o.get("formatVersion").getAsInt();
    if (v > SlotConfig.FORMAT_VERSION) throw new FutureVersion(v);
    if (v < 1) throw new IllegalArgumentException("formatVersion " + v + " no soportado");
    List<SlotProfile> profiles = new ArrayList<>();
    for (JsonElement e : o.getAsJsonArray("profiles")) profiles.add(profile(e.getAsJsonObject()));
    return new SlotConfig(SlotConfig.FORMAT_VERSION, profiles);
  }

  /** The file is from a newer version of the mod: it is read-only for this one. */
  public static final class FutureVersion extends IllegalArgumentException {
    public FutureVersion(int v) { super("formatVersion " + v + " es de una versión más nueva que esta (" + SlotConfig.FORMAT_VERSION + ")"); }
  }

  public static String write(SlotConfig c) {
    JsonObject o = new JsonObject();
    o.addProperty("formatVersion", SlotConfig.FORMAT_VERSION);
    JsonArray list = new JsonArray();
    for (SlotProfile p : c.profiles()) list.add(toJson(p));
    o.add("profiles", list);
    return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(o) + "\n";
  }

  public static SlotProfile profile(JsonObject o) {
    List<SlotPrize> prizes = new ArrayList<>();
    for (JsonElement e : o.getAsJsonArray("prizes")) prizes.add(prize(e.getAsJsonObject()));
    return new SlotProfile(o.get("id").getAsString(), o.get("name").getAsString(), price(o.getAsJsonObject("price")), o.get("cooldownTicks").getAsInt(), prizes,
        o.has("alwaysWins") && o.get("alwaysWins").getAsBoolean());
  }

  public static JsonObject toJson(SlotProfile p) {
    JsonObject o = new JsonObject();
    o.addProperty("id", p.id());
    o.addProperty("name", p.name());
    o.add("price", toJson(p.price()));
    o.addProperty("cooldownTicks", p.cooldownTicks());
    o.addProperty("alwaysWins", p.alwaysWins());
    JsonArray list = new JsonArray();
    for (SlotPrize z : p.prizes()) list.add(toJson(z));
    o.add("prizes", list);
    return o;
  }

  public static SlotPrice price(JsonObject o) {
    String type = o.get("type").getAsString().toLowerCase(Locale.ROOT);
    return switch (type) {
      case "avecoins" -> new SlotPrice(SlotPrice.Kind.AVECOINS, str(o, "currency"), "", o.get("amount").getAsInt());
      case "item" -> new SlotPrice(SlotPrice.Kind.ITEM, "", str(o, "item"), o.get("amount").getAsInt());
      default -> throw new IllegalArgumentException("tipo de precio desconocido: " + type);
    };
  }

  public static JsonObject toJson(SlotPrice p) {
    JsonObject o = new JsonObject();
    o.addProperty("type", p.kind() == SlotPrice.Kind.AVECOINS ? "avecoins" : "item");
    if (p.kind() == SlotPrice.Kind.AVECOINS) o.addProperty("currency", p.currency());
    else o.addProperty("item", p.item());
    o.addProperty("amount", p.amount());
    return o;
  }

  public static SlotPrize prize(JsonObject o) {
    String type = o.get("type").getAsString().toLowerCase(Locale.ROOT);
    int weight = o.get("weight").getAsInt();
    if (type.equals("none")) return SlotPrize.none(weight);
    SlotSymbol symbol = SlotSymbol.of(str(o, "symbol"));
    if (symbol == null) throw new IllegalArgumentException("símbolo desconocido: " + str(o, "symbol"));
    return switch (type) {
      case "item" -> SlotPrize.item(weight, symbol, str(o, "item"), o.get("count").getAsInt());
      case "avecoins" -> SlotPrize.coins(weight, symbol, str(o, "currency"), o.get("amount").getAsLong());
      case "pokemon" -> SlotPrize.pokemon(weight, symbol, str(o, "species"), o.get("level").getAsInt(), o.has("shiny") && o.get("shiny").getAsBoolean());
      default -> throw new IllegalArgumentException("tipo de premio desconocido: " + type);
    };
  }

  public static JsonObject toJson(SlotPrize p) {
    JsonObject o = new JsonObject();
    o.addProperty("type", p.kind().name().toLowerCase(Locale.ROOT));
    o.addProperty("weight", p.weight());
    if (p.kind() == SlotPrize.Kind.NONE) return o;
    o.addProperty("symbol", p.symbol() == null ? "" : p.symbol().id());
    switch (p.kind()) {
      case ITEM -> { o.addProperty("item", p.item()); o.addProperty("count", p.count()); }
      case AVECOINS -> { o.addProperty("currency", p.currency()); o.addProperty("amount", p.amount()); }
      case POKEMON -> { o.addProperty("species", p.species()); o.addProperty("level", p.level()); o.addProperty("shiny", p.shiny()); }
      default -> { }
    }
    return o;
  }

  private static String str(JsonObject o, String key) {
    return o.has(key) ? o.get(key).getAsString() : "";
  }
}
