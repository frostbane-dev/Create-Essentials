package com.stackultra.essentials.content.demagnetizer;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import com.simibubi.create.foundation.utility.CreateLang;
import com.stackultra.essentials.registry.AllBlockEntities;
import net.createmod.catnip.math.VecHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Kinetic block entity for the Demagnetizing Rod.
 * <ul>
 *     <li>Consumes {@value #STRESS_IMPACT} SU per RPM while spinning.</li>
 *     <li>Active whenever powered (not overstressed) and spinning at {@code |RPM| >= 16}.</li>
 *     <li>Exposes Create-native {@link ScrollValueBehaviour} on its horizontal sides to configure
 *     radius ({@code 2..16}, default {@code 6}).</li>
 *     <li>Maintains {@link DemagnetizingFieldTracker} cleanly across load/unload/tick/remove.</li>
 * </ul>
 */
public class DemagnetizingRodBlockEntity extends KineticBlockEntity implements IHaveGoggleInformation {

    public static final double STRESS_IMPACT = 4.0D;

    private ScrollValueBehaviour radiusBehaviour;

    private boolean lastTrackedActive = false;
    private int lastTrackedRadius = -1;

    public DemagnetizingRodBlockEntity(BlockPos pos, BlockState state) {
        super(AllBlockEntities.DEMAGNETIZING_ROD.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
        super.addBehaviours(behaviours);
        radiusBehaviour = new ScrollValueBehaviour(
                Component.translatable("createessentials.demagnetizing_rod.radius"),
                this,
                new RadiusValueBoxTransform());
        radiusBehaviour.between(DemagnetizingFieldTracker.MIN_RADIUS, DemagnetizingFieldTracker.MAX_RADIUS);
        radiusBehaviour.value = DemagnetizingFieldTracker.DEFAULT_RADIUS;
        radiusBehaviour.withFormatter(String::valueOf);
        radiusBehaviour.withCallback(this::onRadiusChanged);
        behaviours.add(radiusBehaviour);
    }

    private void onRadiusChanged(int newRadius) {
        syncServerTracker();
    }

    public int getRadius() {
        int raw = radiusBehaviour != null ? radiusBehaviour.getValue() : DemagnetizingFieldTracker.DEFAULT_RADIUS;
        return DemagnetizingFieldTracker.clampRadius(raw);
    }

    public boolean isFieldActive() {
        return !isOverStressed() && DemagnetizingFieldTracker.isSpeedSufficient(getSpeed());
    }

    public AABB getFieldBounds() {
        return DemagnetizingFieldTracker.computeFieldBounds(worldPosition, getRadius());
    }

    @Override
    public void initialize() {
        super.initialize();
        syncServerTracker();
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && !level.isClientSide) {
            syncServerTracker();
        }
    }

    @Override
    public void onSpeedChanged(float previousSpeed) {
        super.onSpeedChanged(previousSpeed);
        syncServerTracker();
    }

    @Override
    public void remove() {
        unregisterTracker();
        super.remove();
    }

    @Override
    public void onChunkUnloaded() {
        unregisterTracker();
        super.onChunkUnloaded();
    }

    @Override
    public void invalidate() {
        unregisterTracker();
        super.invalidate();
    }

    private void syncServerTracker() {
        if (level == null || level.isClientSide)
            return;
        boolean active = !isRemoved() && isFieldActive();
        int radius = getRadius();
        if (active != lastTrackedActive || (active && radius != lastTrackedRadius)) {
            DemagnetizingFieldTracker.update(level.dimension(), worldPosition, radius, active);
            lastTrackedActive = active;
            lastTrackedRadius = active ? radius : -1;
        }
    }

    private void unregisterTracker() {
        if (level != null && !level.isClientSide) {
            DemagnetizingFieldTracker.remove(level.dimension(), worldPosition);
            lastTrackedActive = false;
            lastTrackedRadius = -1;
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (!clientPacket) {
            syncServerTracker();
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        CreateLang.blockName(getBlockState()).style(ChatFormatting.GOLD).forGoggles(tooltip);

        float absSpeed = Math.abs(getSpeed());
        Component statusValue;
        if (isOverStressed() || absSpeed == 0.0F) {
            statusValue = Component.translatable("createessentials.demagnetizing_rod.status_unpowered")
                    .withStyle(ChatFormatting.RED);
        } else if (!DemagnetizingFieldTracker.isSpeedSufficient(absSpeed)) {
            statusValue = Component.translatable("createessentials.demagnetizing_rod.status_speed_too_low")
                    .withStyle(ChatFormatting.GOLD);
        } else {
            statusValue = Component.translatable("createessentials.demagnetizing_rod.status_active")
                    .withStyle(ChatFormatting.GREEN);
        }
        CreateLang.builder()
                .add(Component.translatable("createessentials.tooltip.status", statusValue)
                        .withStyle(ChatFormatting.GRAY))
                .forGoggles(tooltip, 1);

        int radius = getRadius();
        int span = radius * 2 + 1;
        CreateLang.builder()
                .add(Component.translatable("createessentials.demagnetizing_rod.radius_info", radius, span, span, span)
                        .withStyle(ChatFormatting.AQUA))
                .forGoggles(tooltip, 1);

        super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        return true;
    }

    private static class RadiusValueBoxTransform extends ValueBoxTransform.Sided {
        private static final double ALONG_FACING = (4.25 - 8.0) / 16.0;
        private static final double ALONG_SIDE = 7.05 / 16.0;

        @Override
        public Vec3 getLocalOffset(net.minecraft.world.level.LevelAccessor level, BlockPos pos, BlockState state) {
            Direction facing = state.getValue(DemagnetizingRodBlock.FACING);
            Direction side = getSide();
            return new Vec3(
                    0.5 + facing.getStepX() * ALONG_FACING + side.getStepX() * ALONG_SIDE,
                    0.5 + facing.getStepY() * ALONG_FACING + side.getStepY() * ALONG_SIDE,
                    0.5 + facing.getStepZ() * ALONG_FACING + side.getStepZ() * ALONG_SIDE);
        }

        @Override
        protected Vec3 getSouthLocation() {
            return VecHelper.voxelSpace(8, 4.25, 15.05);
        }

        @Override
        public float getScale() {
            return 0.42F;
        }

        @Override
        protected boolean isSideActive(BlockState state, Direction direction) {
            return direction.getAxis() != state.getValue(DemagnetizingRodBlock.FACING).getAxis();
        }
    }
}
