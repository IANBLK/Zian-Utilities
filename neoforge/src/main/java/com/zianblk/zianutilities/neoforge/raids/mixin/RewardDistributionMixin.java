package com.zianblk.zianutilities.neoforge.raids.mixin;

import com.necro.raid.dens.common.raids.RaidSession;
import com.necro.raid.dens.common.raids.rewards.RewardDistributionContext;
import com.zianblk.zianutilities.neoforge.raids.RewardPolicy;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chance of the Pokemon prize per player: whoever loses the roll moves from the success list to the fail list, which Raid Dens
 * rewards with its loot pouch. Nobody gets null and no offer is left half done. require=1: if the target moves, Mixin fails.
 */
@Mixin(value = RewardDistributionContext.class, remap = false)
public abstract class RewardDistributionMixin {
  @Shadow @Final @Mutable private List<ServerPlayer> success;
  @Shadow @Final @Mutable private List<ServerPlayer> fail;

  @Inject(method = "<init>(Ljava/util/List;Lcom/necro/raid/dens/common/raids/RaidSession;)V", at = @At("RETURN"), remap = false, require = 1)
  private void zianRewardChance(List<ServerPlayer> players, RaidSession session, CallbackInfo ci) {
    var split = RewardPolicy.split(session.boss(), success, fail);
    if (split == null) return;
    success = split.get(0);
    fail = split.get(1);
  }
}
