package com.zianblk.zianutilities.neoforge.raids.mixin;

import com.cobblemon.mod.common.pokemon.Pokemon;
import com.necro.raid.dens.common.data.raid.RaidBoss;
import com.zianblk.zianutilities.neoforge.raids.RaidRewardHooked;
import com.zianblk.zianutilities.neoforge.raids.RewardPolicy;
import com.zianblk.zianutilities.neoforge.raids.WeeklyRewardMarks;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Alpha and shiny rewards of the weekly raid: the roll is made when Raid Dens builds the reward Pokemon (once per raid with
 * sync_rewards, once per player without it). Only bosses of the weekly raid have marks; the others return untouched.
 * require=1: if the target moves, Mixin fails.
 */
@Mixin(value = RaidBoss.class, remap = false)
public abstract class RaidBossRewardMixin implements RaidRewardHooked {
  @Inject(method = "getRewardPokemon(Lnet/minecraft/server/level/ServerPlayer;)Lcom/cobblemon/mod/common/pokemon/Pokemon;", at = @At("RETURN"), remap = false, require = 1)
  private void zianRewardMarks(ServerPlayer player, CallbackInfoReturnable<Pokemon> cir) {
    WeeklyRewardMarks.roll((RaidBoss) (Object) this, player, cir.getReturnValue());
    RewardPolicy.apply((RaidBoss) (Object) this, player, cir.getReturnValue());
  }
}
