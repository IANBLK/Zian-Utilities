package com.zianblk.zianutilities.neoforge.tragaperras;

import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** zianutilities:slot_machine. No recipe: an operator gets it with the command or from the operator tab of the creative inventory. */
public final class SlotRegistry {
  private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ZianUtilitiesMod.MOD_ID);
  private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ZianUtilitiesMod.MOD_ID);
  private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ZianUtilitiesMod.MOD_ID);

  /** Unbreakable for survival (hardness -1: only a creative player breaks it, and the module cancels it for anyone who is not an admin), explosion-proof, no drops, no piston. */
  public static final DeferredBlock<SlotMachineBlock> BLOCK = BLOCKS.register("slot_machine", () -> new SlotMachineBlock(
      BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(-1.0F, 3_600_000.0F).sound(SoundType.METAL).noOcclusion().noLootTable().pushReaction(PushReaction.BLOCK)));
  public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem("slot_machine", BLOCK);
  public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SlotMachineBlockEntity>> ENTITY =
      ENTITIES.register("slot_machine", () -> BlockEntityType.Builder.of(SlotMachineBlockEntity::new, BLOCK.get()).build(null));

  private SlotRegistry() {}

  public static void register(IEventBus modBus) {
    BLOCKS.register(modBus);
    ITEMS.register(modBus);
    ENTITIES.register(modBus);
    modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
      if (e.getTabKey() == CreativeModeTabs.OP_BLOCKS && e.hasPermissions()) e.accept(ITEM.get());
    });
    SlotModule.install();
  }
}
