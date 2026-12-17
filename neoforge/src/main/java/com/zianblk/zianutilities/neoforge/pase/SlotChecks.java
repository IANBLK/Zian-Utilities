package com.zianblk.zianutilities.neoforge.pase;

import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import com.zianblk.zianutilities.core.pase.PaseReward;
import com.zianblk.zianutilities.core.tragaperras.SlotConfig;
import com.zianblk.zianutilities.core.tragaperras.SlotPrice;
import com.zianblk.zianutilities.core.tragaperras.SlotPrize;
import com.zianblk.zianutilities.core.tragaperras.SlotProfile;
import com.zianblk.zianutilities.core.tragaperras.SlotRules;
import com.zianblk.zianutilities.neoforge.LocalizedException;
import com.zianblk.zianutilities.neoforge.economy.AvecoinsContractProbe;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

/** The checks of the slot machines that need the game: items, currencies and species must exist, and a Pokémon prize must be giveable (same filter as the pass). */
public final class SlotChecks {
  private static final String P = SlotRules.P;

  private SlotChecks() {}

  /** The pass reward a prize row becomes (the delivery is the pass's own); null for "no prize". */
  public static PaseReward reward(SlotPrize p) {
    return switch (p.kind()) {
      case NONE -> null;
      case ITEM -> PaseReward.item(p.item(), p.count(), null);
      case AVECOINS -> PaseReward.coins(p.currency(), p.amount());
      case POKEMON -> PaseReward.pokemon(new PaseReward.PokemonSpec(p.species(), List.of(), PaseReward.Legendary.ANY, p.level(), -1, 0, false, p.shiny(), false, false));
    };
  }

  private static boolean itemExists(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    return key != null && BuiltInRegistries.ITEM.containsKey(key) && BuiltInRegistries.ITEM.get(key) != Items.AIR;
  }

  /** The AveCoins currencies, or null when AveCoins is missing or incompatible (then only the syntax of the id is checked). */
  private static Set<String> currencies() {
    var probe = AvecoinsContractProbe.inspect();
    return probe.compatible() && !probe.currencies().isEmpty() ? Set.copyOf(probe.currencies()) : null;
  }

  /**
   * Problems that need the game. {@code generation} adds the generation filter of the Pokémon (the editor asks for it; the file at load does not,
   * because the filter can change while the server runs and the delivery then simply waits).
   */
  public static List<Problem> problems(SlotConfig c, boolean generation) {
    List<Problem> out = new ArrayList<>();
    Set<String> currencies = currencies();
    for (SlotProfile p : c.profiles()) out.addAll(problems(p, currencies, generation));
    return out;
  }

  public static List<Problem> problems(SlotProfile p, boolean generation) { return problems(p, currencies(), generation); }

  private static List<Problem> problems(SlotProfile p, Set<String> currencies, boolean generation) {
    List<Problem> out = new ArrayList<>();
    SlotPrice price = p.price();
    if (price != null && SlotRules.priceProblem(price, p.id()) == null) {
      if (price.kind() == SlotPrice.Kind.ITEM && !itemExists(price.item()))
        out.add(new Problem(-1, P + "unknown_item", "Perfil «%s»: el objeto «%s» no existe en este servidor", List.of(p.id(), price.item())));
      if (price.kind() == SlotPrice.Kind.AVECOINS && currencies != null && !currencies.contains(price.currency()))
        out.add(new Problem(-1, P + "unknown_currency", "Perfil «%s»: AveCoins no tiene la moneda «%s»", List.of(p.id(), price.currency())));
    }
    for (int i = 0; i < p.prizes().size(); i++) {
      SlotPrize z = p.prizes().get(i);
      if (SlotRules.prizeProblem(z, p.id(), i) != null) continue;
      switch (z.kind()) {
        case ITEM -> {
          if (!itemExists(z.item())) out.add(new Problem(i, P + "unknown_item_row", "Perfil «%s», fila %s: el objeto «%s» no existe en este servidor", List.of(p.id(), i + 1, z.item())));
        }
        case AVECOINS -> {
          if (currencies != null && !currencies.contains(z.currency()))
            out.add(new Problem(i, P + "unknown_currency_row", "Perfil «%s», fila %s: AveCoins no tiene la moneda «%s»", List.of(p.id(), i + 1, z.currency())));
        }
        case POKEMON -> {
          if (PaseDelivery.species(z.species()) == null) out.add(new Problem(i, P + "unknown_species", "Perfil «%s», fila %s: la especie «%s» no existe", List.of(p.id(), i + 1, z.species())));
          else if (generation && PaseDelivery.speciesProblem(reward(z)) instanceof LocalizedException.Info info)
            out.add(new Problem(i, P + "species_generation", "Perfil «%s», fila %s: «%s» es de una generación cerrada en este servidor", List.of(p.id(), i + 1, z.species())));
        }
        default -> { }
      }
    }
    return out;
  }

  /** True when every Pokémon prize of the profile can be given now (species exist and the generation filter lets them through). */
  static boolean pokemonGiveable(SlotProfile p) {
    for (SlotPrize z : p.prizes())
      if (z.kind() == SlotPrize.Kind.POKEMON && (PaseDelivery.species(z.species()) == null || PaseDelivery.speciesProblem(reward(z)) != null)) return false;
    return true;
  }
}
