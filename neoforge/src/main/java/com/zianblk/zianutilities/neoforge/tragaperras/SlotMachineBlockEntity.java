package com.zianblk.zianutilities.neoforge.tragaperras;

import com.zianblk.zianutilities.core.tragaperras.SlotRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Stores only the id of the profile it uses (versioned NBT). Never holds prizes or money. */
public final class SlotMachineBlockEntity extends BlockEntity {
  static final int DATA_VERSION = 1;
  private String profile = "";
  /** Game time at which the reels stop (for the animation only; sent to the client, not saved). */
  private long spinUntil;

  public SlotMachineBlockEntity(BlockPos pos, BlockState state) { super(SlotRegistry.ENTITY.get(), pos, state); }

  public String profile() { return profile; }

  public void setProfile(String id) {
    profile = id != null && SlotRules.ID.matcher(id).matches() ? id : "";
    setChanged();
    sync();
  }

  public long spinUntil() { return spinUntil; }

  public void startSpin(long until) {
    spinUntil = until;
    sync();
  }

  private void sync() {
    if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
  }

  @Override
  protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
    super.saveAdditional(tag, registries);
    tag.putInt("version", DATA_VERSION);
    tag.putString("profile", profile);
  }

  @Override
  protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
    super.loadAdditional(tag, registries);
    String id = tag.getString("profile");
    /* A newer version of the data is read only as far as the profile id goes; anything unexpected leaves the machine without profile (it does not spin). */
    profile = tag.getInt("version") <= DATA_VERSION && SlotRules.ID.matcher(id).matches() ? id : "";
    spinUntil = tag.getLong("spinUntil");
  }

  @Override
  public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
    CompoundTag tag = super.getUpdateTag(registries);
    tag.putLong("spinUntil", spinUntil);
    return tag;
  }

  @Override
  public Packet<ClientGamePacketListener> getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
