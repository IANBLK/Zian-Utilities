package com.zianblk.zianutilities.neoforge.tragaperras;

import com.mojang.serialization.MapCodec;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The slot machine. The model is drawn by the block entity renderer (invisible block model); right click plays, shift + right click (admin) opens the editor. */
public final class SlotMachineBlock extends BaseEntityBlock {
  public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
  private static final VoxelShape SHAPE = Block.box(3.0, 0.0, 3.0, 13.0, 25.0, 13.0);

  public SlotMachineBlock(Properties properties) {
    super(properties);
    registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
  }

  @Override
  protected MapCodec<? extends BaseEntityBlock> codec() { return simpleCodec(SlotMachineBlock::new); }

  @Override
  protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }

  @Override
  public BlockState getStateForPlacement(BlockPlaceContext context) { return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()); }

  @Override
  public BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }

  @Override
  public BlockState mirror(BlockState state, Mirror mirror) { return state.rotate(mirror.getRotation(state.getValue(FACING))); }

  @Override
  public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

  @Override
  public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }

  @Override
  public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new SlotMachineBlockEntity(pos, state); }

  @Override
  public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
    if (level.isClientSide) return InteractionResult.SUCCESS;
    if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
    if (player.isShiftKeyDown() && UtilitiesPermissions.opOnly(sp, "admin.tragaperras")) SlotNetwork.openEditor(sp, pos);
    else SlotNetwork.openGame(sp, pos);
    return InteractionResult.CONSUME;
  }
}
