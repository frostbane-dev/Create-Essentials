package com.stackultra.essentials.content.demagnetizer;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import com.stackultra.essentials.registry.AllBlockEntities;
import com.stackultra.essentials.registry.AllItems;
import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * 6-way directional kinetic Demagnetizing Rod block.
 * {@link #FACING} points outward from the rod tip; the kinetic shaft input connects on
 * {@code FACING.getOpposite()} along {@code FACING.getAxis()}.
 */
public class DemagnetizingRodBlock extends DirectionalKineticBlock implements IBE<DemagnetizingRodBlockEntity> {

    private static final VoxelShape UP_SHAPE = Shapes.or(
            Block.box(6, 0, 6, 10, 2, 10),
            Block.box(2, 2, 2, 14, 6, 14),
            Block.box(4, 6, 4, 12, 7, 12),
            Block.box(5, 7, 5, 11, 11, 11),
            Block.box(4, 11, 4, 12, 12, 12),
            Block.box(2, 12, 2, 14, 14, 14),
            Block.box(4, 14, 4, 12, 15, 12),
            Block.box(7, 15, 7, 9, 16, 9));

    private static final VoxelShaper SHAPES = VoxelShaper.forDirectional(UP_SHAPE, Direction.UP);

    public DemagnetizingRodBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clicked = context.getClickedFace();
        Direction facing = (context.getPlayer() != null && context.getPlayer().isShiftKeyDown())
                ? clicked.getOpposite()
                : clicked;
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return face == state.getValue(FACING).getOpposite();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (com.simibubi.create.AllItems.WRENCH.isIn(stack))
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(new ItemStack(AllItems.DEMAGNETIZING_ROD.get()));
    }

    @Override
    public Class<DemagnetizingRodBlockEntity> getBlockEntityClass() {
        return DemagnetizingRodBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends DemagnetizingRodBlockEntity> getBlockEntityType() {
        return AllBlockEntities.DEMAGNETIZING_ROD.get();
    }
}
