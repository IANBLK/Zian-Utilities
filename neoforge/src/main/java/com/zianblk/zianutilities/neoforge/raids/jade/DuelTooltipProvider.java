package com.zianblk.zianutilities.neoforge.raids.jade;

import com.zianblk.zianutilities.neoforge.Tr;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

/** Client side: two red lines for a duel raid, one plain line for a normal one. Nothing when the crystal has no boss yet. */
final class DuelTooltipProvider implements IBlockComponentProvider {
  @Override
  public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
    var data = accessor.getServerData();
    if (!data.getBoolean(DuelDataProvider.KEY_HAS_BOSS)) return;
    if (data.getBoolean(DuelDataProvider.KEY_DUEL)) {
      tooltip.add(Tr.c("zianutilities.raids.jade.duel", "⚔ Raid PvP (duelo)").withStyle(ChatFormatting.RED));
      tooltip.add(Tr.c("zianutilities.raids.jade.duel_sub", "Combate cuerpo a cuerpo contra el Pokémon").withStyle(ChatFormatting.RED));
    } else {
      tooltip.add(Tr.c("zianutilities.raids.jade.normal", "Raid normal (combate Pokémon)").withStyle(ChatFormatting.GRAY));
    }
  }

  @Override
  public ResourceLocation getUid() { return DuelDataProvider.UID; }
}
