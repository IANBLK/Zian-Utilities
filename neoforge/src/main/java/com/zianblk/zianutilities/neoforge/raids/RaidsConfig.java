package com.zianblk.zianutilities.neoforge.raids;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zianblk.zianutilities.core.raids.DuelParams;
import com.zianblk.zianutilities.core.raids.DuelPhase;
import com.zianblk.zianutilities.core.pase.LootTable;
import com.zianblk.zianutilities.core.raids.RaidTierPolicy;
import com.zianblk.zianutilities.core.raids.RewardSpec;
import com.zianblk.zianutilities.neoforge.pase.RaidExtraTable;
import com.zianblk.zianutilities.core.storage.StorageFiles;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * config/zianutilities-raids.json. formatVersion 1, disabled by default. Any problem (unknown key, bad value,
 * newer formatVersion, broken JSON) throws and the module stays off: it never runs on a half-understood file.
 */
public record RaidsConfig(
    boolean enabled, int duelFromTier, boolean respectGenerationFilter, boolean safeRewardDelivery,
    Map<Integer, DuelParams> tiers, Map<Integer, List<LootTable.Entry>> extraRewards, Map<Integer, RewardSpec> rewards
) {
  /** With the default Pokemon prize of every tier. */
  public RaidsConfig(boolean enabled, int duelFromTier, boolean respectGenerationFilter, boolean safeRewardDelivery, Map<Integer, DuelParams> tiers, Map<Integer, List<LootTable.Entry>> extraRewards) {
    this(enabled, duelFromTier, respectGenerationFilter, safeRewardDelivery, tiers, extraRewards, defaultRewards());
  }

  private static Map<Integer, RewardSpec> defaultRewards() {
    Map<Integer, RewardSpec> out = new TreeMap<>();
    for (int tier = RaidTierPolicy.MIN_TIER; tier <= RaidTierPolicy.MAX_TIER; tier++) out.put(tier, RewardSpec.forTier(tier));
    return Map.copyOf(out);
  }

  /** The Pokemon prize of a tier (chance, IV range, perfect IVs); it replaces the perfect IVs of the Raid Dens tier. */
  public RewardSpec rewardFor(int tier) { return rewards.getOrDefault(tier, RewardSpec.forTier(tier)); }

  /** 2 adds minPlayerLevel, minArmor and extraRewards per tier; 3 adds attackAnimations (default true); 4 adds bossArmor (default 0); 5 adds rewardChance, rewardIvMin, rewardIvMax and rewardPerfectIvs per tier (defaults of RewardSpec.forTier). An older file reads as it is (all new keys optional) and is written as 5 the next time the editor saves. */
  public static final int FORMAT_VERSION = 5;
  private static final Set<String> TOP = Set.of("formatVersion", "enabled", "duelFromTier", "respectGenerationFilter", "rewardDelivery", "tiers");
  private static final Set<String> TIER = Set.of("timeLimitSeconds", "bossHealth", "bossDamage", "attackIntervalTicks", "telegraphTicks", "maxDamagePerHitFraction", "cooldownMinutes", "phases", "minPlayerLevel", "minArmor", "extraRewards", "attackAnimations", "bossArmor", "rewardChance", "rewardIvMin", "rewardIvMax", "rewardPerfectIvs");
  private static final Set<String> PHASE = Set.of("hpBelow", "damageMult", "intervalMult", "radius");

  public static RaidsConfig defaults() {
    return parse(defaultJson());
  }

  /** The generation filter depends only on respectGenerationFilter (never on the duel switch); a config that did not load keeps it on. */
  static boolean filterApplies(RaidsConfig config, boolean serverUp) { return serverUp && (config == null || config.respectGenerationFilter()); }

  /** True when no generation is open at all: Generation Control was never set up and the raids are not filtered. */
  static boolean noGenerationOpen(com.zianblk.zianutilities.core.generation.GenerationState state) { return state.getEnabled().isEmpty(); }

  public DuelParams paramsFor(int tier) {
    return tiers.getOrDefault(tier, DuelParams.defaults(tier));
  }

  public List<LootTable.Entry> extraFor(int tier) {
    return extraRewards.getOrDefault(tier, List.of());
  }

  public static RaidsConfig parse(String json) {
    try {
      return parse0(json);
    } catch (IllegalStateException | UnsupportedOperationException | ClassCastException bad) {
      throw new IllegalArgumentException("Valor con tipo incorrecto: " + bad.getMessage(), bad);
    }
  }

  private static RaidsConfig parse0(String json) {
    JsonObject root;
    try {
      JsonElement element = JsonParser.parseString(json);
      if (!element.isJsonObject()) throw new IllegalArgumentException("El archivo debe ser un objeto JSON");
      root = element.getAsJsonObject();
    } catch (com.google.gson.JsonParseException broken) {
      throw new IllegalArgumentException("JSON inválido: " + broken.getMessage(), broken);
    }
    unknown(root, TOP, "raíz");
    if (!root.has("formatVersion") || root.get("formatVersion").getAsInt() < 1 || root.get("formatVersion").getAsInt() > FORMAT_VERSION)
      throw new IllegalArgumentException("formatVersion no soportado (esta versión llega hasta " + FORMAT_VERSION + ")");
    boolean enabled = bool(root, "enabled", false);
    int from = root.has("duelFromTier") ? root.get("duelFromTier").getAsInt() : 5;
    if (!RaidTierPolicy.validTier(from)) throw new IllegalArgumentException("duelFromTier debe estar entre 1 y 7");
    boolean generation = bool(root, "respectGenerationFilter", true);
    String delivery = root.has("rewardDelivery") ? root.get("rewardDelivery").getAsString() : "safe";
    if (!delivery.equals("safe") && !delivery.equals("raiddens")) throw new IllegalArgumentException("rewardDelivery debe ser safe o raiddens");
    Map<Integer, DuelParams> tiers = new TreeMap<>();
    JsonObject given = root.has("tiers") ? root.getAsJsonObject("tiers") : new JsonObject();
    for (String key : given.keySet()) {
      int tier;
      try {
        tier = Integer.parseInt(key);
      } catch (NumberFormatException bad) {
        throw new IllegalArgumentException("Tier desconocido: " + key);
      }
      if (!RaidTierPolicy.validTier(tier)) throw new IllegalArgumentException("Tier fuera de rango: " + key);
    }
    Map<Integer, List<LootTable.Entry>> extra = new TreeMap<>();
    Map<Integer, RewardSpec> rewards = new TreeMap<>();
    for (int tier = RaidTierPolicy.MIN_TIER; tier <= RaidTierPolicy.MAX_TIER; tier++) {
      JsonObject o = given.has(String.valueOf(tier)) ? given.getAsJsonObject(String.valueOf(tier)) : null;
      tiers.put(tier, tierParams(tier, o));
      rewards.put(tier, rewardSpec(o, RewardSpec.forTier(tier), "tier " + tier));
      if (o != null && o.has("extraRewards")) {
        var table = extraTable(o.get("extraRewards"), "tier " + tier + ".extraRewards");
        if (!table.isEmpty()) extra.put(tier, table);
      }
    }
    return new RaidsConfig(enabled, from, generation, delivery.equals("safe"), Map.copyOf(tiers), Map.copyOf(extra), Map.copyOf(rewards));
  }

  private static DuelParams tierParams(int tier, JsonObject o) {
    DuelParams d = DuelParams.defaults(tier);
    if (o == null) return d;
    unknown(o, TIER, "tier " + tier);
    return duelParams(tier, o, d);
  }

  /** The Pokemon prize keys of a tier or weekly raid over the given defaults (rewardLevel only where the caller reads it). */
  static RewardSpec rewardSpec(JsonObject o, RewardSpec d, String where) {
    if (o == null) return d;
    try {
      if (o.has("rewardLevel") && o.get("rewardLevel").getAsInt() < 1) throw new IllegalArgumentException("rewardLevel must be 1..100 (leave it out for Raid Dens' level)");
      double chance = o.has("rewardChance") ? o.get("rewardChance").getAsJsonPrimitive().getAsDouble() : d.chance();
      return new RewardSpec(chance, o.has("rewardIvMin") ? o.get("rewardIvMin").getAsInt() : d.ivMin(), o.has("rewardIvMax") ? o.get("rewardIvMax").getAsInt() : d.ivMax(),
          o.has("rewardPerfectIvs") ? o.get("rewardPerfectIvs").getAsInt() : d.perfectIvs(), o.has("rewardLevel") ? o.get("rewardLevel").getAsInt() : d.level());
    } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException bad) {
      throw new IllegalArgumentException(where + ": " + bad.getMessage(), bad);
    }
  }

  /** The extra rewards of a tier or weekly raid; every problem comes out as an IllegalArgumentException that names where it is. */
  static List<LootTable.Entry> extraTable(JsonElement element, String where) {
    try {
      return RaidExtraTable.parse(element, where);
    } catch (com.zianblk.zianutilities.neoforge.LocalizedException.Argument bad) {
      throw new IllegalArgumentException(where + ": " + bad.getMessage(), bad);
    }
  }

  /** The numbers of a duel over the given defaults; the caller has already checked the keys. Shared with the weekly raid. */
  static DuelParams duelParams(int tier, JsonObject o, DuelParams d) {
    List<DuelPhase> phases = d.phases();
    if (o.has("phases")) {
      JsonArray array = o.getAsJsonArray("phases");
      phases = new java.util.ArrayList<>();
      for (JsonElement e : array) {
        JsonObject p = e.getAsJsonObject();
        unknown(p, PHASE, "fase de tier " + tier);
        phases.add(new DuelPhase(num(p, "hpBelow", 1), num(p, "damageMult", 1), num(p, "intervalMult", 1), num(p, "radius", 3.5)));
      }
    }
    return new DuelParams(
        o.has("timeLimitSeconds") ? o.get("timeLimitSeconds").getAsInt() : d.timeLimitSeconds(),
        num(o, "bossHealth", d.bossHealth()), num(o, "bossDamage", d.bossDamage()),
        o.has("attackIntervalTicks") ? o.get("attackIntervalTicks").getAsInt() : d.attackIntervalTicks(),
        o.has("telegraphTicks") ? o.get("telegraphTicks").getAsInt() : d.telegraphTicks(),
        num(o, "maxDamagePerHitFraction", d.maxDamagePerHitFraction()),
        o.has("cooldownMinutes") ? o.get("cooldownMinutes").getAsInt() : d.cooldownMinutes(), phases,
        o.has("minPlayerLevel") ? o.get("minPlayerLevel").getAsInt() : d.minPlayerLevel(), o.has("minArmor") ? o.get("minArmor").getAsInt() : d.minArmor(), bool(o, "attackAnimations", d.attackAnimations()), o.has("bossArmor") ? o.get("bossArmor").getAsInt() : d.bossArmor());
  }

  private static double num(JsonObject o, String key, double fallback) {
    return o.has(key) ? o.get(key).getAsDouble() : fallback;
  }

  private static boolean bool(JsonObject o, String key, boolean fallback) {
    if (!o.has(key)) return fallback;
    var p = o.get(key).getAsJsonPrimitive();
    if (!p.isBoolean()) throw new IllegalArgumentException(key + " debe ser true o false");
    return p.getAsBoolean();
  }

  private static void unknown(JsonObject o, Set<String> allowed, String where) {
    for (String key : o.keySet()) if (!allowed.contains(key)) throw new IllegalArgumentException("Clave desconocida en " + where + ": " + key);
  }

  /** The file written the first time: every tier from 5 up listed with the numbers in use. */
  public static String defaultJson() {
    return toJson(false);
  }

  /** The canonical file text (what the editor writes): every tier with every field, so what the admin sees is what runs. */
  public String toJson() {
    return gson().toJson(doc(this, true)) + "\n";
  }

  private static com.google.gson.Gson gson() {
    return new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
  }

  private static String toJson(boolean allTiers) {
    RaidsConfig d = parse("{\"formatVersion\":" + FORMAT_VERSION + "}");
    return gson().toJson(doc(d, allTiers)) + "\n";
  }

  /** A number as the admin would write it: whole values without a decimal point. */
  public static void putNum(JsonObject o, String key, double v) {
    if (v == Math.rint(v) && Math.abs(v) < 1e15) o.addProperty(key, (long) v);
    else o.addProperty(key, v);
  }

  /** The config as a JSON document with every field written; only the default file leaves out tiers 1 to 4. */
  public static JsonObject doc(RaidsConfig c, boolean allTiers) {
    var root = new JsonObject();
    root.addProperty("formatVersion", FORMAT_VERSION);
    root.addProperty("enabled", c.enabled());
    root.addProperty("duelFromTier", c.duelFromTier());
    root.addProperty("respectGenerationFilter", c.respectGenerationFilter());
    root.addProperty("rewardDelivery", c.safeRewardDelivery() ? "safe" : "raiddens");
    var tiers = new JsonObject();
    for (int tier = allTiers ? RaidTierPolicy.MIN_TIER : 5; tier <= RaidTierPolicy.MAX_TIER; tier++) {
      DuelParams d = c.paramsFor(tier);
      var t = new JsonObject();
      t.addProperty("timeLimitSeconds", d.timeLimitSeconds());
      putNum(t, "bossHealth", d.bossHealth());
      putNum(t, "bossDamage", d.bossDamage());
      t.addProperty("attackIntervalTicks", d.attackIntervalTicks());
      t.addProperty("telegraphTicks", d.telegraphTicks());
      putNum(t, "maxDamagePerHitFraction", d.maxDamagePerHitFraction());
      t.addProperty("cooldownMinutes", d.cooldownMinutes());
      t.addProperty("minPlayerLevel", d.minPlayerLevel());
      t.addProperty("minArmor", d.minArmor());
      t.addProperty("attackAnimations", d.attackAnimations());
      t.addProperty("bossArmor", d.bossArmor());
      RewardSpec reward = c.rewardFor(tier);
      putNum(t, "rewardChance", reward.chance());
      t.addProperty("rewardIvMin", reward.ivMin());
      t.addProperty("rewardIvMax", reward.ivMax());
      t.addProperty("rewardPerfectIvs", reward.perfectIvs());
      var phases = new JsonArray();
      for (DuelPhase p : d.phases()) {
        var o = new JsonObject();
        putNum(o, "hpBelow", p.hpBelow());
        putNum(o, "damageMult", p.damageMult());
        putNum(o, "intervalMult", p.intervalMult());
        putNum(o, "radius", p.radius());
        phases.add(o);
      }
      t.add("phases", phases);
      t.add("extraRewards", RaidExtraTable.toJson(c.extraFor(tier)));
      tiers.add(String.valueOf(tier), t);
    }
    root.add("tiers", tiers);
    return root;
  }

  public static RaidsConfig load(Path path) throws IOException {
    if (!StorageFiles.exists(path)) {
      StorageFiles.createDirectories(path.getParent());
      Path temp = StorageFiles.createTempFile(path.getParent(), "zianutilities-raids-", ".tmp");
      try {
        StorageFiles.writeString(temp, defaultJson());
        StorageFiles.move(temp, path, StandardCopyOption.ATOMIC_MOVE);
      } finally {
        StorageFiles.deleteIfExists(temp);
      }
    }
    return parse(StorageFiles.readString(path));
  }
}
