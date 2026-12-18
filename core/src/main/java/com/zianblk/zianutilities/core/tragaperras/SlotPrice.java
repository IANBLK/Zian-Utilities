package com.zianblk.zianutilities.core.tragaperras;

/** What one spin costs: {@code amount} units of an AveCoins {@code currency}, or of an {@code item} id. Never free: {@link SlotRules#priceProblem}. */
public record SlotPrice(Kind kind, String currency, String item, int amount) {
  public enum Kind { AVECOINS, ITEM }

  public static final int MAX_AMOUNT = 100_000;

  public SlotPrice {
    currency = currency == null ? "" : currency;
    item = item == null ? "" : item;
  }

  public static SlotPrice avecoins(String currency, int amount) { return new SlotPrice(Kind.AVECOINS, currency, "", amount); }

  public static SlotPrice item(String item, int amount) { return new SlotPrice(Kind.ITEM, "", item, amount); }
}
