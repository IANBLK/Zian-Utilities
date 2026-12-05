package com.zianblk.zianutilities.core.pase;

import java.util.List;

/** One reward as the admin wrote it. Plain data: the Minecraft side turns it into a real item, coins, Pokemon or command. */
public record PaseReward(Kind kind, String item, int count, String components, String currency, long amount, String command, PokemonSpec pokemon, String id, long addedAt,
    List<LootTable.Entry> table) {
  /** RANDOM is a level entry that draws one of {@code table} when the prize is planned (never inside a table or the extra loot). Only add at the end. */
  public enum Kind { ITEM, COINS, POKEMON, COMMAND, RANDOM }

  /** The most options a random prize may have. */
  public static final int MAX_TABLE = 8;

  /** Filter of a random species: any, only legendary ones, or none of them. */
  public enum Legendary { ANY, ONLY, NONE }

  /**
   * A Pokemon reward. {@code species} null means a random one taken from {@code pool} (every species when empty) after the
   * {@code legendary} filter. {@code ivs} is -1 (random) or 0-31 for all six stats; {@code minPerfectIvs} makes that many stats 31;
   * otherwise each stat is a random value from {@code ivMin} to {@code ivMax} (0 and 31 = any).
   * The generation filter and the level cap apply unless the entry says otherwise.
   */
  public record PokemonSpec(String species, List<String> pool, Legendary legendary, int level, int ivs, int minPerfectIvs, boolean alpha, boolean shiny,
      boolean ignoreGeneration, boolean ignoreLevelCap, int ivMin, int ivMax) {
    /** Without an IV range (0-31): how every reward written before the range existed reads. */
    public PokemonSpec(String species, List<String> pool, Legendary legendary, int level, int ivs, int minPerfectIvs, boolean alpha, boolean shiny, boolean ignoreGeneration,
        boolean ignoreLevelCap) {
      this(species, pool, legendary, level, ivs, minPerfectIvs, alpha, shiny, ignoreGeneration, ignoreLevelCap, 0, 31);
    }

    public boolean hasIvRange() { return ivMin > 0 || ivMax < 31; }

    public PokemonSpec {
      if (species != null && species.isBlank()) throw PaseDataException.missing("species");
      pool = List.copyOf(pool);
      if (level < 1 || level > 100) throw PaseDataException.range("level", 1, 100);
      if (ivs < -1 || ivs > 31) throw PaseDataException.range("ivs", 0, 31);
      if (minPerfectIvs < 0 || minPerfectIvs > 6) throw PaseDataException.range("min_perfect_ivs", 0, 6);
      if (ivs >= 0 && minPerfectIvs > 0) throw PaseDataException.conflict("ivs", "min_perfect_ivs");
      if (ivMin < 0 || ivMin > 31) throw PaseDataException.range("iv_min", 0, 31);
      if (ivMax < 0 || ivMax > 31) throw PaseDataException.range("iv_max", 0, 31);
      if (ivMin > ivMax) throw PaseDataException.conflict("iv_min", "iv_max");
      if (ivs >= 0 && (ivMin > 0 || ivMax < 31)) throw PaseDataException.conflict("ivs", "iv_min");
      if (minPerfectIvs > 0 && ivMax < 31) throw PaseDataException.conflict("min_perfect_ivs", "iv_max");
    }
  }

  /** Without a table: every reward that is not a random prize. */
  public PaseReward(Kind kind, String item, int count, String components, String currency, long amount, String command, PokemonSpec pokemon, String id, long addedAt) {
    this(kind, item, count, components, currency, amount, command, pokemon, id, addedAt, List.of());
  }

  /** The first eight fields and no {@code addedAt}: how every reward written before the editor existed reads. */
  public PaseReward(Kind kind, String item, int count, String components, String currency, long amount, String command, PokemonSpec pokemon, String id) {
    this(kind, item, count, components, currency, amount, command, pokemon, id, 0);
  }

  public PaseReward {
    if (addedAt < 0) throw PaseDataException.range("addedAt", 0, Long.MAX_VALUE);
    table = table == null ? List.of() : List.copyOf(table);
    switch (kind) {
      case RANDOM -> {
        if (table.isEmpty() || table.size() > MAX_TABLE) throw PaseDataException.range("table", 1, MAX_TABLE);
        for (LootTable.Entry e : table) if (e.reward().kind() == Kind.RANDOM) throw PaseDataException.conflict("table", "random");
      }
      case ITEM -> {
        if (item == null || item.isBlank()) throw PaseDataException.missing("id");
        if (count < 1 || count > 6400) throw PaseDataException.range("count", 1, 6400);
      }
      case COINS -> {
        if (currency == null || currency.isBlank()) throw PaseDataException.missing("currency");
        if (amount < 1 || amount > 1_000_000) throw PaseDataException.range("amount", 1, 1_000_000);
      }
      case COMMAND -> {
        if (command == null || command.isBlank() || command.length() > 256 || command.indexOf('\n') >= 0) throw PaseDataException.range("command", 1, 256);
      }
      case POKEMON -> {
        if (pokemon == null) throw PaseDataException.missing("pokemon");
      }
    }
  }

  /** The id this reward has inside its level and track (null for loot-table entries); it is what makes the prize id stable. */
  public PaseReward withId(String newId) { return new PaseReward(kind, item, count, components, currency, amount, command, pokemon, newId, addedAt, table); }

  /** When the editor added it (epoch ms); 0 = it was always there. A reward added later is not given for levels reached before that moment. */
  public PaseReward withAddedAt(long millis) { return new PaseReward(kind, item, count, components, currency, amount, command, pokemon, id, millis, table); }

  public static PaseReward item(String id, int count, String components) { return new PaseReward(Kind.ITEM, id, count, components, null, 0, null, null, null); }

  public static PaseReward coins(String currency, long amount) { return new PaseReward(Kind.COINS, null, 0, null, currency, amount, null, null, null); }

  public static PaseReward command(String command) { return new PaseReward(Kind.COMMAND, null, 0, null, null, 0, command, null, null); }

  /** A level entry that draws one of {@code table} (by weight) when it is planned for a player. */
  public static PaseReward random(List<LootTable.Entry> table) { return new PaseReward(Kind.RANDOM, null, 0, null, null, 0, null, null, null, 0, table); }

  public static PaseReward pokemon(PokemonSpec spec) { return new PaseReward(Kind.POKEMON, null, 0, null, null, 0, null, spec, null); }
}
