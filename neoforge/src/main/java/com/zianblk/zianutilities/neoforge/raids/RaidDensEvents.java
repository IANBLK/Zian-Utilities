package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.api.Priority;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.events.RaidEvents;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import com.necro.raid.dens.common.blocks.block.RaidCrystalBlock;
import com.necro.raid.dens.common.blocks.entity.RaidCrystalBlockEntity;
import com.zianblk.zianutilities.core.raids.RaidGenerationPick;
import com.zianblk.zianutilities.core.raids.SafeSteps;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Random;

/** The three Raid Dens events Utilities listens to: SET_RAID and RAID_JOIN for the generation filter, REWARD_POKEMON for delivery. */
final class RaidDensEvents {
  private static final Random RANDOM = new Random();

  private RaidDensEvents() {}

  /** A won Raid Dens battle (a tier below the duels) also pays the tier's extra prizes. Duels pay theirs when they close, so they are skipped here. */
  private static void battleExtra(RaidBoss boss, java.util.UUID player) {
    try {
      if (!RaidsModule.active()) return;
      int tier = com.zianblk.zianutilities.core.raids.RaidTierPolicy.tierOfOrdinal(boss.getTier().ordinal());
      if (com.zianblk.zianutilities.core.raids.RaidTierPolicy.isDuel(tier, RaidsModule.config.duelFromTier())) return;
      com.zianblk.zianutilities.neoforge.pase.RaidExtraPrizes.awardBattle(player, "tier-" + tier, tier, String.valueOf(boss.getId()), RaidsModule.config.extraFor(tier));
    } catch (RuntimeException | LinkageError failure) {
      RaidsModule.LOG.error("Extra raid prize failed for {}; nothing was given blindly", player, failure);
    }
  }

  /**
   * Another boss whose generation is open, of the same tier or else of the nearest one: Raid Dens keeps the old boss
   * when SET_RAID ends empty, so an empty answer would leave the closed generation on the crystal (the weekly bosses
   * are never drawn for a natural den).
   */
  private static Optional<RaidBoss> reroll(RaidBoss denied) {
    var open = new ArrayList<RaidBoss>();
    for (RaidBoss candidate : CustomRaidRegistries.RAID_REGISTRY.getCache())
      if (!WeeklyBossFactory.isWeekly(candidate)) open.add(candidate);
    return RaidGenerationPick.nearestTier(open, b -> b.getTier().ordinal(), denied.getTier().ordinal(), b -> !RaidGenerationFilter.denied(b), RANDOM);
  }

  /**
   * A natural den saved with a boss of a generation that is closed now: it gets another boss of its tier, or goes
   * inactive until Raid Dens refreshes it. Crystals placed by an admin (/crd, not natural) and the weekly one stay as they are.
   */
  private static void recheckLoaded(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos) {
    if (!(level.getBlockEntity(pos) instanceof RaidCrystalBlockEntity crystal)) return;
    var state = crystal.getBlockState();
    RaidBoss now = crystal.getRaidBoss();
    if (!state.hasProperty(RaidCrystalBlock.IS_NATURAL) || !state.getValue(RaidCrystalBlock.IS_NATURAL) || !RaidGenerationFilter.denied(now)) return;
    var pick = reroll(now);
    if (pick.isEmpty()) {
      level.setBlock(pos, state.setValue(RaidCrystalBlock.ACTIVE, false), 2);
      noBoss(pos.toString());
      return;
    }
    RaidBoss boss = pick.get();
    if (boss.getTier() != now.getTier()) RaidsModule.LOG.info("[ZIAN-AUDIT] saved raid crystal at {} moved from tier {} to {}: no open boss in its tier", pos, now.getTier(), boss.getTier());
    crystal.setRaidBoss(boss.getId(), level.getGameTime());
    level.setBlock(pos, state.setValue(RaidCrystalBlock.RAID_TIER, boss.getTier()).setValue(RaidCrystalBlock.RAID_TYPE, boss.getType()).setValue(RaidCrystalBlock.IS_ADVENTURE, boss.isAdventure()), 2);
    RaidsModule.LOG.info("[ZIAN-AUDIT] saved raid crystal at {} got boss {} (the previous one belongs to a closed generation)", pos, boss.getId());
  }

