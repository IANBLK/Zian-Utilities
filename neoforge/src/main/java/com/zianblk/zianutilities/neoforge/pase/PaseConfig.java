package com.zianblk.zianutilities.neoforge.pase;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.pase.MissionDef;
import com.zianblk.zianutilities.core.pase.MissionType;
import com.zianblk.zianutilities.core.pase.PaseRules;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * config/zianutilities-pase.json. formatVersion 2 (a version 1 file is migrated on load, keeping a .bak), disabled by default. Any problem (unknown key, bad value, newer
 * formatVersion, broken JSON) throws and the module stays off: it never runs on a half-understood file. The XP values
 * are a starting point to calibrate on the server (see the PaseSim simulator).
 */
public record PaseConfig(boolean enabled, PaseRules rules, Instant firstStart, int afkSeconds, Map<String, Source> sources) {
  public static final int FORMAT_VERSION = 2;

  /** XP and daily cap (base XP) of a non-mission source. */
  public record Source(boolean enabled, int xp, int dailyCap) {}

  static final String BOSS = "boss", RAID = "raid", WEEKLY_RAID = "weeklyRaid";
  private static final Set<String> TOP = Set.of("formatVersion", "enabled", "xp", "season", "daily", "streak", "afk", "missions", BOSS, RAID, WEEKLY_RAID);
  private static final Set<String> XP = Set.of("levels", "xpPerLevel", "dailyCap", "boostCap", "boostFactor", "boostDays", "extraLevelXp", "maxExtraLevels");
  private static final Set<String> SEASON = Set.of("months", "firstStart");
  private static final Set<String> DAILY = Set.of("resetTime", "zone");
  private static final Set<String> STREAK = Set.of("enabled");
  private static final Set<String> AFK = Set.of("seconds");
  private static final Set<String> MISSIONS = Set.of("dailyCap", "perDay", "unlockedDimensions", "pool");
  private static final Set<String> MISSION_V1 = Set.of("enabled", "target", "xp");
  private static final Set<String> MISSIONS_V1 = Set.of("dailyCap", "perDay", "types");
  private static final Set<String> POOL = Set.of("id", "type", "filter", "target", "xp", "weight", "enabled", "requiresDimension", "name");
  private static final Set<String> SOURCE = Set.of("enabled", "xp", "dailyCap");

  static String key(MissionType t) {
    return switch (t) {
      case BREAK_BLOCKS -> "breakBlocks";
      case HARVEST_CROPS -> "harvestCrops";
      case KILL_MOBS -> "killMobs";
      case BREED_ANIMALS -> "breedAnimals";
      case TRADE -> "trade";
      case EXPLORE -> "explore";
      case FISH -> "fish";
      case DELIVER_ITEMS -> "deliverItems";
    };
  }

  static MissionType typeOf(String key) {
    for (MissionType t : MissionType.values()) if (key(t).equals(key)) return t;
    throw new IllegalArgumentException("Tipo de misión desconocido: " + key);
  }

  public Source source(String name) { return sources.get(name); }

  public static PaseConfig defaults() { return parse(defaultJson()); }

  public static PaseConfig parse(String json) {
    try {
      return parse0(json);
    } catch (IllegalStateException | UnsupportedOperationException | ClassCastException | NumberFormatException bad) {
      throw new IllegalArgumentException("Valor con tipo incorrecto: " + bad.getMessage(), bad);
    } catch (DateTimeException bad) {
      throw new IllegalArgumentException("Fecha, hora o zona inválida: " + bad.getMessage(), bad);
    }
  }

