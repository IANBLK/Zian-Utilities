package com.zianblk.zianutilities.neoforge.riding.mixin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.cobblemon.mod.common.api.riding.behaviour.RidingController;
import com.zianblk.zianutilities.neoforge.riding.RidingPolicy;
import net.minecraft.world.entity.LivingEntity;

/** With flight blocked a mount never switches to its air behaviour; land and water riding stay as they are. */
@Mixin(RidingController.class)
public abstract class RidingControllerMixin implements com.zianblk.zianutilities.neoforge.riding.ZianFlightHooked {
 @Inject(method="canTransitionToAir",at=@At("HEAD"),cancellable=true,remap=false,require=0)
 private void zianNoTakeOff(LivingEntity driver,CallbackInfoReturnable<Boolean> result){
  if(RidingPolicy.flightBlocked(((RidingController)(Object)this).getEntity()))result.setReturnValue(false);
 }
}
