package com.zianblk.zianutilities.core.pase;

import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import java.util.List;
import java.util.Set;

/** The rules of the editor that need no Minecraft: AveCoins currencies and commands (whitelist and OP level 4). */
public final class RewardChecks {
  /** The only currencies a coin reward may name (tickets are normal items). */
  public static final List<String> COINS = List.of("avecoins:coppercoin", "avecoins:ironcoin", "avecoins:goldcoin", "avecoins:diamondcoin", "avecoins:netheritecoin");
  public static final String ERR_ITEM = "zianutilities.editor.err.item", ES_ITEM = "El ítem «%s» no existe en este servidor (¿se quitó un mod?)";
  public static final String ERR_COIN = "zianutilities.editor.err.coin", ERR_OP4 = "zianutilities.editor.err.command_op4", ERR_LIST = "zianutilities.editor.err.command_list";
  public static final String ES_COIN = "La moneda «%s» no está en la lista de AveCoins", ES_OP4 = "El comando «%s» exige OP de nivel 4",
      ES_LIST = "El comando «%s» no está en la lista blanca (un OP de nivel 4 puede añadirlo en «Comandos permitidos»)";

  public static final String ERR_RANDOM_EMPTY = "zianutilities.editor.err.random_empty", ES_RANDOM_EMPTY = "El premio aleatorio no tiene ninguna opción activa";

  private RewardChecks() {}

  /**
   * The problem of a coin or command reward, or null (items and Pokemon are checked by the server, which has the registries).
   * A command that was already in the saved file ({@code existing}) does not need OP 4 again: the editor did not create it.
   */
  public static Problem check(PaseReward r, boolean op4, Set<String> whitelist, Set<String> existing) {
    switch (r.kind()) {
      case COINS -> {
        if (!COINS.contains(r.currency())) return new Problem(-1, ERR_COIN, ES_COIN, List.of(r.currency()));
      }
      case COMMAND -> {
        if (!whitelist.contains(r.command())) return new Problem(-1, ERR_LIST, ES_LIST, List.of(r.command()));
        if (!op4 && !existing.contains(r.command())) return new Problem(-1, ERR_OP4, ES_OP4, List.of(r.command()));
      }
      case RANDOM -> {
        if (r.table().stream().noneMatch(LootTable.Entry::enabled)) return new Problem(-1, ERR_RANDOM_EMPTY, ES_RANDOM_EMPTY, List.of());
        /* Every option is checked as if it were a reward of its own: a command inside needs the whitelist and OP level 4 too. */
        for (var e : r.table()) {
          Problem inner = check(e.reward(), op4, whitelist, existing);
          if (inner != null) return inner;
        }
      }
      default -> {}
    }
    return null;
  }

  /** A row being added: it never gets the exception for commands already in the file (it would let an OP 2 duplicate one). */
  public static Problem checkForAdd(PaseReward r, boolean op4, Set<String> whitelist) { return check(r, op4, whitelist, Set.of()); }

  /** Every translatable text of the editor model, so a test can compare them with the language files. */
  public static final List<String[]> TEXTS = List.of(
      new String[] {com.zianblk.zianutilities.core.config.WeightedList.ERR_WEIGHT, com.zianblk.zianutilities.core.config.WeightedList.ES_WEIGHT},
      new String[] {com.zianblk.zianutilities.core.config.WeightedList.ERR_RANGE, com.zianblk.zianutilities.core.config.WeightedList.ES_RANGE},
      new String[] {ERR_ITEM, ES_ITEM}, new String[] {ERR_COIN, ES_COIN}, new String[] {ERR_OP4, ES_OP4}, new String[] {ERR_LIST, ES_LIST}, new String[] {ERR_RANDOM_EMPTY, ES_RANDOM_EMPTY});
}
