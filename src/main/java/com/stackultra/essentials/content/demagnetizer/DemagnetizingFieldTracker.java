package com.stackultra.essentials.content.demagnetizer;

import com.stackultra.essentials.CreateEssentials;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight, dimension-keyed server-side tracker for active {@link DemagnetizingRodBlockEntity} fields.
 * <p>
 * Magnet handlers query {@link #isProtected(ItemEntity)} in O(active rods in dimension)
 * with zero world block scanning and zero per-tick allocations.
 */
@EventBusSubscriber(modid = CreateEssentials.MOD_ID)
public final class DemagnetizingFieldTracker {

    public static final int MIN_RADIUS = 2;
    public static final int MAX_RADIUS = 16;
    public static final int DEFAULT_RADIUS = 6;
    public static final float MIN_ACTIVATION_RPM = 16.0F;

    private static final Map<ResourceKey<Level>, Map<BlockPos, AABB>> ACTIVE_FIELDS = new ConcurrentHashMap<>();

    private DemagnetizingFieldTracker() {
    }

    public static int clampRadius(int radius) {
        return Math.clamp(radius, MIN_RADIUS, MAX_RADIUS);
    }

    public static boolean isSpeedSufficient(float speed) {
        return Math.abs(speed) >= MIN_ACTIVATION_RPM;
    }

    /**
     * Computes the exact demagnetized bounding box covering {@code pos ± clampedRadius}
     * inclusive on all axes: {@code [minX, maxX + 1) × [minY, maxY + 1) × [minZ, maxZ + 1)}.
     */
    public static AABB computeFieldBounds(BlockPos origin, int radius) {
        int r = clampRadius(radius);
        return new AABB(
                origin.getX() - r,
                origin.getY() - r,
                origin.getZ() - r,
                origin.getX() + r + 1,
                origin.getY() + r + 1,
                origin.getZ() + r + 1);
    }

    public static boolean isPositionInField(BlockPos origin, int radius, double x, double y, double z) {
        return computeFieldBounds(origin, radius).contains(x, y, z);
    }

    public static void update(ResourceKey<Level> dimension, BlockPos pos, int radius, boolean active) {
        if (dimension == null || pos == null)
            return;
        if (!active) {
            remove(dimension, pos);
            return;
        }
        ACTIVE_FIELDS
                .computeIfAbsent(dimension, key -> new ConcurrentHashMap<>())
                .put(pos.immutable(), computeFieldBounds(pos, radius));
    }

    public static void remove(ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension == null || pos == null)
            return;
        Map<BlockPos, AABB> fields = ACTIVE_FIELDS.get(dimension);
        if (fields == null)
            return;
        fields.remove(pos);
        if (fields.isEmpty()) {
            ACTIVE_FIELDS.remove(dimension, fields);
        }
    }

    public static boolean isProtected(ResourceKey<Level> dimension, double x, double y, double z) {
        if (dimension == null)
            return false;
        Map<BlockPos, AABB> fields = ACTIVE_FIELDS.get(dimension);
        if (fields == null || fields.isEmpty())
            return false;
        for (AABB box : fields.values()) {
            if (box.contains(x, y, z))
                return true;
        }
        return false;
    }

    public static boolean isProtected(ItemEntity itemEntity) {
        if (itemEntity == null || itemEntity.level().isClientSide())
            return false;
        return isProtected(itemEntity.level().dimension(), itemEntity.getX(), itemEntity.getY(), itemEntity.getZ());
    }

    public static int activeCount(ResourceKey<Level> dimension) {
        Map<BlockPos, AABB> fields = ACTIVE_FIELDS.get(dimension);
        return fields == null ? 0 : fields.size();
    }

    public static void clearDimension(ResourceKey<Level> dimension) {
        if (dimension != null) {
            ACTIVE_FIELDS.remove(dimension);
        }
    }

    public static void clearAll() {
        ACTIVE_FIELDS.clear();
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level && !level.isClientSide()) {
            clearDimension(level.dimension());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clearAll();
    }
}