  private static PaseConfig parse0(String json) {
    JsonObject root;
    try {
      JsonElement element = JsonParser.parseString(json);
      if (!element.isJsonObject()) throw new IllegalArgumentException("El archivo debe ser un objeto JSON");
      root = element.getAsJsonObject();
    } catch (JsonParseException broken) {
      throw new IllegalArgumentException("JSON inválido: " + broken.getMessage(), broken);
    }
    if (!root.has("formatVersion") || !root.get("formatVersion").isJsonPrimitive() || root.get("formatVersion").getAsInt() < 1 || root.get("formatVersion").getAsInt() > FORMAT_VERSION)
      throw new IllegalArgumentException("formatVersion no soportado (se esperaba 1 o " + FORMAT_VERSION + ")");
    if (root.get("formatVersion").getAsInt() == 1) root = migrateV1(root);
    unknown(root, TOP, "raíz");
    PaseRules d = PaseRules.defaults();
    boolean enabled = bool(root, "enabled", false);

    JsonObject xp = section(root, "xp", XP);
    int dailyCap = integer(xp, "dailyCap", d.dailyCap(), 1, 1_000_000);
    int boostFactor = integer(xp, "boostFactor", d.boostFactor(), 1, 10);
    int boostCap = integer(xp, "boostCap", dailyCap * boostFactor, 1, 10_000_000);
    if (boostCap < dailyCap) throw new IllegalArgumentException("xp.boostCap no puede ser menor que xp.dailyCap");
    JsonObject season = section(root, "season", SEASON);
    JsonObject daily = section(root, "daily", DAILY);
    String zoneText = daily.has("zone") ? daily.get("zone").getAsString().trim() : "";
    ZoneId zone = zoneText.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(zoneText);
    LocalTime reset = daily.has("resetTime") ? LocalTime.parse(daily.get("resetTime").getAsString()) : d.resetTime();
    Instant first = null;
    if (season.has("firstStart") && !season.get("firstStart").getAsString().isBlank()) {
      try {
        first = Instant.parse(season.get("firstStart").getAsString());
      } catch (DateTimeParseException bad) {
        throw new IllegalArgumentException("season.firstStart debe ser una fecha ISO como 2026-12-01T00:00:00Z");
      }
    }
    boolean streak = bool(section(root, "streak", STREAK), "enabled", false);
    int afk = integer(section(root, "afk", AFK), "seconds", 150, 5, 3600);

    JsonObject missions = section(root, "missions", MISSIONS);
    int perDay = integer(missions, "perDay", d.missionsPerDay(), 0, PaseRules.MAX_PER_DAY);
    int missionCap = integer(missions, "dailyCap", Math.min(1400, (int) Math.floor(PaseRules.MISSION_SHARE * dailyCap)), 0, dailyCap);
    if (missionCap > (int) Math.floor(PaseRules.MISSION_SHARE * dailyCap))
      throw new IllegalArgumentException("missions.dailyCap no puede pasar del 35 % del tope diario (" + (int) Math.floor(PaseRules.MISSION_SHARE * dailyCap) + ")");
    List<String> unlocked = new ArrayList<>();
    if (missions.has("unlockedDimensions")) {
      if (!missions.get("unlockedDimensions").isJsonArray()) throw new IllegalArgumentException("missions.unlockedDimensions debe ser una lista");
      for (JsonElement e : missions.getAsJsonArray("unlockedDimensions")) {
        String dim = MissionDef.dimensionId(e.getAsString());
        if (!unlocked.contains(dim)) unlocked.add(dim);
      }
    } else unlocked.add(MissionDef.OVERWORLD);
    List<MissionDef> pool = new ArrayList<>();
    if (!missions.has("pool")) pool.addAll(d.missions());
    else {
      if (!missions.get("pool").isJsonArray()) throw new IllegalArgumentException("missions.pool debe ser una lista");
      Set<String> ids = new java.util.HashSet<>();
      for (JsonElement e : missions.getAsJsonArray("pool")) {
        if (!e.isJsonObject()) throw new IllegalArgumentException("cada misión de missions.pool debe ser un objeto");
        JsonObject o = e.getAsJsonObject();
        unknown(o, POOL, "missions.pool");
        String id = text(o, "id", null);
        if (!ids.add(id)) throw new IllegalArgumentException("id de misión repetido: " + id);
        MissionDef def = new MissionDef(id, typeOf(text(o, "type", null)), strings(o, "filter"), integer(o, "target", 1, 1, 1_000_000), integer(o, "xp", 0, 0, dailyCap),
            integer(o, "weight", 10, 0, MissionDef.MAX_WEIGHT), MissionDef.dimensionId(text(o, "requiresDimension", "")), text(o, "name", ""));
        if (!o.has("target")) throw new IllegalArgumentException("a la misión " + id + " le falta target");
        if (bool(o, "enabled", true)) pool.add(def);
      }
    }

    Map<String, Source> sources = new LinkedHashMap<>();
    sources.put(BOSS, source(root, BOSS, 400, 1600, dailyCap));
    sources.put(RAID, source(root, RAID, 500, 1500, dailyCap));
    sources.put(WEEKLY_RAID, source(root, WEEKLY_RAID, 1500, 1500, dailyCap));

    Map<String, Integer> caps = Map.of(PaseRules.MISSION, missionCap, BOSS, sources.get(BOSS).dailyCap(), RAID, sources.get(RAID).dailyCap(),
        WEEKLY_RAID, sources.get(WEEKLY_RAID).dailyCap());
    PaseRules rules = new PaseRules(
        integer(xp, "levels", d.levels(), 1, 10_000), integer(xp, "xpPerLevel", d.xpPerLevel(), 1, 10_000_000), dailyCap, boostCap, boostFactor,
        integer(xp, "boostDays", d.boostDays(), 0, 365), integer(xp, "extraLevelXp", d.extraLevelXp(), 1, 10_000_000),
        integer(xp, "maxExtraLevels", d.maxExtraLevels(), 0, 100_000), reset, zone, integer(season, "months", d.seasonMonths(), 1, 24), streak, caps, perDay, pool, unlocked);
    return new PaseConfig(enabled, rules, first, afk, Map.copyOf(sources));
  }

