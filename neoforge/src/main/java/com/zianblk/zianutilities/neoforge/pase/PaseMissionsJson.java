package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.config.WeightedList.Row;
import com.zianblk.zianutilities.core.pase.MissionDef;
import com.zianblk.zianutilities.core.pase.MissionsDraft;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Mission;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Pool;
import com.zianblk.zianutilities.core.pase.MissionsDraft.Settings;
import com.zianblk.zianutilities.core.pase.PaseRules;
import java.util.ArrayList;
import java.util.List;

/**
 * Between config/zianutilities-pase.json (formatVersion 3) and the {@link MissionsDraft} of the editor. Reading keeps the disabled missions
 * (the module's own parser drops them); writing changes only the keys the editor owns and leaves everything else in the file as it was.
 */
final class PaseMissionsJson {
  private PaseMissionsJson() {}

  /** The draft of a file the module already accepted. A file of another version is refused: an old one is migrated when the module loads, a newer one is not understood. */
  static MissionsDraft read(String text) {
    PaseConfig config = PaseConfig.parse(text);
    JsonObject root = JsonParser.parseString(text).getAsJsonObject();
    if (root.get("formatVersion").getAsInt() != PaseConfig.FORMAT_VERSION) throw PaseRewardJson.bad("config_version", "El editor solo entiende el archivo del pase en la versión %s", PaseConfig.FORMAT_VERSION);
    PaseRules r = config.rules();
    List<Row<Mission>> daily = rows(root, "missions", r.missions()), weekly = rows(root, "weekly", r.weekly().pool());
    if (daily.size() > MissionsDraft.MAX_ROWS || weekly.size() > MissionsDraft.MAX_ROWS)
      throw PaseRewardJson.bad("editor_too_big", "El archivo tiene demasiadas entradas para el editor (máximo %s por lista); recórtalo a mano", MissionsDraft.MAX_ROWS);
    Settings s = new Settings(r.missionsPerDay(), r.weekly().perWeek(), r.sourceCaps().getOrDefault(PaseRules.MISSION, 0), r.weekly().weeklyCap(), r.resetTime().getHour(), r.resetTime().getMinute(),
        r.weekly().resetDay().getValue(), config.rouletteEnabled());
    return new MissionsDraft(daily, weekly, r.unlockedDimensions(), s, r.dailyCap());
  }

  /** The pool as the file has it (disabled entries included), or the module's defaults when the file has no pool. */
  private static List<Row<Mission>> rows(JsonObject root, String section, List<MissionDef> fallback) {
    List<Row<Mission>> out = new ArrayList<>();
    JsonObject o = root.has(section) ? root.getAsJsonObject(section) : null;
    if (o == null || !o.has("pool")) {
      for (MissionDef d : fallback) out.add(MissionsDraft.row(Mission.of(d), d.weight(), true));
      return out;
    }
    for (JsonElement e : o.getAsJsonArray("pool")) {
      JsonObject m = e.getAsJsonObject();
      List<String> filter = new ArrayList<>();
      if (m.has("filter")) for (JsonElement f : m.getAsJsonArray("filter")) filter.add(f.getAsString());
      String dim = m.has("requiresDimension") ? MissionDef.dimensionId(m.get("requiresDimension").getAsString()) : MissionDef.OVERWORLD;
      Mission mission = new Mission(m.get("id").getAsString(), m.get("type").getAsString(), filter, m.get("target").getAsInt(), m.has("xp") ? m.get("xp").getAsInt() : 0, dim,
          m.has("name") ? m.get("name").getAsString() : "");
      /* The screen packet carries these texts: a hand-written file with a huge one is refused here with a clear reason. */
      boolean tooLong = mission.id().length() > 64 || dim.length() > 128 || mission.name().length() > 64 || filter.size() > MissionsDraft.MAX_FILTER;
      for (String f : filter) tooLong |= f.length() > 128;
      if (tooLong) throw PaseRewardJson.bad("mission_too_long", "La misión %s del archivo tiene un id, nombre, dimensión o filtro demasiado largo para el editor; recórtalo a mano", mission.id().length() > 64 ? mission.id().substring(0, 64) : mission.id());
      out.add(MissionsDraft.row(mission, m.has("weight") ? m.get("weight").getAsInt() : 10, !m.has("enabled") || m.get("enabled").getAsBoolean()));
    }
    return out;
  }

  /** The file text with the draft applied. The caller parses it again before writing anything. */
  static String write(String original, MissionsDraft d) {
    JsonObject root = JsonParser.parseString(original).getAsJsonObject();
    Settings s = d.settings();
    JsonObject missions = section(root, "missions"), weekly = section(root, "weekly");
    missions.addProperty("dailyCap", s.dailyCap());
    missions.addProperty("perDay", s.perDay());
    JsonArray dims = new JsonArray();
    for (String dim : d.unlocked()) dims.add(MissionDef.dimensionId(dim));
    missions.add("unlockedDimensions", dims);
    missions.add("pool", pool(d, Pool.DAILY));
    weekly.addProperty("perWeek", s.perWeek());
    weekly.addProperty("weeklyCap", s.weeklyCap());
    weekly.addProperty("resetDay", java.time.DayOfWeek.of(s.resetDay()).name());
    weekly.add("pool", pool(d, Pool.WEEKLY));
    section(root, "daily").addProperty("resetTime", String.format("%02d:%02d", s.resetHour(), s.resetMinute()));
    section(root, "ui").addProperty("rouletteEnabled", s.roulette());
    return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root) + "\n";
  }

  private static JsonObject section(JsonObject root, String name) {
    if (!root.has(name)) root.add(name, new JsonObject());
    return root.getAsJsonObject(name);
  }

  private static JsonArray pool(MissionsDraft d, Pool pool) {
    JsonArray out = new JsonArray();
    for (Row<Mission> r : d.list(pool).rows()) {
      Mission m = r.payload();
      JsonObject o = new JsonObject();
      o.addProperty("id", m.id());
      o.addProperty("type", m.type());
      JsonArray filter = new JsonArray();
      for (String f : m.filter()) filter.add(f);
      o.add("filter", filter);
      o.addProperty("target", m.target());
      o.addProperty("xp", m.xp());
      o.addProperty("weight", r.weight());
      o.addProperty("enabled", r.active());
      o.addProperty("requiresDimension", MissionDef.dimensionId(m.dimension()));
      if (m.name() != null && !m.name().isEmpty()) o.addProperty("name", m.name());
      out.add(o);
    }
    return out;
  }
}
