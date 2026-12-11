package com.zianblk.zianutilities.neoforge.raids;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zianblk.zianutilities.core.raids.DuelRules;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The checks of the raids editor on the JSON documents it edits. Pure (no Minecraft): the screen runs them to mark what is wrong and the server runs
 * them again on every save, before the real parsers (RaidsConfig and WeeklyConfig) and the checks that need the game (items, species, loot tables).
 * Each issue has a translatable message ({@code key}, Spanish fallback, String or Number args) and the {@code path} of the field it is about.
 */
public final class RaidEditorChecks {
  public record Issue(String path, String key, String es, List<Object> args) {
    public Issue {
      args = List.copyOf(args);
    }
  }

  public static final String ERR_NUMBER = "zianutilities.raids.editor.err.number", ES_NUMBER = "«%s» debe ser un número";
  public static final String ERR_INT = "zianutilities.raids.editor.err.integer", ES_INT = "«%s» debe ser un número entero";
  public static final String ERR_RANGE = "zianutilities.raids.editor.err.range", ES_RANGE = "«%s» debe estar entre %s y %s";
  public static final String ERR_PHASE_ORDER = "zianutilities.raids.editor.err.phase_order", ES_PHASE_ORDER = "Fase %s: la primera fase empieza con la vida al máximo (100) y cada una baja respecto a la anterior";
  public static final String ERR_PHASES = "zianutilities.raids.editor.err.phases", ES_PHASES = "Tier %s: debe tener entre 1 y 8 fases";
  public static final String ERR_CHOICE = "zianutilities.raids.editor.err.choice", ES_CHOICE = "«%s» no admite «%s»";
  public static final String ERR_TEXT = "zianutilities.raids.editor.err.text", ES_TEXT = "«%s» no puede quedar vacío ni pasar de %s caracteres";
  public static final String ERR_ID = "zianutilities.raids.editor.err.id", ES_ID = "El id «%s» no vale: usa a-z, 0-9, _ y -, de 1 a 40 caracteres";
  public static final String ERR_ID_DUP = "zianutilities.raids.editor.err.id_dup", ES_ID_DUP = "Ya hay otra raid con el id «%s»";
  public static final String ERR_NO_RAIDS = "zianutilities.raids.editor.err.no_raids", ES_NO_RAIDS = "La raid semanal está activada pero no hay ninguna raid en la lista";
  public static final String ERR_WEIGHT = "zianutilities.raids.editor.err.weight", ES_WEIGHT = "Premio %s: el peso debe estar entre 1 y 1.000.000";
  public static final String ERR_LOOT = "zianutilities.raids.editor.err.loot_syntax", ES_LOOT = "«%s» no es un id de tabla de botín válido (ejemplo: cobblemonraiddens:raid/tier_5)";
  public static final String ERR_BOOL = "zianutilities.raids.editor.err.bool", ES_BOOL = "«%s» debe ser sí o no";
  public static final String ERR_ZONE = "zianutilities.raids.editor.err.zone", ES_ZONE = "La zona horaria «%s» no existe; usa un nombre como Europe/Madrid o America/Mexico_City (vacío = la del servidor)";
  public static final String ERR_IV_ORDER = "zianutilities.raids.editor.err.iv_order", ES_IV_ORDER = "IVs mínimo no puede ser mayor que IVs máximo (%s > %s)";
  public static final String ERR_PARSE = "zianutilities.raids.editor.err.parse", ES_PARSE = "%s";

