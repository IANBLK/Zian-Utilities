package com.zianblk.zianutilities.core.pase;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * Every number the engine uses. Caps are in base XP (before the x2): the day total, and one per source. The x2 of the
 * last days is applied after the caps, and {@code boostCap} bounds the final XP of a boosted day.
 */
public record PaseRules(
    int levels, int xpPerLevel, int dailyCap, int boostCap, int boostFactor, int boostDays,
    int extraLevelXp, int maxExtraLevels, LocalTime resetTime, ZoneId zone, int seasonMonths,
    boolean streakEnabled, Map<String, Integer> sourceCaps, int missionsPerDay, List<MissionDef> missions,
    List<String> unlockedDimensions, Weekly weekly
) {
  /** Missions may bring at most this share of the daily cap. */
  public static final double MISSION_SHARE = 0.35;
  public static final String MISSION = "mission";
  public static final String NETHER = "minecraft:the_nether", END = "minecraft:the_end";
  /** The screen packet carries this many missions at most. */
  public static final int MAX_PER_DAY = 8;

  /**
   * The weekly challenges: a pool of their own (same shape as the daily one), how many are drawn each week, the XP cap of the week
   * (apart from the daily cap and the mission cap) and the day of the week they reset, at the daily reset hour.
   */
  public record Weekly(int perWeek, int weeklyCap, java.time.DayOfWeek resetDay, List<MissionDef> pool) {
    public Weekly {
      if (perWeek < 0 || perWeek > MAX_PER_DAY) throw new IllegalArgumentException("weekly.perWeek entre 0 y " + MAX_PER_DAY);
      if (weeklyCap < 0 || weeklyCap > 10_000_000) throw new IllegalArgumentException("weekly.weeklyCap entre 0 y 10.000.000");
      if (resetDay == null) throw new IllegalArgumentException("weekly.resetDay desconocido");
      pool = List.copyOf(pool);
      var ids = new HashSet<String>();
      for (MissionDef d : pool) if (!ids.add(d.id())) throw new IllegalArgumentException("id de reto semanal repetido: " + d.id());
    }

    public static Weekly defaults() { return new Weekly(3, 3000, java.time.DayOfWeek.MONDAY, defaultWeeklyPool()); }
  }

  /** Same rules with only the overworld open. */
  public PaseRules(int levels, int xpPerLevel, int dailyCap, int boostCap, int boostFactor, int boostDays, int extraLevelXp, int maxExtraLevels,
      LocalTime resetTime, ZoneId zone, int seasonMonths, boolean streakEnabled, Map<String, Integer> sourceCaps, int missionsPerDay, List<MissionDef> missions) {
    this(levels, xpPerLevel, dailyCap, boostCap, boostFactor, boostDays, extraLevelXp, maxExtraLevels, resetTime, zone, seasonMonths, streakEnabled, sourceCaps,
        missionsPerDay, missions, List.of(MissionDef.OVERWORLD));
  }

  public PaseRules(int levels, int xpPerLevel, int dailyCap, int boostCap, int boostFactor, int boostDays, int extraLevelXp, int maxExtraLevels,
      LocalTime resetTime, ZoneId zone, int seasonMonths, boolean streakEnabled, Map<String, Integer> sourceCaps, int missionsPerDay, List<MissionDef> missions,
      List<String> unlockedDimensions) {
    this(levels, xpPerLevel, dailyCap, boostCap, boostFactor, boostDays, extraLevelXp, maxExtraLevels, resetTime, zone, seasonMonths, streakEnabled, sourceCaps,
        missionsPerDay, missions, unlockedDimensions, Weekly.defaults());
  }

  /** The most levels a pass can have: the editor packet carries every level with rewards. */
  public static final int MAX_LEVELS = 10_000;

  public PaseRules {
    if (levels < 1 || xpPerLevel < 1 || dailyCap < 1 || boostFactor < 1 || boostDays < 0 || extraLevelXp < 1 || maxExtraLevels < 0 || seasonMonths < 1)
      throw new IllegalArgumentException("valores fuera de rango");
    if (levels > MAX_LEVELS) throw new IllegalArgumentException("levels no puede pasar de " + MAX_LEVELS + " (el editor y el paquete de la pantalla no admiten más)");
    if (boostCap < dailyCap) throw new IllegalArgumentException("boostCap no puede ser menor que dailyCap");
    if (missionsPerDay < 0 || missionsPerDay > MAX_PER_DAY) throw new IllegalArgumentException("missionsPerDay entre 0 y " + MAX_PER_DAY);
    sourceCaps = Map.copyOf(sourceCaps);
    missions = List.copyOf(missions);
    unlockedDimensions = List.copyOf(unlockedDimensions);
    var ids = new HashSet<String>();
    for (MissionDef d : missions) if (!ids.add(d.id())) throw new IllegalArgumentException("id de misión repetido: " + d.id());
    /* A delivery only carries the id, so a daily and a weekly challenge can never share one. */
    for (MissionDef d : weekly.pool()) if (!ids.add(d.id())) throw new IllegalArgumentException("id repetido entre las misiones diarias y los retos semanales: " + d.id());
  }

  public static PaseRules defaults() {
    return new PaseRules(200, 800, 4000, 8000, 2, 10, 1500, 100, LocalTime.of(4, 0), ZoneId.systemDefault(), 2, false,
        Map.of(MISSION, 1400, "boss", 1600, "raid", 1500, "weeklyRaid", 1500), 4, defaultPool());
  }

  /**
   * The starting pool, for 15 to 30 minutes each. Overworld only and raw materials only (never ingots, blocks or crafted items:
   * other mods could duplicate them). Mining does not count with Silk Touch.
   */
  public static List<MissionDef> defaultPool() {
    MissionType mine = MissionType.BREAK_BLOCKS, give = MissionType.DELIVER_ITEMS;
    return List.of(
        MissionDef.of("mine-iron", mine, 32, 350, 10, "#minecraft:iron_ores"),
        MissionDef.of("mine-gold", mine, 24, 350, 10, "#minecraft:gold_ores"),
        MissionDef.of("mine-copper", mine, 48, 300, 10, "#minecraft:copper_ores"),
        MissionDef.of("mine-coal", mine, 64, 300, 10, "#minecraft:coal_ores"),
        MissionDef.of("mine-redstone", mine, 24, 350, 10, "#minecraft:redstone_ores"),
        MissionDef.of("mine-lapis", mine, 16, 350, 10, "#minecraft:lapis_ores"),
        MissionDef.of("mine-diamond", mine, 6, 400, 8, "#minecraft:diamond_ores"),
        MissionDef.of("mine-emerald", mine, 3, 400, 3, "#minecraft:emerald_ores"),
        MissionDef.of("mine-stone", mine, 256, 300, 10, "minecraft:stone", "minecraft:deepslate"),
        MissionDef.of("give-raw-iron", give, 64, 350, 10, "minecraft:raw_iron"),
        MissionDef.of("give-raw-gold", give, 32, 350, 10, "minecraft:raw_gold"),
        MissionDef.of("give-raw-copper", give, 96, 300, 10, "minecraft:raw_copper"),
        MissionDef.of("give-redstone", give, 128, 350, 10, "minecraft:redstone"),
        MissionDef.of("give-lapis", give, 128, 350, 10, "minecraft:lapis_lazuli"),
        MissionDef.of("give-coal", give, 128, 300, 10, "minecraft:coal"),
        MissionDef.of("give-diamond", give, 8, 400, 8, "minecraft:diamond"),
        MissionDef.of("give-emerald", give, 6, 400, 3, "minecraft:emerald"),
        MissionDef.of("give-amethyst", give, 64, 300, 8, "minecraft:amethyst_shard"),
        MissionDef.of("fish", MissionType.FISH, 32, 350, 10),
        MissionDef.of("kill-hostiles", MissionType.KILL_MOBS, 40, 350, 10),
        MissionDef.of("harvest-crops", MissionType.HARVEST_CROPS, 128, 350, 10),
        MissionDef.of("breed-animals", MissionType.BREED_ANIMALS, 10, 300, 10),
        MissionDef.of("trade", MissionType.TRADE, 8, 400, 10),
        MissionDef.of("explore", MissionType.EXPLORE, 3, 400, 10),
        /* Nether and End: they only come up once the admin opens the dimension. */
        MissionDef.inDim(NETHER, "mine-quartz", mine, 64, 350, 10, "minecraft:nether_quartz_ore"),
        MissionDef.inDim(NETHER, "mine-ancient-debris", mine, 4, 400, 3, "minecraft:ancient_debris"),
        MissionDef.inDim(NETHER, "give-quartz", give, 128, 350, 10, "minecraft:quartz"),
        MissionDef.inDim(NETHER, "give-blaze-rod", give, 16, 400, 8, "minecraft:blaze_rod"),
        MissionDef.inDim(NETHER, "kill-nether", MissionType.KILL_MOBS, 20, 350, 10),
        MissionDef.inDim(NETHER, "explore-nether", MissionType.EXPLORE, 2, 400, 10),
        MissionDef.inDim(END, "give-ender-pearl", give, 32, 350, 10, "minecraft:ender_pearl"),
        MissionDef.inDim(END, "kill-endermen", MissionType.KILL_MOBS, 30, 400, 10, "minecraft:enderman"),
        MissionDef.inDim(END, "explore-end", MissionType.EXPLORE, 2, 400, 10));
  }

  /**
   * The weekly pool, for 1 to 2 hours each and about 1000 XP. Overworld and raw materials only (the Nether and the End ones only come up once the
   * admin opens the dimension). Same antifarm as the daily missions. Ids start with "w-": they never collide with a daily one.
   */
  public static List<MissionDef> defaultWeeklyPool() {
    MissionType mine = MissionType.BREAK_BLOCKS, give = MissionType.DELIVER_ITEMS;
    return List.of(
        MissionDef.of("w-mine-iron", mine, 96, 1000, 10, "#minecraft:iron_ores"),
        MissionDef.of("w-mine-coal", mine, 256, 1000, 10, "#minecraft:coal_ores"),
        MissionDef.of("w-mine-diamond", mine, 24, 1000, 3, "#minecraft:diamond_ores"),
        MissionDef.of("w-give-redstone", give, 256, 1000, 10, "minecraft:redstone"),
        MissionDef.of("w-give-lapis", give, 192, 1000, 10, "minecraft:lapis_lazuli"),
        MissionDef.of("w-fish", MissionType.FISH, 96, 1000, 10),
        MissionDef.of("w-kill-hostiles", MissionType.KILL_MOBS, 150, 1000, 10),
        MissionDef.of("w-breed-animals", MissionType.BREED_ANIMALS, 30, 1000, 10),
        MissionDef.of("w-trade", MissionType.TRADE, 24, 1000, 10),
        MissionDef.of("w-explore", MissionType.EXPLORE, 8, 1000, 10),
        MissionDef.inDim(NETHER, "w-mine-quartz", mine, 192, 1000, 10, "minecraft:nether_quartz_ore"),
        MissionDef.inDim(NETHER, "w-mine-ancient-debris", mine, 12, 1000, 3, "minecraft:ancient_debris"),
        MissionDef.inDim(NETHER, "w-kill-nether", MissionType.KILL_MOBS, 80, 1000, 10),
        MissionDef.inDim(NETHER, "w-explore-nether", MissionType.EXPLORE, 4, 1000, 10),
        MissionDef.inDim(END, "w-kill-endermen", MissionType.KILL_MOBS, 60, 1000, 10, "minecraft:enderman"),
        MissionDef.inDim(END, "w-explore-end", MissionType.EXPLORE, 3, 1000, 10));
  }

  /** Travel missions are in the default config file but switched off (enabled=false): the admin turns them on. Not in the default pool. */
  public static final List<MissionDef> TRAVEL_OFF = List.of(MissionDef.of("travel", MissionType.TRAVEL, 800, 350, 10));
  public static final List<MissionDef> TRAVEL_OFF_WEEKLY = List.of(MissionDef.of("w-travel", MissionType.TRAVEL, 4000, 1000, 10));

  public long totalXp() { return (long) levels * xpPerLevel; }

  /** Cap of a source in base XP; missions are further limited to their share of the daily cap. */
  public int sourceCap(String source) {
    int cap = sourceCaps.getOrDefault(source, dailyCap);
    return MISSION.equals(source) ? Math.min(cap, (int) Math.floor(MISSION_SHARE * dailyCap)) : cap;
  }

  /** The last {@code boostDays} days of the season, when XP is multiplied and the cap rises. */
  public boolean inBoostWindow(Season season, Instant now) {
    return boostDays > 0 && !now.isBefore(season.end().minus(java.time.Duration.ofDays(boostDays))) && now.isBefore(season.end());
  }

  public int dayFinalCap(boolean boost) { return boost ? boostCap : dailyCap; }
}