  private static Source source(JsonObject root, String name, int xp, int cap, int dailyCap) {
    JsonObject o = section(root, name, SOURCE);
    return new Source(bool(o, "enabled", true), integer(o, "xp", xp, 0, dailyCap), integer(o, "dailyCap", Math.min(cap, dailyCap), 0, dailyCap));
  }

  private static JsonObject section(JsonObject parent, String name, Set<String> allowed) {
    if (!parent.has(name)) return new JsonObject();
    if (!parent.get(name).isJsonObject()) throw new IllegalArgumentException(name + " debe ser un objeto");
    JsonObject o = parent.getAsJsonObject(name);
    unknown(o, allowed, name);
    return o;
  }

  private static int integer(JsonObject o, String key, int fallback, int min, int max) {
    if (!o.has(key)) return fallback;
    var p = o.get(key).getAsJsonPrimitive();
    if (!p.isNumber() || p.getAsDouble() != Math.rint(p.getAsDouble())) throw new IllegalArgumentException(key + " debe ser un número entero");
    int v = p.getAsInt();
    if (v < min || v > max) throw new IllegalArgumentException(key + " debe estar entre " + min + " y " + max);
    return v;
  }

  private static String text(JsonObject o, String key, String fallback) {
    if (!o.has(key)) {
      if (fallback == null) throw new IllegalArgumentException("Falta " + key);
      return fallback;
    }
    var p = o.get(key).getAsJsonPrimitive();
    if (!p.isString()) throw new IllegalArgumentException(key + " debe ser un texto");
    return p.getAsString();
  }

  private static List<String> strings(JsonObject o, String key) {
    List<String> out = new ArrayList<>();
    if (!o.has(key)) return out;
    if (!o.get(key).isJsonArray()) throw new IllegalArgumentException(key + " debe ser una lista de textos");
    for (JsonElement e : o.getAsJsonArray(key)) {
      if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException(key + " debe ser una lista de textos");
      out.add(e.getAsString());
    }
    return out;
  }

  private static boolean bool(JsonObject o, String key, boolean fallback) {
    if (!o.has(key)) return fallback;
    var p = o.get(key).getAsJsonPrimitive();
    if (!p.isBoolean()) throw new IllegalArgumentException(key + " debe ser true o false");
    return p.getAsBoolean();
  }

  private static void unknown(JsonObject o, Set<String> allowed, String where) {
    for (String k : o.keySet()) if (!allowed.contains(k)) throw new IllegalArgumentException("Clave desconocida en " + where + ": " + k);
  }

