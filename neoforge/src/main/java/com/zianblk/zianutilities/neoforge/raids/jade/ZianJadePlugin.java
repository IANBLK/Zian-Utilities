package com.zianblk.zianutilities.neoforge.raids.jade;

import com.zianblk.zianutilities.neoforge.raids.RaidsMixinPlugin;
import net.neoforged.fml.ModList;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/** Jade (optional): the Raid Dens crystal says whether its raid is a PvP duel. Jade itself finds and loads this class; without Jade nothing here is ever read. */
@WailaPlugin
public class ZianJadePlugin implements IWailaPlugin {
  @Override
  public void register(IWailaCommonRegistration registration) {
    if (!ModList.get().isLoaded(RaidsMixinPlugin.RAID_DENS)) return;
    registration.registerBlockDataProvider(new DuelDataProvider(), com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity.class);
  }

  @Override
  public void registerClient(IWailaClientRegistration registration) {
    if (!ModList.get().isLoaded(RaidsMixinPlugin.RAID_DENS)) return;
    registration.registerBlockComponent(new DuelTooltipProvider(), com.necro.raid.dens.common.blocks.block.RaidCrystalBlock.class);
  }
}
