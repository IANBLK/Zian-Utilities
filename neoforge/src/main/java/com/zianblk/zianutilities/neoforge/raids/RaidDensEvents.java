package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.api.Priority;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.necro.raid.dens.common.events.RaidEvents;
import com.necro.raid.dens.common.registry.CustomRaidRegistries;
import com.zianblk.zianutilities.core.raids.RaidGenerationPick;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import java.util.ArrayList;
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

  static void install() {
    RaidEvents.SET_RAID.subscribe(Priority.NORMAL, event -> {
      if (!RaidsModule.active() || !RaidGenerationFilter.denied(event.getRaid())) return;
      var same = new ArrayList<RaidBoss>();
      for (RaidBoss candidate : CustomRaidRegistries.RAID_REGISTRY.getCache())
        if (candidate.getTier() == event.getRaid().getTier()) same.add(candidate);
      RaidGenerationPick.reroll(same, b -> !RaidGenerationFilter.denied(b), RANDOM).ifPresent(event::setRaid);
    });
    RaidEvents.RAID_JOIN.subscribe(Priority.HIGHEST, event -> {
      if (!RaidsModule.active() || !RaidGenerationFilter.denied(event.getRaid())) return;
      event.cancel();
      event.getPlayer().sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.err.generation_denied", "Este jefe pertenece a una generación desactivada.")));
    });
    RaidEvents.REWARD_POKEMON.subscribe(Priority.HIGHEST, RaidPendingRewards::onReward);
    RaidEvents.RAID_BATTLE_END.subscribe(Priority.NORMAL, event -> {
      if (event.isWin() && !WeeklyBossFactory.isWeekly(event.raidBoss())) {
        com.zianblk.zianutilities.neoforge.pase.PaseApi.raidWon(event.player().getUUID(), false);
        battleExtra(event.raidBoss(), event.player().getUUID());
      }
    });
  }
}