  /** The file written the first time. */
  public static String defaultJson() {
    PaseRules d = PaseRules.defaults();
    var root = new LinkedHashMap<String, Object>();
    root.put("formatVersion", FORMAT_VERSION);
    root.put("enabled", false);
    var xp = new LinkedHashMap<String, Object>();
    xp.put("levels", d.levels());
    xp.put("xpPerLevel", d.xpPerLevel());
    xp.put("dailyCap", d.dailyCap());
    xp.put("boostCap", d.boostCap());
    xp.put("boostFactor", d.boostFactor());
    xp.put("boostDays", d.boostDays());
    xp.put("extraLevelXp", d.extraLevelXp());
    xp.put("maxExtraLevels", d.maxExtraLevels());
    root.put("xp", xp);
    var season = new LinkedHashMap<String, Object>();
    season.put("months", d.seasonMonths());
    season.put("firstStart", "");
    root.put("season", season);
    var daily = new LinkedHashMap<String, Object>();
    daily.put("resetTime", "04:00");
    daily.put("zone", "");
    root.put("daily", daily);
    root.put("streak", Map.of("enabled", false));
    root.put("afk", Map.of("seconds", 150));
    var missions = new LinkedHashMap<String, Object>();
    missions.put("dailyCap", d.sourceCaps().get(PaseRules.MISSION));
    missions.put("perDay", d.missionsPerDay());
    missions.put("unlockedDimensions", d.unlockedDimensions());
    var pool = new java.util.ArrayList<Object>();
    for (MissionDef m : d.missions()) {
      var e = new LinkedHashMap<String, Object>();
      e.put("id", m.id());
      e.put("type", key(m.type()));
      e.put("filter", m.filter());
      e.put("target", m.target());
      e.put("xp", m.xp());
      e.put("weight", m.weight());
      e.put("enabled", true);
      e.put("requiresDimension", m.dimension());
      pool.add(e);
    }
    missions.put("pool", pool);
    root.put("missions", missions);
    root.put(BOSS, sourceJson(400, 1600));
    root.put(RAID, sourceJson(500, 1500));
    root.put(WEEKLY_RAID, sourceJson(1500, 1500));
    return new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
  }

  private static Map<String, Object> sourceJson(int xp, int cap) {
    var m = new LinkedHashMap<String, Object>();
    m.put("enabled", true);
    m.put("xp", xp);
    m.put("dailyCap", cap);
    return m;
  }

  /** The version 1 files had one fixed mission per kind; each becomes a pool entry with its kind as id, weight 10 and no filter. */
  private static JsonObject migrateV1(JsonObject v1) {
    JsonObject root = v1.deepCopy();
    root.addProperty("formatVersion", FORMAT_VERSION);
    if (!root.has("missions")) return root;
    if (!root.get("missions").isJsonObject()) throw new IllegalArgumentException("missions debe ser un objeto");
    JsonObject missions = root.getAsJsonObject("missions");
    unknown(missions, MISSIONS_V1, "missions");
    JsonObject types = missions.has("types") ? (missions.get("types").isJsonObject() ? missions.getAsJsonObject("types") : null) : new JsonObject();
    if (types == null) throw new IllegalArgumentException("missions.types debe ser un objeto");
    Set<String> known = new java.util.HashSet<>();
    for (MissionType t : MissionType.values()) if (t != MissionType.DELIVER_ITEMS) known.add(key(t));
    unknown(types, known, "missions.types");
    int[][] old = {{150, 350}, {80, 300}, {25, 350}, {3, 250}, {3, 300}, {2, 400}, {10, 300}};
    JsonArray pool = new JsonArray();
    for (MissionType t : MissionType.values()) {
      if (t == MissionType.DELIVER_ITEMS) continue;
      if (types.has(key(t)) && !types.get(key(t)).isJsonObject()) throw new IllegalArgumentException("missions.types." + key(t) + " debe ser un objeto");
      JsonObject o = types.has(key(t)) ? types.getAsJsonObject(key(t)) : new JsonObject();
      unknown(o, MISSION_V1, "missions.types." + key(t));
      JsonObject e = new JsonObject();
      e.addProperty("id", key(t));
      e.addProperty("type", key(t));
      e.add("filter", new JsonArray());
      e.add("target", o.has("target") ? o.get("target") : new com.google.gson.JsonPrimitive(old[t.ordinal()][0]));
      e.add("xp", o.has("xp") ? o.get("xp") : new com.google.gson.JsonPrimitive(old[t.ordinal()][1]));
      e.addProperty("weight", 10);
      e.add("enabled", o.has("enabled") ? o.get("enabled") : new com.google.gson.JsonPrimitive(true));
      e.addProperty("requiresDimension", MissionDef.OVERWORLD);
      pool.add(e);
    }
    missions.remove("types");
    missions.add("pool", pool);
    missions.add("unlockedDimensions", new JsonArray());
    missions.getAsJsonArray("unlockedDimensions").add(MissionDef.OVERWORLD);
    return root;
  }

