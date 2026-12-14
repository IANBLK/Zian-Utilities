package com.zianblk.zianutilities.neoforge.raids;

import com.necro.raid.dens.common.blocks.ModBlocks;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.data.raid.RaidCycleMode;
import com.necro.raid.dens.common.events.RaidDenSpawnEvent;
import com.necro.raid.dens.common.events.RaidEvents;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The weekly raid as a normal Raid Dens crystal at the entrance: Raid Dens runs the way in, the arena, the way out and
 * the cleanup. Here the crystal is only put there (and put back if someone removes it) with the boss of the week.
 * The checks below are written structurally, not against a version number; if its members are not there the weekly raid keeps the pedestal.
 */
final class WeeklyCrystal {
  /** Members this Raid Dens lacks (null = not checked yet); a non-empty list means pedestal mode. */
  static volatile List<String> missing;
  /** True once a crystal has been placed in this run: after that, finding the spot empty means somebody removed it. */
  private static boolean placedOnce;

  private static final java.util.regex.Pattern PEDESTAL_SMOKE_NAME = java.util.regex.Pattern.compile("weekly[1-4]");
  /** Read once: the environment does not change while the server runs. */
  private static final boolean PEDESTAL_SMOKE = System.getenv("ZIANUTILITIES_RAIDS_SMOKE") != null && PEDESTAL_SMOKE_NAME.matcher(System.getenv("ZIANUTILITIES_RAIDS_SMOKE")).matches();

  private WeeklyCrystal() {}

  static void check(ClassLoader loader) {
    missing = RaidDuelHookCheck.crystalMissing(loader);
    if (!missing.isEmpty())
      RaidsModule.LOG.error("Weekly crystal and automatic duel start are OFF: this Raid Dens lacks {}. The weekly raid keeps its pedestal and duels start when the player challenges the boss.", missing);
  }

  /** True when Raid Dens has everything the crystal flow needs; the pedestal smokes (ZIANUTILITIES_RAIDS_SMOKE=weekly1..4) keep their pedestal on purpose. */
  static boolean available() {
    return missing != null && missing.isEmpty() && !PEDESTAL_SMOKE;
  }

  static boolean present(ServerLevel level, BlockPos pos) { return level.getBlockState(pos).getBlock() instanceof RaidCrystalBlock; }

  /** What stands at the entrance, for the check each second. */
  enum Status { OK, WAITING, PLACED, RESTORED, REPLACED, UNLOADED }

  /**
   * One check. The crystal must be an active RaidCrystalBlock holding exactly {@code boss}. A crystal of another week is
   * only replaced while nobody is inside its arena; a missing one is put back at once (and logged, so a removal by hand shows).
   */
  static Status ensure(ServerLevel level, BlockPos pos, RaidBoss boss) {
    if (!level.isLoaded(pos)) return Status.UNLOADED;
    BlockState state = level.getBlockState(pos);
    boolean isCrystal = state.getBlock() instanceof RaidCrystalBlock;
    if (isCrystal && level.getBlockEntity(pos) instanceof RaidCrystalBlockEntity crystal) {
      boolean sameBoss = boss.getId().equals(crystal.getRaidBossLocation());
      if (sameBoss && state.getValue(RaidCrystalBlock.ACTIVE)) {
        if (crystal.isAtMaxClears() && !crystal.isInProgress()) {
          crystal.resetClears();
          RaidsModule.LOG.info("[ZIAN-AUDIT] weekly crystal at {}: clears counter reset (it is a single weekly crystal, not a den that runs out)", pos);
        }
        return Status.OK;
      }
      if (crystal.isInProgress() || crystal.getPlayerCount() > 0) return Status.WAITING;
      place(level, pos, boss);
      RaidsModule.LOG.info("[ZIAN-AUDIT] weekly crystal at {} replaced: now {}", pos, boss.getId());
      return Status.REPLACED;
    }
    boolean wasCrystal = isCrystal;
    place(level, pos, boss);
    if (wasCrystal) RaidsModule.LOG.warn("[ZIAN-AUDIT] weekly crystal at {} had no block entity: placed again with {}", pos, boss.getId());
    else if (!state.isAir()) RaidsModule.LOG.warn("[ZIAN-AUDIT] weekly crystal at {}: {} stood there, replaced by the crystal of {}", pos, state.getBlock(), boss.getId());
    else if (placedOnce) RaidsModule.LOG.warn("[ZIAN-AUDIT] weekly crystal at {} was missing (broken or removed): placed again with {}", pos, boss.getId());
    else RaidsModule.LOG.info("[ZIAN-AUDIT] weekly crystal placed at {} with {}", pos, boss.getId());
    placedOnce = true;
    return Status.RESTORED;
  }

  /** The same state and calls as /crd dens: ACTIVE, no reset, no cycle, type, tier and adventure of the boss; then the boss, no wishes and RAID_DEN_SPAWN. */
  private static void place(ServerLevel level, BlockPos pos, RaidBoss boss) {
    BlockState state = ModBlocks.RAID_CRYSTAL_BLOCK.value().defaultBlockState()
        .setValue(RaidCrystalBlock.ACTIVE, true)
        .setValue(RaidCrystalBlock.CAN_RESET, false)
        .setValue(RaidCrystalBlock.CYCLE_MODE, RaidCycleMode.NONE)
        .setValue(RaidCrystalBlock.RAID_TYPE, boss.getType())
        .setValue(RaidCrystalBlock.RAID_TIER, boss.getTier())
        .setValue(RaidCrystalBlock.IS_ADVENTURE, boss.isAdventure());
    if (level.getBlockState(pos).getBlock() instanceof RaidCrystalBlock) level.removeBlock(pos, false);
    level.setBlock(pos, state, 2);
    if (level.getBlockEntity(pos) instanceof RaidCrystalBlockEntity crystal) {
      crystal.setRaidBoss(boss.getId(), level.getGameTime());
      /* Wishing pieces would swap the boss of the week for another one. */
      crystal.setWishesLeft(0);
    }
    RaidEvents.RAID_DEN_SPAWN.emit(new RaidDenSpawnEvent(level, pos, boss));
  }
}
