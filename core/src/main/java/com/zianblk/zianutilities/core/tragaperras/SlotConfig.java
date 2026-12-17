package com.zianblk.zianutilities.core.tragaperras;

import com.zianblk.zianutilities.core.config.WeightedList.Problem;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The whole file config/zianutilities-tragaperras.json: the list of profiles. */
public record SlotConfig(int formatVersion, List<SlotProfile> profiles) {
  public static final int FORMAT_VERSION = 1;
  public static final int MAX_PROFILES = 16, MAX_PRIZES = 24;
  public static final String DEFAULT_CURRENCY = "avecoins:goldcoin";

  public SlotConfig {
    profiles = List.copyOf(profiles);
  }

  public SlotProfile profile(String id) {
    for (SlotProfile p : profiles) if (p.id().equals(id)) return p;
    return null;
  }

  /** Every problem of the file; the file is only written or used while this is empty. */
  public List<Problem> validate() {
    List<Problem> out = new ArrayList<>();
    if (profiles.isEmpty() || profiles.size() > MAX_PROFILES)
      out.add(new Problem(-1, SlotRules.P + "profiles", "Debe haber de 1 a %s perfiles", List.of(MAX_PROFILES)));
    Set<String> seen = new HashSet<>();
    for (SlotProfile p : profiles) {
      if (!seen.add(p.id())) out.add(new Problem(-1, SlotRules.P + "dup_id", "El perfil «%s» está repetido", List.of(String.valueOf(p.id()))));
      out.addAll(SlotRules.profileProblems(p));
    }
    return out;
  }

  /** First start: one basic profile that costs one gold coin and gives something small now and then. */
  public static SlotConfig defaults() {
    return new SlotConfig(FORMAT_VERSION, List.of(new SlotProfile("basica", "Básica", SlotPrice.avecoins(DEFAULT_CURRENCY, 1), 100, List.of(
        SlotPrize.none(55),
        SlotPrize.item(20, SlotSymbol.CEREZA, "minecraft:iron_ingot", 4),
        SlotPrize.item(10, SlotSymbol.CAMPANA, "minecraft:gold_ingot", 3),
        SlotPrize.coins(8, SlotSymbol.BARRA, DEFAULT_CURRENCY, 3),
        SlotPrize.item(5, SlotSymbol.DIAMANTE, "minecraft:diamond", 1),
        SlotPrize.coins(2, SlotSymbol.SIETE, DEFAULT_CURRENCY, 20)))));
  }
}
