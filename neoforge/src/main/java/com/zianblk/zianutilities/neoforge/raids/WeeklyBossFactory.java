package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import com.necro.raid.dens.common.registry.custom.RaidRegistry;
import com.necro.raid.dens.common.registry.store.RegistryCache;
import net.minecraft.resources.ResourceLocation;

/** The only place where the JSON of a weekly raid becomes a Raid Dens RaidBoss (RaidBoss.GSON, same keys as its datapack). */
final class WeeklyBossFactory {
  static final String NAMESPACE = "zianutilities";
  static final String PATH_PREFIX = "weekly/";

  /** The alpha/shiny settings of every weekly boss built so far, by boss id; RaidBossRewardMixin reads them when Raid Dens makes the reward. */
  private static final java.util.Map<ResourceLocation, WeeklyConfig.Marks> MARKS = new java.util.concurrent.ConcurrentHashMap<>();

  private WeeklyBossFactory() {}

  /** What each boss had applied last, so switching alphaBoss/shinyBoss off puts them back. */
  private static final java.util.Map<ResourceLocation, WeeklyConfig.Marks> APPLIED = new java.util.concurrent.ConcurrentHashMap<>();

  /** The marks of a boss: those of the raid in the live config (an edit counts from the next fight, not the next rotation); the frozen ones if the raid is gone. */
  static WeeklyConfig.Marks marksOf(RaidBoss boss) {
    if (boss == null || boss.getId() == null) return null;
    var frozen = MARKS.get(boss.getId());
    return frozen == null ? null : live(raidIdOf(boss.getId()), frozen);
  }

  static WeeklyConfig.Marks live(String raidId, WeeklyConfig.Marks frozen) {
    var config = WeeklyRuntime.config;
    var raid = config == null ? null : config.raid(raidId);
    return raid == null ? frozen : raid.marks();
  }

  /** Alpha/shiny of the boss itself, from the live config. Called every time the runtime hands the boss out, so the next fight sees an edit. */
  static void applyMarks(RaidBoss boss, String raidId, WeeklyConfig.Marks frozen) {
    var marks = live(raidId, frozen);
    var before = APPLIED.put(boss.getId(), marks);
    var properties = boss.getBossProperties();
    if (marks.alphaBoss()) properties.setAlpha(true); else if (before != null && before.alphaBoss()) properties.setAlpha(false);
    if (marks.shinyBoss()) properties.setShiny(true); else if (before != null && before.shinyBoss()) properties.setShiny(false);
  }

  /** The boss of a raid not tied to a week (validation, or a raid that is only in the list). */
  static RaidBoss build(WeeklyConfig.Raid raid) { return build(raid, 0); }

  /**
   * weekNumber > 0 gives the id weekly/<id>-w<week>, so two versions of the same raid id (the frozen snapshot of the
   * week and the edited one in the config) never share a registry entry.
   */
  /** A raid whose boss names an item this server does not have: only that raid is switched off, the rest of the file keeps working. */
  static final class BadItem extends IllegalArgumentException {
    BadItem(String message) { super(message); }
  }

  static RaidBoss build(WeeklyConfig.Raid raid, long weekNumber) {
    String badItem = BossItems.unknown(raid.boss());
    if (badItem != null) throw new BadItem("raid " + raid.id() + ": el ítem «" + badItem + "» del jefe no existe en este servidor");
    RaidBoss boss;
    try {
      boss = RaidBoss.GSON.fromJson(raid.boss().deepCopy(), RaidBoss.class);
      if (boss == null) throw new IllegalArgumentException("vacío");
      boss.setId(ResourceLocation.fromNamespaceAndPath(NAMESPACE, PATH_PREFIX + raid.id() + (weekNumber > 0 ? "-w" + weekNumber : "")));
      boss.applyDefaults();
    } catch (RuntimeException bad) {
      throw new IllegalArgumentException("raid " + raid.id() + ": Raid Dens no acepta el jefe: " + bad.getMessage(), bad);
    }
    var properties = boss.getBossProperties();
    String nature = properties.getNature();
    if (nature != null && !known(nature))
      throw new IllegalArgumentException("raid " + raid.id() + ": la naturaleza " + nature + " no existe");
    /* Alpha/shiny of the boss go on the boss properties only (getBossProperties is a copy of the reward ones); false leaves what Raid Dens does. */
    MARKS.put(boss.getId(), raid.marks());
    applyMarks(boss, raid.id(), raid.marks());
    String species = properties.getSpecies();
    ResourceLocation id = species.indexOf(':') >= 0 ? ResourceLocation.tryParse(species) : ResourceLocation.fromNamespaceAndPath("cobblemon", species);
    if (id == null || PokemonSpecies.INSTANCE.getByIdentifier(id) == null)
      throw new IllegalArgumentException("raid " + raid.id() + ": la especie " + species + " no existe en Cobblemon");
    return boss;
  }

  /**
   * RaidInstance finds its boss again by id in the Raid Dens registry, which only knows the datapack bosses on disk.
   * The weekly boss is put straight into the registry cache (there is no public call for one boss); the runtime checks
   * it every second because the cache lets idle entries expire. Without this Raid Dens throws when the raid starts.
   */
  @SuppressWarnings("unchecked")
  static void ensureRegistered(RaidBoss boss) throws ReflectiveOperationException {
    RaidRegistry registry = CustomRaidRegistries.RAID_REGISTRY;
    if (registry.cacheHas(boss.getId())) return;
    var field = RaidRegistry.class.getDeclaredField("cache");
    field.setAccessible(true);
    var cache = (RegistryCache<ResourceLocation, RaidBoss>) field.get(registry);
    cache.putIfCurrent(boss.getId(), boss, cache.currentEpoch());
  }

  private static boolean known(String nature) {
    String text = nature.toLowerCase(java.util.Locale.ROOT);
    var id = text.indexOf(':') >= 0 ? ResourceLocation.tryParse(text) : ResourceLocation.fromNamespaceAndPath("cobblemon", text);
    return id != null && com.cobblemon.mod.common.api.pokemon.Natures.getNature(id) != null;
  }

  static boolean isWeekly(RaidBoss boss) { return isWeeklyId(boss == null ? null : boss.getId()); }

  static boolean isWeeklyId(ResourceLocation id) {
    return id != null && NAMESPACE.equals(id.getNamespace()) && id.getPath().startsWith(PATH_PREFIX);
  }

  /** The id of the weekly raid inside a boss id: weekly/semana-a-w12 gives semana-a. */
  static String raidIdOf(ResourceLocation id) {
    return id.getPath().substring(PATH_PREFIX.length()).replaceFirst("-w\\d+$", "");
  }
}
