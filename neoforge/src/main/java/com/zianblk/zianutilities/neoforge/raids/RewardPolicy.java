package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.api.pokemon.stats.Stat;
import com.cobblemon.mod.common.api.pokemon.stats.Stats;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.zianblk.zianutilities.core.raids.RaidTierPolicy;
import com.zianblk.zianutilities.core.raids.RewardSpec;
import com.zianblk.zianutilities.neoforge.Messages;
import com.zianblk.zianutilities.neoforge.Tr;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/**
 * The Pokemon prize of a raid: chance, IVs and level of the tier (zianutilities-raids.json) or of the weekly raid.
 * Players who lose the chance roll are moved from the "success" list to the "fail" list of Raid Dens, which is its own way
 * of giving the loot pouch instead of the Pokemon. Applied only while the raid module is enabled; otherwise Raid Dens decides.
 */
public final class RewardPolicy {
  private static final Stat[] ORDER = {Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED};

  private RewardPolicy() {}

  /** The spec of this boss, or null when Zian does not manage its prize. */
  static RewardSpec specFor(RaidBoss boss) {
    if (boss == null) return null;
    if (WeeklyBossFactory.isWeekly(boss)) {
      var marks = WeeklyBossFactory.marksOf(boss);
      return marks == null ? null : marks.reward();
    }
    if (!RaidsModule.active()) return null;
    return RaidsModule.config.rewardFor(RaidTierPolicy.tierOfOrdinal(boss.getTier().ordinal()));
  }

  /** At the end of RaidBoss.getRewardPokemon: replaces the IVs (the "ivs" of the Raid Dens tier stops deciding) and sets the level. */
  public static void apply(RaidBoss boss, ServerPlayer player, Pokemon reward) {
    RewardSpec spec = specFor(boss);
    if (spec == null || reward == null) return;
    apply(spec, player != null ? player.getRandom() : RandomSource.create(), reward);
  }

  static void apply(RewardSpec spec, RandomSource random, Pokemon reward) {
    int[] ivs = spec.rollIvs(random::nextInt);
    var held = reward.getIvs();
    try {
      held.getHyperTrainedIVs().clear();
    } catch (UnsupportedOperationException fixed) {
      RaidsModule.LOG.warn("Hyper-trained IVs of the raid prize could not be cleared; Raid Dens keeps them");
    }
    for (int i = 0; i < 6; i++) held.set(ORDER[i], ivs[i]);
    if (spec.level() > 0) reward.setLevel(spec.level());
  }

  /** The players of "success" that keep the Pokemon, and the ones that go to "fail" (success losers first). Null = nothing changes. */
  public static List<List<ServerPlayer>> split(RaidBoss boss, List<ServerPlayer> success, List<ServerPlayer> fail) {
    RewardSpec spec = specFor(boss);
    if (spec == null || spec.chance() >= 1 || success.isEmpty()) return null;
    List<ServerPlayer> keep = new ArrayList<>(), lost = new ArrayList<>();
    for (ServerPlayer p : success) {
      double roll = p.getRandom().nextDouble();
      boolean wins = spec.wins(roll);
      RaidsModule.LOG.info("[ZIAN-AUDIT] action=raid_reward_roll player={} boss={} chance={} roll={} result={}", p.getUUID(), boss.getId(), spec.chance(), roll, wins ? "POKEMON" : "LOOT");
      (wins ? keep : lost).add(p);
    }
    if (lost.isEmpty()) return null;
    String percent = new java.math.BigDecimal(spec.chance() * 100).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    for (ServerPlayer p : lost)
      p.sendSystemMessage(Messages.format(Tr.c("zianutilities.raids.msg.reward_roll_lost", "Esta vez no te ha tocado el Pokémon de premio (probabilidad %s %%). Recibes el botín de la raid.", percent).withStyle(ChatFormatting.YELLOW)));
    List<ServerPlayer> newFail = new ArrayList<>(lost);
    newFail.addAll(fail);
    return List.of(keep, newFail);
  }
}
