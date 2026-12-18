package com.zianblk.zianutilities.neoforge.tragaperras.client;

import com.zianblk.zianutilities.core.tragaperras.SlotSymbol;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotNetwork;
import java.text.NumberFormat;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Names and pictures shared by the two slot machine screens (client only). */
final class SlotText {
  private SlotText() {}

  /** Numbers with thousands separator, in the language of the reader. */
  static String fmt(long n) { return NumberFormat.getIntegerInstance(Locale.getDefault()).format(n); }

  /** One vanilla item stands for each symbol; the seven is drawn as text. */
  static ItemStack symbolItem(int ordinal) {
    return switch (SlotSymbol.values()[Math.floorMod(ordinal, SlotSymbol.values().length)]) {
      case CAMPANA -> new ItemStack(Items.BELL);
      case CEREZA -> new ItemStack(Items.SWEET_BERRIES);
      case DIAMANTE -> new ItemStack(Items.DIAMOND);
      case BARRA -> new ItemStack(Items.GOLD_INGOT);
      case ESTRELLA -> new ItemStack(Items.NETHER_STAR);
      default -> ItemStack.EMPTY;
    };
  }

  static Component itemName(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    if (key != null && BuiltInRegistries.ITEM.containsKey(key)) {
      Item item = BuiltInRegistries.ITEM.get(key);
      if (item != Items.AIR) return item.getDescription();
    }
    return Component.literal(id);
  }

  static Component species(String id) {
    ResourceLocation key = id.indexOf(':') >= 0 ? ResourceLocation.tryParse(id) : ResourceLocation.tryBuild("cobblemon", id);
    if (key == null) return Component.literal(id);
    String path = key.getPath();
    return Component.translatableWithFallback("cobblemon.species." + path + ".name", path.isEmpty() ? id : Character.toUpperCase(path.charAt(0)) + path.substring(1));
  }

  /** What a prize is, for the player. Null for "no prize". */
  static Component prize(SlotNetwork.PrizeView p) {
    return switch (p.kind()) {
      case 1 -> Tr.c("zianutilities.tragaperras.gui.prize_item", "%s × %s", fmt(p.amount()), itemName(p.id()));
      case 2 -> Tr.c("zianutilities.tragaperras.gui.prize_coins", "%s × %s", fmt(p.amount()), itemName(p.id()));
      case 3 -> p.shiny() ? Tr.c("zianutilities.tragaperras.gui.prize_shiny", "%s variocolor (nivel %s)", species(p.id()), fmt(p.level()))
          : Tr.c("zianutilities.tragaperras.gui.prize_pokemon", "%s (nivel %s)", species(p.id()), fmt(p.level()));
      default -> null;
    };
  }
}
