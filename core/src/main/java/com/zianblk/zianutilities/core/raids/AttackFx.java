package com.zianblk.zianutilities.core.raids;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What the boss of a duel shows when it attacks (pure rules, no Minecraft): which Cobblemon animations to ask for, which particle goes with the
 * Pokémon's main type, and how many particles one attack may send. The names are the ones the Cobblemon 1.8.4 posers really define
 * (cry 605 of 759, recoil 214, faint 149, physical 115, status 105, special 103); most species lack physical and special, so every request is an ordered
 * chain and the client plays the first one its model has (PosableState.addFirstAnimation), nothing at all when none matches.
 */
public final class AttackFx {
  public enum Kind { MELEE, AREA }

  /** The most particles one attack (ring, burst) may send; each is sent only to players closer than {@link #RANGE} blocks. */
  public static final int PARTICLES_PER_ATTACK = 180;
  /** Kept for the burst at the strike, so a long warning never uses it up. */
  public static final int BURST = 24;
  public static final double RANGE = 48;
  public static final String DEFAULT_PARTICLE = "minecraft:crit";

  private static final Map<String, String> PARTICLES = Map.ofEntries(
      Map.entry("fire", "minecraft:flame"), Map.entry("water", "minecraft:splash"), Map.entry("electric", "minecraft:electric_spark"),
      Map.entry("grass", "minecraft:composter"), Map.entry("ice", "minecraft:snowflake"), Map.entry("poison", "minecraft:witch"),
      Map.entry("ghost", "minecraft:soul_fire_flame"), Map.entry("dark", "minecraft:smoke"), Map.entry("dragon", "minecraft:dragon_breath"),
      Map.entry("flying", "minecraft:cloud"), Map.entry("psychic", "minecraft:end_rod"), Map.entry("normal", "minecraft:poof"));

  private AttackFx() {}

  /** Points of each ring of a warning of this many ticks (one ring every 4 ticks): the budget minus the burst shared among the rings, between 6 (the zone always shows up to the strike) and 24. */
  public static int ringPoints(int telegraphTicks) {
    return Math.max(6, Math.min(24, (PARTICLES_PER_ATTACK - BURST) / (Math.max(0, telegraphTicks) / 4 + 1)));
  }

  /** Odd attacks are melee (the boss lunges at the marked zone), even ones are area attacks (it stays and fires). */
  public static Kind kindOf(int attackNo) { return attackNo % 2 == 1 ? Kind.MELEE : Kind.AREA; }

  /** Animation names in the order to try: the one for the attack first, the other attack animation and a flinch after. */
  public static List<String> animations(Kind kind) {
    return kind == Kind.MELEE ? List.of("physical", "special", "status") : List.of("special", "physical", "status");
  }

  /** The cry: asked at the start of the duel and when the boss drops under half its health. */
  public static List<String> cry() { return List.of("cry"); }

  /** What the client does with a chain: the first name the model has, or empty (the attack still shows by particles and the lunge). */
  public static Optional<String> firstAvailable(List<String> chain, Set<String> modelHas) {
    for (String name : chain) if (modelHas.contains(name)) return Optional.of(name);
    return Optional.empty();
  }

  /** The particle id for a Pokémon type name (any case); a missing or unlisted type gets the default. */
  public static String particleFor(String type) {
    if (type == null) return DEFAULT_PARTICLE;
    return PARTICLES.getOrDefault(type.toLowerCase(Locale.ROOT), DEFAULT_PARTICLE);
  }

  /** The boss crosses half its health on this hit (and had not before). */
  public static boolean crossedHalf(double before, double after) { return before > 0.5 && after <= 0.5; }
}