  public static final List<String> TIERS = List.of("TIER_ONE", "TIER_TWO", "TIER_THREE", "TIER_FOUR", "TIER_FIVE", "TIER_SIX", "TIER_SEVEN");
  public static final List<String> TYPES = List.of("NORMAL", "FIRE", "WATER", "GRASS", "ELECTRIC", "ICE", "FIGHTING", "POISON", "GROUND", "FLYING", "PSYCHIC", "BUG", "ROCK", "GHOST", "DRAGON", "DARK", "STEEL", "FAIRY");
  private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,40}");
  private static final Pattern LOOT = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
  private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

  private RaidEditorChecks() {}

  /** Keys that have a field label in the lang files (zianutilities.raids.editor.f.<key>); the others show as they are. */
  static final Set<String> FIELDS = Set.of("timeLimitSeconds", "bossHealth", "bossDamage", "attackIntervalTicks", "telegraphTicks", "maxDamagePerHitFraction",
      "cooldownMinutes", "minPlayerLevel", "minArmor", "duelFromTier", "rewardDelivery", "time", "zone", "dimension", "x", "y", "z", "yaw", "attemptsPerWeek",
      "rewardsPerWeek", "turnSeconds", "maxTurnMinutes", "displayName", "mode", "species", "raid_tier", "raid_type", "required_damage", "loot_table", "level", "boss",
      "pickOrder", "dayOfWeek", "announce", "respectGenerationFilter", "attackAnimations", "bossArmor", "alphaBoss", "alphaRewardChance", "shinyBoss", "shinyRewardChance", "rewardChance", "rewardIvMin", "rewardIvMax", "rewardPerfectIvs", "rewardLevel", "hpBelow", "damageMult", "intervalMult", "radius");

  /** The name of a field as the reader knows it («Especie del jefe»), not its key in the JSON («species»). */
  static String field(String key) {
    return FIELDS.contains(key) ? com.zianblk.zianutilities.neoforge.Tr.label("zianutilities.raids.editor.f." + key, key) : key;
  }

  static String fmt(double v) {
    return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.format(Locale.ROOT, "%,d", (long) v) : Double.toString(v);
  }

  /** The number at {@code key} (or NaN when absent or wrong, after reporting). {@code integer} refuses decimals; absent keys are fine (they read as the default). */
  static double number(JsonObject o, String key, String path, double lo, double hi, boolean integer, List<Issue> out) { return number(o, key, path, lo, hi, integer, RaidUnits.PLAIN, out); }

  /** Same, with the limits written in the unit the OP sees (seconds, percent) while the JSON keeps ticks and fractions. */
  static double number(JsonObject o, String key, String path, double lo, double hi, boolean integer, RaidUnits unit, List<Issue> out) {
    if (o == null || !o.has(key)) return Double.NaN;
    JsonElement e = o.get(key);
    if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
      out.add(new Issue(path, ERR_NUMBER, ES_NUMBER, List.of(field(key))));
      return Double.NaN;
    }
    double v = e.getAsDouble();
    if (integer && v != Math.rint(v)) {
      out.add(new Issue(path, ERR_INT, ES_INT, List.of(field(key))));
      return Double.NaN;
    }
    if (!(v >= lo && v <= hi)) {
      out.add(new Issue(path, ERR_RANGE, ES_RANGE, List.of(field(key), unit == RaidUnits.PLAIN ? fmt(lo) : unit.show(lo), unit == RaidUnits.PLAIN ? fmt(hi) : unit.show(hi))));
      return Double.NaN;
    }
    return v;
  }

  private static String text(JsonObject o, String key) {
    return o != null && o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isString() ? o.get(key).getAsString() : null;
  }

  private static void choice(JsonObject o, String key, String path, List<String> allowed, List<Issue> out) {
    if (o == null || !o.has(key)) return;
    String v = text(o, key);
    if (v == null || !allowed.contains(v)) out.add(new Issue(path, ERR_CHOICE, ES_CHOICE, List.of(field(key), String.valueOf(v == null ? o.get(key) : v))));
  }

  private static void bool(JsonObject o, String key, String path, List<Issue> out) {
    if (o != null && o.has(key) && !(o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isBoolean())) out.add(new Issue(path, ERR_BOOL, ES_BOOL, List.of(field(key))));
  }

  // ---------------------------------------------------------------- duel numbers (a tier, or the duel of a weekly raid)

  /** The numbers of one duel block. {@code path} prefixes the issues; {@code tier} only names the phase problems. */
  static void duel(JsonObject o, String path, String tierLabel, boolean cooldown, List<Issue> out) {
    number(o, "timeLimitSeconds", path + ".timeLimitSeconds", 10, 3600, true, out);
    number(o, "bossHealth", path + ".bossHealth", 1, 1_000_000, false, out);
    number(o, "bossDamage", path + ".bossDamage", 0.5, 1000, false, out);
    number(o, "attackIntervalTicks", path + ".attackIntervalTicks", 10, 1200, true, RaidUnits.SECONDS, out);
    number(o, "telegraphTicks", path + ".telegraphTicks", 5, 200, true, RaidUnits.SECONDS, out);
    number(o, "maxDamagePerHitFraction", path + ".maxDamagePerHitFraction", 0.001, 1, false, RaidUnits.PERCENT, out);
    if (cooldown) number(o, "cooldownMinutes", path + ".cooldownMinutes", 0, 525_600, true, out);
    number(o, "minPlayerLevel", path + ".minPlayerLevel", 0, 1000, true, out);
    number(o, "minArmor", path + ".minArmor", 0, 40, true, out);
    number(o, "bossArmor", path + ".bossArmor", 0, 30, true, out);
    if (o == null || !o.has("phases")) return;
    if (!o.get("phases").isJsonArray()) {
      out.add(new Issue(path + ".phases", ERR_PARSE, ES_PARSE, List.of("phases debe ser una lista")));
      return;
    }
    var phases = o.getAsJsonArray("phases");
    if (phases.isEmpty() || phases.size() > 8) out.add(new Issue(path + ".phases", ERR_PHASES, ES_PHASES, List.of(tierLabel)));
    List<Double> below = new ArrayList<>();
    boolean numeric = true;
    for (int i = 0; i < phases.size(); i++) {
      if (!phases.get(i).isJsonObject()) {
        out.add(new Issue(path + ".phases." + i, ERR_PARSE, ES_PARSE, List.of("cada fase debe ser un objeto")));
        numeric = false;
        continue;
      }
      JsonObject p = phases.get(i).getAsJsonObject();
      String at = path + ".phases." + i;
      double hp = number(p, "hpBelow", at + ".hpBelow", 0.01, 1, false, RaidUnits.PERCENT, out);
      number(p, "damageMult", at + ".damageMult", 0.01, 10, false, out);
      number(p, "intervalMult", at + ".intervalMult", 0.2, 5, false, out);
      number(p, "radius", at + ".radius", 1, 16, false, out);
      if (Double.isNaN(hp)) numeric = false;
      else below.add(hp);
    }
    if (numeric && !below.isEmpty()) {
      int bad = DuelRules.firstOutOfOrder(below);
      if (bad >= 0) out.add(new Issue(path + ".phases." + bad + ".hpBelow", ERR_PHASE_ORDER, ES_PHASE_ORDER, List.of(bad + 1)));
    }
  }

  /** The Pokemon prize keys (chance in percent, IV range, guaranteed perfect IVs, and the level only on the weekly raid). */
  private static void reward(JsonObject o, String path, boolean level, List<Issue> out) {
    number(o, "rewardChance", path + ".rewardChance", 0, 1, false, RaidUnits.PERCENT, out);
    double lo = number(o, "rewardIvMin", path + ".rewardIvMin", 0, 31, true, out);
    double hi = number(o, "rewardIvMax", path + ".rewardIvMax", 0, 31, true, out);
    number(o, "rewardPerfectIvs", path + ".rewardPerfectIvs", 0, 6, true, out);
    if (level) number(o, "rewardLevel", path + ".rewardLevel", 1, 100, true, out);
    if (!Double.isNaN(lo) && !Double.isNaN(hi) && lo > hi) out.add(new Issue(path + ".rewardIvMin", ERR_IV_ORDER, ES_IV_ORDER, List.of((int) lo, (int) hi)));
  }

  private static void extra(JsonObject o, String path, List<Issue> out) {
    if (o == null || !o.has("extraRewards")) return;
    if (!o.get("extraRewards").isJsonArray()) {
      out.add(new Issue(path, ERR_PARSE, ES_PARSE, List.of("extraRewards debe ser una lista")));
      return;
    }
    var list = o.getAsJsonArray("extraRewards");
    for (int i = 0; i < list.size(); i++) {
      if (!list.get(i).isJsonObject()) continue;
      JsonObject entry = list.get(i).getAsJsonObject();
      double w = number(entry, "weight", path + "." + i + ".weight", 1, 1_000_000, true, out);
      if (!entry.has("weight") && !Double.isNaN(w)) out.add(new Issue(path + "." + i, ERR_WEIGHT, ES_WEIGHT, List.of(i + 1)));
    }
  }

  // ---------------------------------------------------------------- the duels file

  public static List<Issue> raids(JsonObject doc) {
    List<Issue> out = new ArrayList<>();
    bool(doc, "enabled", "enabled", out);
    bool(doc, "respectGenerationFilter", "respectGenerationFilter", out);
    number(doc, "duelFromTier", "duelFromTier", 1, 7, true, out);
    if (doc.has("rewardDelivery") && !List.of("safe", "raiddens").contains(text(doc, "rewardDelivery"))) out.add(new Issue("rewardDelivery", ERR_CHOICE, ES_CHOICE, List.of(field("rewardDelivery"), String.valueOf(doc.get("rewardDelivery")))));
    if (doc.has("tiers") && doc.get("tiers").isJsonObject())
      for (var e : doc.getAsJsonObject("tiers").entrySet()) {
        if (!e.getValue().isJsonObject()) continue;
        JsonObject t = e.getValue().getAsJsonObject();
        duel(t, "tier." + e.getKey(), e.getKey(), true, out);
        bool(t, "attackAnimations", "tier." + e.getKey() + ".attackAnimations", out);
        reward(t, "tier." + e.getKey(), false, out);
        extra(t, "tier." + e.getKey() + ".extra", out);
      }
    return out;
  }

  // ---------------------------------------------------------------- the weekly file

  public static List<Issue> weekly(JsonObject doc) {
    List<Issue> out = new ArrayList<>();
    bool(doc, "enabled", "enabled", out);
    JsonObject rot = doc.has("rotation") && doc.get("rotation").isJsonObject() ? doc.getAsJsonObject("rotation") : null;
    if (rot != null) {
      choice(rot, "dayOfWeek", "rotation.dayOfWeek", java.util.Arrays.stream(DayOfWeek.values()).map(Enum::name).toList(), out);
      choice(rot, "pickOrder", "rotation.pickOrder", List.of("SEQUENTIAL", "RANDOM"), out);
      bool(rot, "announce", "rotation.announce", out);
      String time = text(rot, "time");
      if (rot.has("time")) {
        try {
          LocalTime.parse(time == null ? "" : time);
        } catch (java.time.DateTimeException bad) {
          out.add(new Issue("rotation.time", ERR_CHOICE, ES_CHOICE, List.of(field("time"), String.valueOf(time) + " (HH:MM)")));
        }
      }
      String zone = text(rot, "zone");
      if (rot.has("zone") && zone != null && !zone.isBlank()) {
        try {
          ZoneId.of(zone);
        } catch (java.time.DateTimeException bad) {
          out.add(new Issue("rotation.zone", ERR_ZONE, ES_ZONE, List.of(zone)));
        }
      }
    }
    JsonObject ent = doc.has("entrance") && doc.get("entrance").isJsonObject() ? doc.getAsJsonObject("entrance") : null;
    if (ent != null) {
      String dim = text(ent, "dimension");
      if (ent.has("dimension") && (dim == null || !DIMENSION.matcher(dim).matches())) out.add(new Issue("entrance.dimension", ERR_CHOICE, ES_CHOICE, List.of(field("dimension"), String.valueOf(dim))));
      number(ent, "x", "entrance.x", -3.0E7, 3.0E7, false, out);
      number(ent, "y", "entrance.y", -2048, 2048, false, out);
      number(ent, "z", "entrance.z", -3.0E7, 3.0E7, false, out);
      number(ent, "yaw", "entrance.yaw", -360, 360, false, out);
    }
    JsonObject lim = doc.has("limits") && doc.get("limits").isJsonObject() ? doc.getAsJsonObject("limits") : null;
    number(lim, "attemptsPerWeek", "limits.attemptsPerWeek", 0, 10_000, true, out);
    number(lim, "rewardsPerWeek", "limits.rewardsPerWeek", 0, 10_000, true, out);
    JsonObject queue = doc.has("queue") && doc.get("queue").isJsonObject() ? doc.getAsJsonObject("queue") : null;
    number(queue, "turnSeconds", "queue.turnSeconds", 30, 600, true, out);
    number(queue, "maxTurnMinutes", "queue.maxTurnMinutes", 1, 120, true, out);
    var raids = doc.has("raids") && doc.get("raids").isJsonArray() ? doc.getAsJsonArray("raids") : new com.google.gson.JsonArray();
    boolean enabled = doc.has("enabled") && doc.get("enabled").isJsonPrimitive() && doc.get("enabled").getAsJsonPrimitive().isBoolean() && doc.get("enabled").getAsBoolean();
    if (enabled && raids.isEmpty()) out.add(new Issue("raids", ERR_NO_RAIDS, ES_NO_RAIDS, List.of()));
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < raids.size(); i++) {
      if (!raids.get(i).isJsonObject()) continue;
      raid(raids.get(i).getAsJsonObject(), "raid." + i, seen, out);
    }
    return out;
  }

  private static void raid(JsonObject r, String path, Set<String> seen, List<Issue> out) {
    String id = text(r, "id");
    if (id == null || !ID.matcher(id).matches()) out.add(new Issue(path + ".id", ERR_ID, ES_ID, List.of(String.valueOf(id == null ? "" : id))));
    else if (!seen.add(id)) out.add(new Issue(path + ".id", ERR_ID_DUP, ES_ID_DUP, List.of(id)));
    String name = text(r, "displayName");
    if (r.has("displayName") && (name == null || name.isBlank() || name.length() > 80)) out.add(new Issue(path + ".displayName", ERR_TEXT, ES_TEXT, List.of(field("displayName"), 80)));
    choice(r, "mode", path + ".mode", List.of("DUEL", "BATTLE"), out);
    JsonObject boss = r.has("boss") && r.get("boss").isJsonObject() ? r.getAsJsonObject("boss") : null;
    if (boss == null) {
      out.add(new Issue(path + ".boss", ERR_TEXT, ES_TEXT, List.of(field("boss"), 80)));
    } else {
      if (!boss.has("raid_tier")) out.add(new Issue(path + ".boss.raid_tier", ERR_CHOICE, ES_CHOICE, List.of(field("raid_tier"), "-")));
      if (!boss.has("raid_type")) out.add(new Issue(path + ".boss.raid_type", ERR_TEXT, ES_TEXT, List.of(field("raid_type"), 40)));
      choice(boss, "raid_tier", path + ".boss.raid_tier", TIERS, out);
      number(boss, "required_damage", path + ".boss.required_damage", 0, 1, false, out);
      JsonObject mon = boss.has("pokemon") && boss.get("pokemon").isJsonObject() ? boss.getAsJsonObject("pokemon") : null;
      number(mon, "level", path + ".boss.pokemon.level", 1, 100, true, out);
      String species = text(mon, "species");
      if (mon == null || !mon.has("species") || species == null || species.isBlank()) out.add(new Issue(path + ".boss.pokemon.species", ERR_TEXT, ES_TEXT, List.of(field("species"), 80)));
      String type = text(boss, "raid_type");
      if (boss.has("raid_type") && (type == null || type.isBlank())) out.add(new Issue(path + ".boss.raid_type", ERR_TEXT, ES_TEXT, List.of(field("raid_type"), 40)));
      String loot = text(boss, "loot_table");
      if (boss.has("loot_table") && (loot == null || !LOOT.matcher(loot).matches())) out.add(new Issue(path + ".boss.loot_table", ERR_LOOT, ES_LOOT, List.of(String.valueOf(loot))));
    }
    if (r.has("duel") && r.get("duel").isJsonObject()) duel(r.getAsJsonObject("duel"), path + ".duel", String.valueOf(id), false, out);
    bool(r, "alphaBoss", path + ".alphaBoss", out);
    bool(r, "shinyBoss", path + ".shinyBoss", out);
    number(r, "alphaRewardChance", path + ".alphaRewardChance", 0, 1, false, RaidUnits.PERCENT, out);
    number(r, "shinyRewardChance", path + ".shinyRewardChance", 0, 1, false, RaidUnits.PERCENT, out);
    reward(r, path, true, out);
    JsonObject lim = r.has("limits") && r.get("limits").isJsonObject() ? r.getAsJsonObject("limits") : null;
    number(lim, "attemptsPerWeek", path + ".limits.attemptsPerWeek", 0, 10_000, true, out);
    number(lim, "rewardsPerWeek", path + ".limits.rewardsPerWeek", 0, 10_000, true, out);
    extra(r, path + ".extra", out);
  }
}