  private static int noBossCount;
  private static final java.util.Set<String> noBossExamples = new java.util.LinkedHashSet<>();
  private static long noBossSince;

  /** One summary line per minute at most (how many crystals and a few examples), never one line per crystal. */
  private static synchronized void noBoss(String example) {
    noBossCount++;
    if (noBossExamples.size() < 3) noBossExamples.add(example);
    long now = System.currentTimeMillis();
    if (noBossSince == 0) noBossSince = now;
    if (now - noBossSince < 60_000) return;
    RaidsModule.LOG.warn("[ZIAN-AUDIT] {} raid crystals were left without a boss in the last minute: every raid boss belongs to a closed generation (e.g. {})", noBossCount, noBossExamples);
    noBossCount = 0;
    noBossExamples.clear();
    noBossSince = now;
  }

  /** The player is in an earlier fight of a Raid Dens adventure (not yet the crystal's own boss): the pass and the extras pay once, at the end. */
  private static boolean midAdventure(net.minecraft.server.level.ServerPlayer player) {
    for (var session : com.necro.raid.dens.common.raids.helpers.RaidHelper.ACTIVE_RAIDS.values())
      if (session.isAdventure() && session.isPlayerIn(player)) return !(session.currentNode() instanceof com.necro.raid.dens.common.raids.adventure.BossNode);
    return false;
  }

  static void install() {
    RaidEvents.SET_RAID.subscribe(Priority.NORMAL, event -> {
      RaidBoss drawn = event.getRaid();
      if (!RaidGenerationFilter.denied(drawn)) return;
      var pick = reroll(drawn);
      if (pick.isPresent()) {
        event.setRaid(pick.get());
        if (pick.get().getTier() != drawn.getTier()) RaidsModule.LOG.info("[ZIAN-AUDIT] raid crystal moved from tier {} to {} ({} -> {}): no open boss in its tier", drawn.getTier(), pick.get().getTier(), drawn.getId(), pick.get().getId());
      }
      else {
        /* No open boss in any tier: Raid Dens keeps the previous boss on an empty answer, and RAID_JOIN refuses it below. */
        event.setRaid(null);
        noBoss(drawn.getId().toString());
      }
    });
    RaidEvents.RAID_DEN_LOAD.subscribe(Priority.NORMAL, event -> {
      if (!RaidGenerationFilter.denied(event.getRaid()) || WeeklyBossFactory.isWeekly(event.getRaid())) return;
      var level = event.getLevel();
      var pos = event.getBlockPos();
      level.getServer().execute(() -> SafeSteps.guard(() -> recheckLoaded(level, pos), failure -> RaidsModule.LOG.error("Saved crystal re-check failed at {}", pos, failure)));
    });
    RaidEvents.RAID_JOIN.subscribe(Priority.HIGHEST, event -> {
      if (RaidGenerationFilter.denied(event.getRaid())) {
        event.cancel();
        event.getPlayer().sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.err.generation_denied", "Este jefe pertenece a una generación desactivada.")));
        return;
      }
      if (WeeklyCrystal.missing == null || !WeeklyCrystal.missing.isEmpty()) return;
      var refusal = RaidDuelRuntime.joinRefusal(event.getPlayer(), event.getRaid(), event.isHost());
      if (refusal == null) return;
      event.cancel();
      event.getPlayer().sendSystemMessage(Messages.format(refusal));
    });
    RaidEvents.REWARD_POKEMON.subscribe(Priority.HIGHEST, RaidPendingRewards::onReward);
    RaidEvents.RAID_BATTLE_END.subscribe(Priority.NORMAL, event -> {
      if (event.isWin() && !WeeklyBossFactory.isWeekly(event.raidBoss()) && !midAdventure(event.player())) {
        com.zianblk.zianutilities.neoforge.pase.PaseApi.raidWon(event.player().getUUID(), false);
        battleExtra(event.raidBoss(), event.player().getUUID());
      }
    });
  }
}
