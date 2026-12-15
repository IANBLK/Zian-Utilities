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
    boolean duel;
    if (data.getBoolean(DuelDataProvider.KEY_HAS_BOSS)) duel = data.getBoolean(DuelDataProvider.KEY_DUEL);
    else {
      /* shortcut: without Jade on the server there is no server data; the crystal's tier and the synced duelFromTier decide. A weekly crystal in duel mode below that tier shows as normal; install Jade on the server for the exact answer. */
      var state = accessor.getBlockState();
      if (!state.hasProperty(com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.RAID_TIER) || !state.hasProperty(com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.ACTIVE) || !state.getValue(com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.ACTIVE)) return;
      int from = com.zianblk.zianutilities.neoforge.raids.RaidDuelInfo.clientDuelFromTier;
      int tier = com.zianblk.zianutilities.core.raids.RaidTierPolicy.tierOfOrdinal(state.getValue(com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.RAID_TIER).ordinal());
      duel = from > 0 && com.zianblk.zianutilities.core.raids.RaidTierPolicy.isDuel(tier, from);
    }
    if (duel) {
      tooltip.add(Tr.c("zianutilities.raids.jade.duel", "⚔ Raid PvP (duelo)").withStyle(ChatFormatting.RED));
      tooltip.add(Tr.c("zianutilities.raids.jade.duel_sub", "Combate cuerpo a cuerpo contra el Pokémon").withStyle(ChatFormatting.RED));
    } else {
      tooltip.add(Tr.c("zianutilities.raids.jade.normal", "Raid normal (combate Pokémon)").withStyle(ChatFormatting.GRAY));
    }
    phases(tooltip, accessor);
  }

  /** A Raid Dens adventure: several fights in a row before the crystal's own boss (the block state says so on the client). */
  private static void phases(ITooltip tooltip, BlockAccessor accessor) {
    var state = accessor.getBlockState();
    if (state.hasProperty(com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.IS_ADVENTURE) && state.getValue(com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.IS_ADVENTURE))
      tooltip.add(Tr.c("zianutilities.raids.jade.adventure", "✦ Pelea por fases: varios rivales antes del jefe").withStyle(ChatFormatting.GOLD));
  }

  @Override
  public ResourceLocation getUid() { return DuelDataProvider.UID; }
}
