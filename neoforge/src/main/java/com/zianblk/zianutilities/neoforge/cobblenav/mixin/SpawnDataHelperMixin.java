package com.zianblk.zianutilities.neoforge.cobblenav.mixin;

import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition;
import com.cobblemon.mod.common.api.spawning.selection.SpawningSelector;
import com.cobblemon.mod.common.api.spawning.spawner.Spawner;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.zianblk.zianutilities.neoforge.cobblenav.CobblenavSpawnFilter;
import com.zianblk.zianutilities.neoforge.cobblenav.ZianCobblenavHooked;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Hides disabled-generation Pokemon from the Cobblenav spawn lists (display only; spawning has its own guards). */
@Pseudo
@Mixin(targets = "com.metacontent.cobblenav.spawndata.SpawnDataHelper", remap = false)
public abstract class SpawnDataHelperMixin implements ZianCobblenavHooked {
    @WrapOperation(
        method = {"checkPlayerSpawns", "checkFixedAreaSpawns", "checkFishingSpawns"},
        at = @At(
            value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/spawning/selection/SpawningSelector;getProbabilities(Lcom/cobblemon/mod/common/api/spawning/spawner/Spawner;Ljava/lang/String;Ljava/util/List;)Ljava/util/Map;"
        ),
        remap = false,
        require = 0
    )
    private Map<SpawnDetail, Float> zianFilterGenerations(
        SpawningSelector<?> selector,
        Spawner spawner,
        String bucket,
        List<? extends SpawnablePosition> positions,
        Operation<Map<SpawnDetail, Float>> original
    ) {
        return CobblenavSpawnFilter.apply(original.call(selector, spawner, bucket, positions));
    }
}