  /** The text of a version 1 file as version 2. Throws if the old file is not valid or the result does not parse. */
  static String migratedText(String v1) {
    JsonObject root = migrateV1(JsonParser.parseString(v1).getAsJsonObject());
    String text = new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
    parse(text);
    return text;
  }

  private static boolean isV1(String text) {
    try {
      JsonElement e = JsonParser.parseString(text);
      return e.isJsonObject() && e.getAsJsonObject().has("formatVersion") && e.getAsJsonObject().get("formatVersion").isJsonPrimitive()
          && e.getAsJsonObject().get("formatVersion").getAsString().equals("1");
    } catch (JsonParseException broken) {
      return false;
    }
  }

  static void writeAtomic(Path path, String text) throws IOException {
    StorageFiles.createDirectories(path.getParent());
    Path temp = StorageFiles.createTempFile(path.getParent(), "zianutilities-pase-", ".tmp");
    try {
      StorageFiles.writeString(temp, text);
      StorageFiles.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      StorageFiles.deleteIfExists(temp);
    }
  }

  /** Version 1 to 2 on disk: parse everything first, keep the original in the first free .bak, write the new file atomically and read it back. */
  private static String migrateFile(Path path, String original) throws IOException {
    String v2 = migratedText(original);
    Path bak = path.resolveSibling(path.getFileName() + ".bak");
    for (int n = 2; StorageFiles.exists(bak); n++) bak = path.resolveSibling(path.getFileName() + ".bak" + n);
    writeAtomic(bak, original);
    writeAtomic(path, v2);
    String back = StorageFiles.readString(path);
    parse(back);
    return back;
  }

  /** Writes the list of unlocked dimensions into the file (the rest of the file is kept as it is). Returns the new text; the caller reloads. */
  static void saveUnlocked(Path path, List<String> dimensions) throws IOException {
    JsonObject root = JsonParser.parseString(StorageFiles.readString(path)).getAsJsonObject();
    if (!root.has("formatVersion") || root.get("formatVersion").getAsInt() != FORMAT_VERSION) throw new IOException("el archivo no es de la versión " + FORMAT_VERSION);
    JsonObject missions = root.has("missions") ? root.getAsJsonObject("missions") : new JsonObject();
    JsonArray list = new JsonArray();
    for (String dim : dimensions) list.add(MissionDef.dimensionId(dim));
    missions.add("unlockedDimensions", list);
    root.add("missions", missions);
    String text = new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
    parse(text);
    writeAtomic(path, text);
  }

  /** Risks the admin should know about that do not stop the config: a delivery that asks for ingots, blocks or nuggets (other mods may duplicate them). */
  public static List<String> warnings(PaseRules rules) {
    List<String> out = new ArrayList<>();
    for (MissionDef m : rules.missions())
      if (m.type() == MissionType.DELIVER_ITEMS)
        for (String f : m.filter())
          if (f.contains("ingot") || f.contains("block") || f.contains("nugget"))
            out.add("La misión de entrega " + m.id() + " acepta " + f + ": un ítem fabricado se puede duplicar con otros mods");
    return out;
  }

  /** Reads the file, creating it with the defaults the first time and migrating a version 1 file. */
  public static PaseConfig load(Path path) throws IOException {
    if (!StorageFiles.exists(path)) writeAtomic(path, defaultJson());
    String text = StorageFiles.readString(path);
    if (isV1(text)) text = migrateFile(path, text);
    return parse(text);
  }
}
