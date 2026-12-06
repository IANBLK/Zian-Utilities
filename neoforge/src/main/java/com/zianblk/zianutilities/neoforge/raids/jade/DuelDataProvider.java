package com.zianblk.zianutilities.neoforge.raids.jade;

import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.zianblk.zianutilities.neoforge.raids.RaidsModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IServerDataProvider;

/** Server side: tells the client whether the boss of this crystal is fought as a duel (weekly raid in DUEL mode, or tier from duelFromTier). */
final class DuelDataProvider implements IServerDataProvider<BlockAccessor> {
  static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath("zianutilities", "raid_duel");
  static final String KEY_HAS_BOSS = "zian_raid", KEY_DUEL = "zian_duel";

  @Override
  public void appendServerData(CompoundTag data, BlockAccessor accessor) {
    if (!(accessor.getBlockEntity() instanceof RaidCrystalBlockEntity crystal)) return;
    var boss = crystal.getRaidBoss();
    if (boss == null) return;
    data.putBoolean(KEY_HAS_BOSS, true);
    data.putBoolean(KEY_DUEL, RaidsModule.duelBoss(boss));
  }

  @Override
  public ResourceLocation getUid() { return UID; }
}
