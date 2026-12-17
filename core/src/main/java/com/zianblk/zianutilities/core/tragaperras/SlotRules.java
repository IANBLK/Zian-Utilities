package com.zianblk.zianutilities.core.tragaperras;

import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import java.util.List;
import java.util.regex.Pattern;

/** Pure checks shared by the config validation, the editor and the spin. */
public final class SlotRules {
  public static final String P = "zianutilities.tragaperras.err.";
  public static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
  private static final Pattern RESOURCE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

  private SlotRules() {}

  /** Why a spin cannot even start on a machine with this profile; OK when it can. A machine without a valid price never spins. */
  public enum Block { OK, NO_PROFILE, BAD_PRICE, NO_PRIZES, NO_ECONOMY }

  public static Block spinBlock(SlotProfile profile, boolean economyAvailable) {
    if (profile == null) return Block.NO_PROFILE;
    if (priceProblem(profile.price(), profile.id()) != null) return Block.BAD_PRICE;
    if (profile.prizes().isEmpty() || profile.totalWeight() <= 0) return Block.NO_PRIZES;
    if (profile.price().kind() == SlotPrice.Kind.AVECOINS && !economyAvailable) return Block.NO_ECONOMY;
    return Block.OK;
  }

  public static boolean validResource(String id) { return id != null && id.length() <= 128 && RESOURCE.matcher(id).matches(); }

  /** Null when the price is a real one: AveCoins with a currency id, or an item id, and an amount from 1. */
  public static Problem priceProblem(SlotPrice price, String profile) {
    if (price == null) return new Problem(-1, P + "price_missing", "Perfil «%s»: falta el precio", List.of(profile));
    if (price.amount() < 1 || price.amount() > SlotPrice.MAX_AMOUNT)
      return new Problem(-1, P + "price_amount", "Perfil «%s»: el precio debe estar entre 1 y %s", List.of(profile, SlotPrice.MAX_AMOUNT));
    if (price.kind() == SlotPrice.Kind.AVECOINS && !validResource(price.currency()))
      return new Problem(-1, P + "price_currency", "Perfil «%s»: la moneda «%s» no vale (escribe un id como avecoins:goldcoin)", List.of(profile, price.currency()));
    if (price.kind() == SlotPrice.Kind.ITEM && !validResource(price.item()))
      return new Problem(-1, P + "price_item", "Perfil «%s»: el objeto del precio «%s» no vale (escribe un id como minecraft:emerald)", List.of(profile, price.item()));
    return null;
  }

  /** Null when the row can be given. Existence of items, species and currencies is checked on the game side. */
  public static Problem prizeProblem(SlotPrize p, String profile, int row) {
    int shown = row + 1;
    if (p.weight() < 1 || p.weight() > SlotPrize.MAX_WEIGHT)
      return new Problem(row, P + "weight", "Perfil «%s», fila %s: el peso debe estar entre 1 y %s", List.of(profile, shown, SlotPrize.MAX_WEIGHT));
    if (p.kind() == SlotPrize.Kind.NONE) return null;
    if (p.symbol() == null) return new Problem(row, P + "symbol", "Perfil «%s», fila %s: falta el símbolo", List.of(profile, shown));
    switch (p.kind()) {
      case ITEM -> {
        if (!validResource(p.item())) return new Problem(row, P + "prize_item", "Perfil «%s», fila %s: el objeto «%s» no vale", List.of(profile, shown, p.item()));
        if (p.count() < 1 || p.count() > SlotPrize.MAX_COUNT)
          return new Problem(row, P + "prize_count", "Perfil «%s», fila %s: la cantidad debe estar entre 1 y %s", List.of(profile, shown, SlotPrize.MAX_COUNT));
      }
      case AVECOINS -> {
        if (!validResource(p.currency())) return new Problem(row, P + "prize_currency", "Perfil «%s», fila %s: la moneda «%s» no vale", List.of(profile, shown, p.currency()));
        if (p.amount() < 1 || p.amount() > SlotPrize.MAX_COINS)
          return new Problem(row, P + "prize_amount", "Perfil «%s», fila %s: la cantidad debe estar entre 1 y %s", List.of(profile, shown, SlotPrize.MAX_COINS));
      }
      case POKEMON -> {
        if (p.species().isBlank() || p.species().length() > 64) return new Problem(row, P + "prize_species", "Perfil «%s», fila %s: falta la especie", List.of(profile, shown));
        if (p.level() < 1 || p.level() > 100) return new Problem(row, P + "prize_level", "Perfil «%s», fila %s: el nivel debe estar entre 1 y 100", List.of(profile, shown));
      }
      default -> { }
    }
    return null;
  }

  /** Every problem of a profile (price, wait, name, table). Empty = it can be saved. */
  public static List<Problem> profileProblems(SlotProfile p) {
    java.util.ArrayList<Problem> out = new java.util.ArrayList<>();
    if (p.id() == null || !ID.matcher(p.id()).matches()) out.add(new Problem(-1, P + "id", "El id de perfil «%s» no vale: usa de 1 a 32 caracteres a-z, 0-9, _ o -", List.of(String.valueOf(p.id()))));
    String id = String.valueOf(p.id());
    if (p.name() == null || p.name().isBlank() || p.name().length() > 32) out.add(new Problem(-1, P + "name", "El nombre del perfil «%s» debe tener de 1 a 32 caracteres", List.of(id)));
    Problem price = priceProblem(p.price(), id);
    if (price != null) out.add(price);
    if (p.cooldownTicks() < SlotProfile.MIN_COOLDOWN || p.cooldownTicks() > SlotProfile.MAX_COOLDOWN)
      out.add(new Problem(-1, P + "cooldown", "Perfil «%s»: la espera debe estar entre %s y %s ticks", List.of(id, SlotProfile.MIN_COOLDOWN, SlotProfile.MAX_COOLDOWN)));
    if (p.prizes().isEmpty() || p.prizes().size() > SlotConfig.MAX_PRIZES)
      out.add(new Problem(-1, P + "prize_count_list", "Perfil «%s»: debe tener de 1 a %s filas de premios", List.of(id, SlotConfig.MAX_PRIZES)));
    boolean any = false, loses = false;
    for (int i = 0; i < p.prizes().size(); i++) {
      Problem bad = prizeProblem(p.prizes().get(i), id, i);
      if (bad != null) out.add(bad);
      any |= p.prizes().get(i).wins();
      loses |= !p.prizes().get(i).wins() && p.prizes().get(i).weight() > 0;
    }
    /* A machine marked "always wins" has no "no prize" row; any other must be able to lose. */
    if (p.alwaysWins() && p.prizes().stream().anyMatch(z -> !z.wins()))
      out.add(new Problem(-1, P + "always_wins_none", "Perfil «%s»: está en «Siempre premia», así que no puede tener filas «Sin premio»: quítalas o cambia el modo a «Puede perder»", List.of(id)));
    if (!p.alwaysWins() && !loses)
      out.add(new Problem(-1, P + "no_loss_row_mode", "Perfil «%s»: añade una fila «Sin premio» con peso mayor que 0, o cambia el modo a «Siempre premia» si cada tirada debe dar premio", List.of(id)));
    if (!any) out.add(new Problem(-1, P + "no_real_prize", "Perfil «%s»: necesita al menos un premio real además de «sin premio»", List.of(id)));
    return out;
  }
}
