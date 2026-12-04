package com.zianblk.zianutilities.neoforge.pase;

import com.mojang.serialization.DataResult;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

/** Vanilla only (the client uses it too): an ItemStack's components as the text a reward file keeps, the part inside the brackets of {@code /give}. */
public final class RewardStacks {
  private RewardStacks() {}

  /** Null when the stack has no changed components. Components that cannot be saved are left out. */
  @SuppressWarnings("unchecked")
  public static String components(ItemStack stack, HolderLookup.Provider registries) {
    var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
    List<String> parts = new ArrayList<>();
    for (var entry : stack.getComponentsPatch().entrySet()) {
      DataComponentType<Object> type = (DataComponentType<Object>) entry.getKey();
      var key = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
      if (key == null) continue;
      if (entry.getValue().isEmpty()) {
        parts.add("!" + key);
        continue;
      }
      if (type.codec() == null) continue;
      DataResult<net.minecraft.nbt.Tag> tag = type.codecOrThrow().encodeStart(ops, entry.getValue().get());
      var written = tag.result();
      if (written.isPresent()) parts.add(key + "=" + written.get());
    }
    return parts.isEmpty() ? null : String.join(",", parts);
  }
}
