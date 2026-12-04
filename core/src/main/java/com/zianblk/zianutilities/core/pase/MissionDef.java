package com.zianblk.zianutilities.core.pase;

import java.util.List;
import java.util.regex.Pattern;

/**
 * One mission of the pool: what to do, on which blocks/items/entities ({@code filter}: ids or #tags, empty = any), how many times,
 * the base XP paid when it is done and its weight in the daily draw. {@code dimension} is where it counts and when it can be drawn
 * (empty = the overworld). {@code name} empty = the automatic name of type and filter.
 */
public record MissionDef(String id, MissionType type, List<String> filter, int target, int xp, int weight, String dimension, String name) {
  public static final int MAX_WEIGHT = 100_000;
  public static final String OVERWORLD = "minecraft:overworld";
  private static final Pattern DIMENSION = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");
  private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.-]{1,48}");
  /** A resource id or a #tag; the registry check (does it exist) is the module's, this one needs no Minecraft. */
  private static final Pattern ENTRY = Pattern.compile("#?([a-z0-9_.-]+:)?[a-z0-9_./-]+");

  public MissionDef {
    if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("id de misión no válido: " + id);
    if (type == null) throw new IllegalArgumentException("tipo de misión desconocido");
    if (target < 1 || xp < 0) throw new IllegalArgumentException("target >= 1 y xp >= 0");
    if (weight < 0 || weight > MAX_WEIGHT) throw new IllegalArgumentException("weight entre 0 y " + MAX_WEIGHT);
    filter = List.copyOf(filter);
    if (!filter.isEmpty() && !type.takesFilter()) throw new IllegalArgumentException("el tipo " + type + " no admite filter");
    if (filter.size() > 16) throw new IllegalArgumentException("filter con demasiadas entradas");
    for (String f : filter) if (f == null || f.length() > 100 || !ENTRY.matcher(f).matches()) throw new IllegalArgumentException("filtro no válido: " + f);
    dimension = dimensionId(dimension);
    name = name == null ? "" : name;
    if (name.length() > 64) throw new IllegalArgumentException("name demasiado largo");
  }

  /** The canonical id of a dimension ("" = overworld, no namespace = minecraft). An unknown dimension is fine (a mod may add it); a malformed id is not. */
  public static String dimensionId(String dimension) {
    if (dimension == null || dimension.isBlank()) return OVERWORLD;
    if (dimension.length() > 100 || !DIMENSION.matcher(dimension).matches()) throw new IllegalArgumentException("dimensión no válida: " + dimension);
    return dimension.indexOf(':') < 0 ? "minecraft:" + dimension : dimension;
  }

  public static MissionDef of(String id, MissionType type, int target, int xp, int weight, String... filter) {
    return new MissionDef(id, type, List.of(filter), target, xp, weight, OVERWORLD, "");
  }

  public MissionDef withWeight(int w) { return new MissionDef(id, type, filter, target, xp, w, dimension, name); }

  public static MissionDef inDim(String dimension, String id, MissionType type, int target, int xp, int weight, String... filter) {
    return new MissionDef(id, type, List.of(filter), target, xp, weight, dimension, "");
  }
}
