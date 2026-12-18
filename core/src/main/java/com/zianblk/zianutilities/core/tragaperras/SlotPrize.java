package com.zianblk.zianutilities.core.tragaperras;

/**
 * One row of a prize table. NONE is the "no prize" row: it has a weight like the rest and shows mixed reels. {@code symbol} is what the three
 * reels show when the row wins (null for NONE). Only the fields of the kind are used.
 */
public record SlotPrize(Kind kind, int weight, SlotSymbol symbol, String item, int count, String currency, long amount, String species, int level, boolean shiny) {
  public enum Kind { NONE, ITEM, AVECOINS, POKEMON }

  public static final int MAX_WEIGHT = 1_000_000;
  public static final int MAX_COUNT = 6400;
  public static final long MAX_COINS = 1_000_000;

  public SlotPrize {
    item = item == null ? "" : item;
    currency = currency == null ? "" : currency;
    species = species == null ? "" : species;
  }

  public static SlotPrize none(int weight) { return new SlotPrize(Kind.NONE, weight, null, "", 0, "", 0, "", 0, false); }

  public static SlotPrize item(int weight, SlotSymbol symbol, String item, int count) { return new SlotPrize(Kind.ITEM, weight, symbol, item, count, "", 0, "", 0, false); }

  public static SlotPrize coins(int weight, SlotSymbol symbol, String currency, long amount) { return new SlotPrize(Kind.AVECOINS, weight, symbol, "", 0, currency, amount, "", 0, false); }

  public static SlotPrize pokemon(int weight, SlotSymbol symbol, String species, int level, boolean shiny) { return new SlotPrize(Kind.POKEMON, weight, symbol, "", 0, "", 0, species, level, shiny); }

  public boolean wins() { return kind != Kind.NONE; }

  public SlotPrize withWeight(int w) { return new SlotPrize(kind, w, symbol, item, count, currency, amount, species, level, shiny); }
}
