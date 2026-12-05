package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.CalendarConfig;
import com.zianblk.zianutilities.core.pase.PaseDataException;
import com.zianblk.zianutilities.core.pase.SeasonRewards;
import java.util.Set;
import java.util.TreeSet;

/**
 * config/zianutilities-calendario.json: enabled, cycleDays (7 or 28), bigDays, minOnlineMinutes and the rewards of each day, written in the
 * format of a season file (only the {@code free} list of each level is a calendar day). Anything unknown or from a newer version throws and
 * the calendar stays closed; the file is never overwritten in that case.
 */
final class CalendarJson {
  static final int FORMAT_VERSION = 1;
  private static final Set<String> ROOT = Set.of("formatVersion", "enabled", "cycleDays", "bigDays", "minOnlineMinutes", "streak", "onFinish", "rewards");

  private CalendarJson() {}

  static CalendarConfig parse(String json) {
    JsonObject root;
    try {
      JsonElement e = JsonParser.parseString(json);
      if (!e.isJsonObject()) throw PaseRewardJson.bad("not_object", "El archivo debe ser un objeto JSON");
      root = e.getAsJsonObject();
    } catch (JsonParseException broken) {
      throw PaseRewardJson.bad("syntax", "El archivo no es JSON válido: %s", String.valueOf(broken.getMessage()));
    }
    for (String k : root.keySet()) if (!ROOT.contains(k)) throw PaseRewardJson.bad("unknown_key", "Clave desconocida en %s: %s", "raíz", k);
    if (!root.has("formatVersion") || !root.get("formatVersion").isJsonPrimitive()) throw PaseRewardJson.bad("version_missing", "Falta formatVersion");
    int v = number(root, "formatVersion");
    if (v > FORMAT_VERSION || v < 1) throw PaseRewardJson.bad("version", "formatVersion %s no soportado (esta versión usa %s)", v, FORMAT_VERSION);
    boolean enabled = root.has("enabled") && flag(root, "enabled");
    int cycle = root.has("cycleDays") ? number(root, "cycleDays") : 28;
    if (cycle != 7 && cycle != 28) throw PaseRewardJson.bad("calendar_cycle", "El ciclo del calendario debe ser de 7 o de 28 días");
    Set<Integer> big = new TreeSet<>();
    if (root.has("bigDays")) {
      if (!root.get("bigDays").isJsonArray()) throw PaseRewardJson.bad("type_list", "«%s» debe ser una lista", "bigDays");
      for (JsonElement e : root.getAsJsonArray("bigDays")) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw PaseRewardJson.bad("type_int", "«%s» debe ser un número entero", "bigDays");
        big.add(e.getAsInt());
      }
    } else big.addAll(CalendarConfig.DEFAULT_BIG);
    int minutes = root.has("minOnlineMinutes") ? number(root, "minOnlineMinutes") : 0;
    boolean streak = !root.has("streak") || flag(root, "streak");
    String finish = "restart";
    if (root.has("onFinish")) {
      finish = root.get("onFinish").isJsonPrimitive() ? root.get("onFinish").getAsString() : "";
      if (!finish.equals("restart") && !finish.equals("hold")) throw PaseRewardJson.bad("calendar_finish", "«onFinish» debe ser restart o hold");
    }
    SeasonRewards rewards = root.has("rewards")
        ? PaseRewardJson.parseSeason(root.get("rewards").isJsonObject() ? root.get("rewards").toString() : "[]", CalendarConfig.MAX_DAYS)
        : new SeasonRewards(100, java.util.Map.of(), 5, java.util.List.of());
    try {
      return new CalendarConfig(enabled, cycle, big, minutes, streak, finish.equals("hold"), rewards);
    } catch (PaseDataException bad) {
      throw PaseRewardJson.bad("range", "«%s» debe estar entre %s y %s", bad.args);
    }
  }

  static String toJson(CalendarConfig c) {
    JsonObject root = new JsonObject();
    root.addProperty("formatVersion", FORMAT_VERSION);
    root.addProperty("enabled", c.enabled());
    root.addProperty("cycleDays", c.cycleDays());
    JsonArray big = new JsonArray();
    new TreeSet<>(c.bigDays()).forEach(big::add);
    root.add("bigDays", big);
    root.addProperty("minOnlineMinutes", c.minOnlineMinutes());
    root.addProperty("streak", c.streak());
    root.addProperty("onFinish", c.hold() ? "hold" : "restart");
    root.add("rewards", JsonParser.parseString(PaseRewardJson.toJson(c.rewards())));
    return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root) + "\n";
  }

  private static int number(JsonObject o, String key) {
    JsonElement e = o.get(key);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() || e.getAsDouble() != Math.rint(e.getAsDouble())) throw PaseRewardJson.bad("type_int", "«%s» debe ser un número entero", key);
    return e.getAsInt();
  }

  private static boolean flag(JsonObject o, String key) {
    JsonElement e = o.get(key);
    if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) throw PaseRewardJson.bad("type_bool", "«%s» debe ser true o false", key);
    return e.getAsBoolean();
  }
}
