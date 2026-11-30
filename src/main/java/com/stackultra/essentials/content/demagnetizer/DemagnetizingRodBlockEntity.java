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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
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
    private boolean alwaysShowArea = false;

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
                new RadiusValueBoxTransform()) {
            @Override
            public void onShortInteract(Player player, InteractionHand hand, Direction side, BlockHitResult hitResult) {
                if (player != null && !player.isShiftKeyDown() && player.getItemInHand(hand).isEmpty()) {
                    toggleAlwaysShowArea(player);
                    return;
                }
                super.onShortInteract(player, hand, side, hitResult);
            }
        };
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

    public boolean isAlwaysShowArea() {
        return alwaysShowArea;
    }

    public AABB getFieldBounds() {
        return DemagnetizingFieldTracker.computeFieldBounds(worldPosition, getRadius());
    }

    public void toggleAlwaysShowArea(Player player) {
        if (level == null || level.isClientSide)
            return;
        alwaysShowArea = !alwaysShowArea;
        notifyUpdate();
        level.playSound(
                null,
                worldPosition,
                SoundEvents.LEVER_CLICK,
                SoundSource.BLOCKS,
                0.45F,
                alwaysShowArea ? 1.25F : 0.8F);
        if (player != null) {
            player.displayClientMessage(
                    Component.translatable(alwaysShowArea
                                    ? "createessentials.demagnetizing_rod.hologram_on"
                                    : "createessentials.demagnetizing_rod.hologram_off")
                            .withStyle(alwaysShowArea ? ChatFormatting.AQUA : ChatFormatting.GRAY),
                    true);
        }
    }

    @Override
    public void initialize() {
        super.initialize();
        syncServerTracker();
        syncClientPinned();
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
        unregisterAllTrackers();
        super.remove();
    }

    @Override
    public void onChunkUnloaded() {
        unregisterAllTrackers();
        super.onChunkUnloaded();
    }

    @Override
    public void invalidate() {
        unregisterAllTrackers();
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

    private void syncClientPinned() {
        if (level == null || !level.isClientSide)
            return;
        DemagnetizingFieldTracker.updateClientPinned(level.dimension(), worldPosition, !isRemoved() && alwaysShowArea);
    }

    private void unregisterAllTrackers() {
        if (level == null)
            return;
        if (level.isClientSide) {
            DemagnetizingFieldTracker.removeClientPinned(level.dimension(), worldPosition);
        } else {
            DemagnetizingFieldTracker.remove(level.dimension(), worldPosition);
            lastTrackedActive = false;
            lastTrackedRadius = -1;
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        tag.putBoolean("AlwaysShowArea", alwaysShowArea);
        super.write(tag, registries, clientPacket);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        alwaysShowArea = tag.getBoolean("AlwaysShowArea");
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            syncClientPinned();
        } else {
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
        @Override
        protected Vec3 getSouthLocation() {
            return VecHelper.voxelSpace(8, 2, 15.05);
        }

        @Override
        protected boolean isSideActive(BlockState state, Direction direction) {
            return direction.getAxis().isHorizontal();
        }
    }
}
