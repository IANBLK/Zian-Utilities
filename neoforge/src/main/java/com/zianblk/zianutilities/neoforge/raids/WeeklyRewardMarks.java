package com.zianblk.zianutilities.neoforge.raids;

import com.cobblemon.mod.common.pokemon.Pokemon;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import java.util.function.DoubleSupplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/**
 * Alpha and shiny of the Pokemon won in a weekly raid. Raid Dens builds the reward in RaidBoss.getRewardPokemon (once per
 * raid with sync_rewards, once per player without it) and, with sync_rewards, then copies the shiny of the boss over it.
 * So the roll is made at the end of getRewardPokemon (RaidBossRewardMixin), and its shiny decision travels in the Pokemon's
 * persistent data to the reward event, which writes it again after Raid Dens is done. Alpha is not copied by Raid Dens.
 * A chance of 0 touches nothing (Raid Dens decides); more than 0 makes the roll decide in both directions.
 */
public final class WeeklyRewardMarks {
  static final String TAG = "zianutilities_weekly_marks";

  private WeeklyRewardMarks() {}

  /** The roll: below the chance is a hit. 0 never, 1 always. */
  static boolean hit(double chance, double roll) { return chance > 0 && roll < chance; }

  /** Rolls and marks a fresh reward. Returns the pokemon for convenience. */
  public static Pokemon roll(RaidBoss boss, ServerPlayer player, Pokemon reward) {
    var marks = WeeklyBossFactory.marksOf(boss);
    if (marks == null || reward == null || (marks.alphaRewardChance() <= 0 && marks.shinyRewardChance() <= 0)) return reward;
    RandomSource random = player != null ? player.getRandom() : RandomSource.create();
    roll(marks, random::nextDouble, reward, WeeklyBossFactory.raidIdOf(boss.getId()));
    return reward;
  }

  static void roll(WeeklyConfig.Marks marks, DoubleSupplier random, Pokemon reward, String raid) {
    CompoundTag tag = new CompoundTag();
    tag.putString("raid", raid);
    if (marks.alphaRewardChance() > 0) {
      double r = random.getAsDouble();
      reward.setAlpha(hit(marks.alphaRewardChance(), r));
      tag.putDouble("alphaRoll", r);
    }
    if (marks.shinyRewardChance() > 0) {
      double r = random.getAsDouble();
      boolean shiny = hit(marks.shinyRewardChance(), r);
      reward.setShiny(shiny);
      tag.putBoolean("shiny", shiny);
      tag.putDouble("shinyRoll", r);
    }
    reward.getPersistentData().put(TAG, tag);
  }

  /** At the reward event: writes the shiny decision again (Raid Dens may have copied the boss over it), logs and removes the marker. */
  static void finish(ServerPlayer player, Pokemon reward) {
    CompoundTag data = reward.getPersistentData();
    if (!data.contains(TAG)) return;
    CompoundTag tag = data.getCompound(TAG);
    data.remove(TAG);
    if (tag.contains("shiny")) reward.setShiny(tag.getBoolean("shiny"));
    if (reward.isAlpha() || reward.getShiny())
      RaidsModule.LOG.info("[ZIAN-AUDIT] action=raid_weekly_reward_special player={} raid={} alpha={} alphaRoll={} shiny={} shinyRoll={}", player.getUUID(), tag.getString("raid"),
          reward.isAlpha(), tag.contains("alphaRoll") ? tag.getDouble("alphaRoll") : "-", reward.getShiny(), tag.contains("shinyRoll") ? tag.getDouble("shinyRoll") : "-");
  }
}
