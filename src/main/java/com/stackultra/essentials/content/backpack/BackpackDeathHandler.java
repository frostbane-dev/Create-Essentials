package com.stackultra.essentials.content.backpack;

import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.registry.AllBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Intercepts player backpack drops on death and safely places each backpack as a physical block
 * in the world, preserving all stored inventory, toolbox, magnet, color, name, and enchantment data.
 * <p>
 * Runs at {@link EventPriority#HIGH} on {@link LivingDropsEvent} — strictly after Curios'
 * {@code EventPriority.HIGHEST} handler has already cleared Curios slots and merged Curios drops
 * into {@code event.getDrops()}. Removing placed backpacks from {@code event.getDrops()} guarantees
 * zero duplication across both vanilla inventory/armor slots and Curios back slots, while naturally
 * respecting {@code keepInventory}, Curios {@code keepCurios} / {@code DropRulesEvent}, and
 * Curse of Vanishing.
 */
@EventBusSubscriber(modid = CreateEssentials.MOD_ID)
public final class BackpackDeathHandler {

    public static final int SEARCH_RADIUS = 1; // 3x3x3 centered on death origin
    public static final int FLUID_SURFACE_MAX_SEARCH = 6;

    public record CellInfo(boolean replaceable, boolean hasFluid, boolean isLava) {
        public static final CellInfo BLOCKED = new CellInfo(false, false, false);
        public static final CellInfo DRY_AIR = new CellInfo(true, false, false);
        public static final CellInfo WATER = new CellInfo(true, true, false);
        public static final CellInfo LAVA = new CellInfo(true, true, true);

        public boolean isDryReplaceable() {
            return replaceable && !hasFluid;
        }

        public boolean isWaterSafeReplaceable() {
            return replaceable && !isLava;
        }
    }

    private static final List<BlockPos> SEARCH_OFFSETS = buildSearchOffsets();

    private BackpackDeathHandler() {
    }

    private static List<BlockPos> buildSearchOffsets() {
        List<BlockPos> offsets = new ArrayList<>(27);
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dy = -SEARCH_RADIUS; dy <= SEARCH_RADIUS; dy++) {
                for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                    offsets.add(new BlockPos(dx, dy, dz));
                }
            }
        }
        offsets.sort(Comparator
                .comparingInt((BlockPos p) -> p.getX() * p.getX() + p.getY() * p.getY() + p.getZ() * p.getZ())
                .thenComparingInt(p -> p.getY() >= 0 ? 0 : 1)
                .thenComparingInt(p -> Math.abs(p.getY()))
                .thenComparingInt(BlockPos::getX)
                .thenComparingInt(BlockPos::getZ));
        return List.copyOf(offsets);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player))
            return;

        Level level = player.level();
        if (level.isClientSide())
            return;

        BlockPos deathPos = player.blockPosition();
        Direction facing = resolveHorizontalFacing(player);

        Iterator<ItemEntity> iterator = event.getDrops().iterator();
        while (iterator.hasNext()) {
            ItemEntity dropEntity = iterator.next();
            if (dropEntity == null)
                continue;

            ItemStack stack = dropEntity.getItem();
            if (!BackpackHelper.isBackpack(stack))
                continue;

            while (!stack.isEmpty()) {
                ItemStack single = stack.copyWithCount(1);
                Optional<BlockPos> placed = tryPlaceBackpack(level, deathPos, facing, single);
                if (placed.isEmpty()) {
                    // Clean fallback: leave remaining stack in LivingDropsEvent so it is never lost
                    break;
                }

                stack.shrink(1);
                player.sendSystemMessage(buildPlacedMessage(placed.get()));
            }

            if (stack.isEmpty()) {
                iterator.remove();
            } else {
                dropEntity.setItem(stack);
            }
        }
    }

    public static Optional<BlockPos> tryPlaceBackpack(Level level,
                                                      BlockPos deathPos,
                                                      Direction facing,
                                                      ItemStack backpackStack) {
        if (level == null || level.isClientSide() || !BackpackHelper.isBackpack(backpackStack))
            return Optional.empty();

        Optional<BlockPos> targetOpt = findSafePlacementPos(level, deathPos);
        if (targetOpt.isEmpty())
            return Optional.empty();

        BlockPos targetPos = targetOpt.get();
        BlockState state = resolvePlacementState(backpackStack, facing);
        if (state == null)
            return Optional.empty();

        BlockState previousState = level.getBlockState(targetPos);
        if (!level.setBlock(targetPos, state, Block.UPDATE_ALL))
            return Optional.empty();

        BlockEntity be = level.getBlockEntity(targetPos);
        if (!populateBlockEntity(be, backpackStack)) {
            level.setBlock(targetPos, previousState, Block.UPDATE_ALL);
            return Optional.empty();
        }

        return Optional.of(targetPos);
    }

    @Nullable
    public static BlockState resolvePlacementState(ItemStack stack, Direction facing) {
        if (!BackpackHelper.isBackpack(stack))
            return null;

        Direction horizontalFacing = (facing != null && facing.getAxis().isHorizontal())
                ? facing : Direction.NORTH;
        DyeColor resolvedColor = BackpackColorHelper.resolveDyeColor(stack);
        DyeColor stateColor = resolvedColor != null ? resolvedColor : DyeColor.BROWN;

        if (stack.getItem() instanceof MagneticBackpackItem) {
            return AllBlocks.MAGNETIC_BACKPACK.get().defaultBlockState()
                    .setValue(MagneticBackpackBlock.FACING, horizontalFacing)
                    .setValue(MagneticBackpackBlock.COLOR, stateColor);
        }

        if (stack.getItem() instanceof MechanicalBackpackItem) {
            return AllBlocks.MECHANICAL_BACKPACK.get().defaultBlockState()
                    .setValue(MechanicalBackpackBlock.NETHERITE, stack.getItem() instanceof NetheriteBackpackItem)
                    .setValue(MechanicalBackpackBlock.FACING, horizontalFacing)
                    .setValue(MechanicalBackpackBlock.COLOR, stateColor);
        }

        return null;
    }

    static boolean populateBlockEntity(@Nullable BlockEntity be, ItemStack stack) {
        if (be instanceof MagneticBackpackBlockEntity magBe && stack.getItem() instanceof MagneticBackpackItem) {
            magBe.loadFromStack(stack);
            return true;
        }
        if (be instanceof MechanicalBackpackBlockEntity mechBe && stack.getItem() instanceof MechanicalBackpackItem) {
            mechBe.loadFromStack(stack);
            return true;
        }
        return false;
    }

    public static Optional<BlockPos> findSafePlacementPos(Level level, BlockPos deathPos) {
        return findSafePlacementPos(
                deathPos,
                level.getMinBuildHeight(),
                level.getMaxBuildHeight(),
                pos -> inspectCell(level, pos));
    }

    public static Optional<BlockPos> findSafePlacementPos(BlockPos deathPos,
                                                          int minBuildHeight,
                                                          int maxBuildHeight,
                                                          Function<BlockPos, CellInfo> cellLookup) {
        if (deathPos == null || cellLookup == null || minBuildHeight >= maxBuildHeight)
            return Optional.empty();

        BlockPos origin;
        if (deathPos.getY() < minBuildHeight) {
            int safeVoidY = Math.min(maxBuildHeight - 1, minBuildHeight + 1);
            origin = new BlockPos(deathPos.getX(), safeVoidY, deathPos.getZ());
        } else if (deathPos.getY() >= maxBuildHeight) {
            origin = new BlockPos(deathPos.getX(), maxBuildHeight - 1, deathPos.getZ());
        } else {
            origin = deathPos;
        }

        CellInfo originCell = safeLookup(cellLookup, origin);

        // 1. If dying inside fluid (lava or water), prefer a dry replaceable/air block right above the surface (+1..+6 Y)
        if (originCell.hasFluid()) {
            for (int dy = 1; dy <= FLUID_SURFACE_MAX_SEARCH; dy++) {
                BlockPos above = origin.above(dy);
                if (above.getY() >= maxBuildHeight)
                    break;
                CellInfo aboveCell = safeLookup(cellLookup, above);
                if (aboveCell.isDryReplaceable()) {
                    return Optional.of(above);
                }
                if (!aboveCell.hasFluid() && !aboveCell.replaceable()) {
                    break;
                }
            }
        }

        // 2. Search outward in a 3x3x3 cube around origin for any dry air/replaceable block
        for (BlockPos offset : SEARCH_OFFSETS) {
            BlockPos candidate = origin.offset(offset);
            if (!isWithinBuildHeight(candidate, minBuildHeight, maxBuildHeight))
                continue;
            if (safeLookup(cellLookup, candidate).isDryReplaceable()) {
                return Optional.of(candidate);
            }
        }

        // 3. Deep water fallback (never place inside lava): allow safe placement in non-lava fluid
        if (originCell.hasFluid() && !originCell.isLava()) {
            for (BlockPos offset : SEARCH_OFFSETS) {
                BlockPos candidate = origin.offset(offset);
                if (!isWithinBuildHeight(candidate, minBuildHeight, maxBuildHeight))
                    continue;
                if (safeLookup(cellLookup, candidate).isWaterSafeReplaceable()) {
                    return Optional.of(candidate);
                }
            }
        }

        return Optional.empty();
    }

    public static Component buildPlacedMessage(BlockPos pos) {
        return Component.translatable(
                        "createessentials.message.backpack_placed_on_death",
                        pos.getX(), pos.getY(), pos.getZ())
                .withStyle(ChatFormatting.GOLD);
    }

    private static CellInfo inspectCell(Level level, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos))
            return CellInfo.BLOCKED;
        BlockState state = level.getBlockState(pos);
        FluidState fluid = level.getFluidState(pos);
        boolean replaceable = state.isAir() || state.canBeReplaced();
        boolean hasFluid = !fluid.isEmpty();
        boolean isLava = fluid.is(FluidTags.LAVA);
        return new CellInfo(replaceable, hasFluid, isLava);
    }

    private static CellInfo safeLookup(Function<BlockPos, CellInfo> cellLookup, BlockPos pos) {
        CellInfo info = cellLookup.apply(pos);
        return info != null ? info : CellInfo.BLOCKED;
    }

    private static boolean isWithinBuildHeight(BlockPos pos, int minBuildHeight, int maxBuildHeight) {
        return pos.getY() >= minBuildHeight && pos.getY() < maxBuildHeight;
    }

    private static Direction resolveHorizontalFacing(ServerPlayer player) {
        Direction dir = player.getDirection().getOpposite();
        return dir.getAxis().isHorizontal() ? dir : Direction.NORTH;
    }
}
