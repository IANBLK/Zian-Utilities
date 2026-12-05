package com.zianblk.zianutilities.neoforge.pase.client;

import com.zianblk.zianutilities.core.pase.PaseScreenModel.Kind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The icon of a reward on the pass screen, the editor and the roulette: the real item when there is one, a letter when there is not. */
final class RewardIcons {
  private RewardIcons() {}

  /** The item with this id if some mod registered it, else empty. */
  static ItemStack item(String id) {
    ResourceLocation key = ResourceLocation.tryParse(id);
    if (key == null) return ItemStack.EMPTY;
    Item item = BuiltInRegistries.ITEM.getOptional(key).orElse(Items.AIR);
    return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
  }

  /** The AveCoins coin of that currency id (avecoins:goldcoin...); empty when AveCoins is not installed, so the caller draws the "$". */
  static ItemStack coin(String currency) { return item(currency); }

  /** A Cobblemon Poke Ball, empty without Cobblemon (the caller draws the "P"). */
  static ItemStack pokemon() { return item("cobblemon:poke_ball"); }

  /** The command block of a command reward (the editor and the journal only: the player's screen never reveals a command). */
  static ItemStack command() { return new ItemStack(Items.COMMAND_BLOCK); }

  /** The chest of a random prize ("what will it be?"). */
  static ItemStack random() { return new ItemStack(Items.ENDER_CHEST); }

  /** The stack of a reward as the player's screen knows it, or empty when only {@link #glyph} can be drawn. */
  static ItemStack of(Kind kind, String text) {
    return switch (kind) {
      case ITEM -> item(text);
      case COINS -> coin(text);
      case POKEMON -> pokemon();
      case RANDOM -> random();
      case HIDDEN -> ItemStack.EMPTY;
    };
  }

  /** The text drawn when there is no icon. */
  static String glyph(Kind kind) {
    return switch (kind) {
      case COINS -> "$";
      case POKEMON -> "P";
      default -> "?";
    };
  }
}
