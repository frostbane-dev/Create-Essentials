package com.stackultra.essentials.content.tape;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable Brass Tape Measure state stored as a data component: active measurement mode, up to two
 * positions, and the dimension they were recorded in. Pure data/logic (no client classes) so it is
 * dedicated-server safe and unit-testable. Invariant: {@code posB} is only present when {@code posA}
 * is present.
 */
public record TapeMeasureData(
        Mode mode,
        Optional<BlockPos> posA,
        Optional<BlockPos> posB,
        Optional<ResourceLocation> dimension
) {

    public enum Mode implements StringRepresentable {
        BOX("box"),
        CIRCLE("circle");

        public static final Codec<Mode> CODEC = StringRepresentable.fromEnum(Mode::values);
        public static final StreamCodec<ByteBuf, Mode> STREAM_CODEC = ByteBufCodecs.idMapper(
                id -> values()[Math.floorMod(id, values().length)],
                Mode::ordinal);

        private final String serializedName;

        Mode(String serializedName) {
            this.serializedName = serializedName;
        }

        @Override
        public String getSerializedName() {
            return serializedName;
        }

        public Mode next() {
            return this == BOX ? CIRCLE : BOX;
        }
    }

    public static final TapeMeasureData EMPTY =
            new TapeMeasureData(Mode.BOX, Optional.empty(), Optional.empty(), Optional.empty());

    public static final Codec<TapeMeasureData> CODEC = RecordCodecBuilder.create(i -> i.group(
            Mode.CODEC.optionalFieldOf("mode", Mode.BOX).forGetter(TapeMeasureData::mode),
            BlockPos.CODEC.optionalFieldOf("pos_a").forGetter(TapeMeasureData::posA),
            BlockPos.CODEC.optionalFieldOf("pos_b").forGetter(TapeMeasureData::posB),
            ResourceLocation.CODEC.optionalFieldOf("dimension").forGetter(TapeMeasureData::dimension)
    ).apply(i, TapeMeasureData::of));

    public static final StreamCodec<RegistryFriendlyByteBuf, TapeMeasureData> STREAM_CODEC = StreamCodec.composite(
            Mode.STREAM_CODEC, TapeMeasureData::mode,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), TapeMeasureData::posA,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), TapeMeasureData::posB,
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), TapeMeasureData::dimension,
            TapeMeasureData::of);

    /** Normalizing factory defaulting to {@link Mode#BOX}. */
    public static TapeMeasureData of(Optional<BlockPos> a, Optional<BlockPos> b, Optional<ResourceLocation> dim) {
        return of(Mode.BOX, a, b, dim);
    }

    /** Normalizing factory: a measurement without point A has no points or dimension. */
    public static TapeMeasureData of(
            Mode mode,
            Optional<BlockPos> a,
            Optional<BlockPos> b,
            Optional<ResourceLocation> dim
    ) {
        Mode resolvedMode = mode == null ? Mode.BOX : mode;
        if (a.isEmpty()) {
            return resolvedMode == Mode.BOX
                    ? EMPTY
                    : new TapeMeasureData(resolvedMode, Optional.empty(), Optional.empty(), Optional.empty());
        }
        return new TapeMeasureData(resolvedMode, a.map(BlockPos::immutable), b.map(BlockPos::immutable), dim);
    }

    public static TapeMeasureData start(BlockPos a, ResourceLocation dim) {
        return of(Mode.BOX, Optional.of(a), Optional.empty(), Optional.of(dim));
    }

    public TapeMeasureData withStart(BlockPos a, ResourceLocation dim) {
        return of(mode, Optional.of(a), Optional.empty(), Optional.of(dim));
    }

    public TapeMeasureData withB(BlockPos b) {
        return of(mode, posA, Optional.of(b), dimension);
    }

    /** Clears recorded points while preserving the active mode. */
    public TapeMeasureData cleared() {
        return of(mode, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Switches mode and clears any recorded points. */
    public TapeMeasureData withMode(Mode newMode) {
        return of(newMode, Optional.empty(), Optional.empty(), Optional.empty());
    }

    public TapeMeasureData cycleMode() {
        return withMode(mode.next());
    }

    public boolean isDefault() {
        return mode == Mode.BOX && posA.isEmpty();
    }

    public boolean isEmpty() {
        return posA.isEmpty();
    }

    public boolean isComplete() {
        return posA.isPresent() && posB.isPresent();
    }

    public boolean isInDimension(ResourceLocation dim) {
        return dimension.isPresent() && dimension.get().equals(dim);
    }

    /**
     * Decides what a (non-sneaking) click should do: true if the click starts a new measurement
     * (sets A / center), false if it completes the current one (sets B / radius).
     */
    public boolean clickStartsNew(ResourceLocation currentDim) {
        return posA.isEmpty() || posB.isPresent() || !isInDimension(currentDim);
    }

    /** The completed cuboid measurement, if in {@link Mode#BOX} and both points are set. */
    public Optional<Measurement> measurement() {
        if (mode != Mode.BOX || !isComplete())
            return Optional.empty();
        return Optional.of(new Measurement(posA.get(), posB.get()));
    }

    /** The completed circle measurement, if in {@link Mode#CIRCLE} and both points are set. */
    public Optional<CircleMeasurement> circleMeasurement() {
        if (mode != Mode.CIRCLE || !isComplete())
            return Optional.empty();
        return Optional.of(CircleMeasurement.fromPoints(posA.get(), posB.get()));
    }

    /**
     * Inclusive cuboid between two block positions with dimension, volume and center helpers.
     */
    public record Measurement(BlockPos min, BlockPos max) {

        public Measurement(BlockPos min, BlockPos max) {
            this.min = new BlockPos(Math.min(min.getX(), max.getX()), Math.min(min.getY(), max.getY()), Math.min(min.getZ(), max.getZ()));
            this.max = new BlockPos(Math.max(min.getX(), max.getX()), Math.max(min.getY(), max.getY()), Math.max(min.getZ(), max.getZ()));
        }

        /** Length along X (inclusive). */
        public int width() {
            return max.getX() - min.getX() + 1;
        }

        /** Length along Y (inclusive). */
        public int height() {
            return max.getY() - min.getY() + 1;
        }

        /** Length along Z (inclusive). */
        public int depth() {
            return max.getZ() - min.getZ() + 1;
        }

        public long volume() {
            return (long) width() * height() * depth();
        }

        /** Lowest center block: the single center on odd axes, the lower of the two on even axes. */
        public BlockPos centerMin() {
            return new BlockPos(centerLow(min.getX(), width()), centerLow(min.getY(), height()), centerLow(min.getZ(), depth()));
        }

        /** Highest center block: equal to {@link #centerMin()} on odd axes, one higher on even axes. */
        public BlockPos centerMax() {
            return new BlockPos(centerHigh(min.getX(), width()), centerHigh(min.getY(), height()), centerHigh(min.getZ(), depth()));
        }

        /** Human readable center, e.g. {@code "5, 64, 10-11"} (ranges mark even axes with two center blocks). */
        public String centerString() {
            BlockPos lo = centerMin();
            BlockPos hi = centerMax();
            return axis(lo.getX(), hi.getX()) + ", " + axis(lo.getY(), hi.getY()) + ", " + axis(lo.getZ(), hi.getZ());
        }

        public String sizeString() {
            return width() + " \u00D7 " + height() + " \u00D7 " + depth();
        }

        static int centerLow(int start, int length) {
            return start + (length - 1) / 2;
        }

        static int centerHigh(int start, int length) {
            return start + length / 2;
        }

        private static String axis(int lo, int hi) {
            return lo == hi ? Integer.toString(lo) : lo + "\u2013" + hi;
        }
    }

    /**
     * Horizontal (X/Z) integer voxel circle guide anchored at {@code center} with clamped {@code radius}.
     * Uses the exact integer distance-threshold disk {@code x^2 + z^2 <= r^2 + r} (equivalent to
     * {@code sqrt(x^2 + z^2) <= r + 0.5}) and extracts its 1-block-thick 8-way symmetric boundary,
     * matching standard Minecraft building circles 1:1.
     */
    public record CircleMeasurement(BlockPos center, int radius) {

        public static final int MAX_RADIUS = 64;

        public CircleMeasurement(BlockPos center, int radius) {
            this.center = center.immutable();
            this.radius = Math.max(0, Math.min(MAX_RADIUS, radius));
        }

        public static CircleMeasurement fromPoints(BlockPos center, BlockPos edge) {
            int dx = edge.getX() - center.getX();
            int dz = edge.getZ() - center.getZ();
            int r = (int) Math.round(Math.hypot(dx, dz));
            return new CircleMeasurement(center, r);
        }

        /** Inclusive block diameter ({@code 2 * radius + 1}). */
        public int diameter() {
            return radius * 2 + 1;
        }

        public String centerString() {
            return center.getX() + ", " + center.getY() + ", " + center.getZ();
        }

        /**
         * Computes the 1-block-thick integer voxel outline of this circle in the horizontal plane
         * at {@code center.getY()}. Runs in O(radius) time via 8-way octant symmetry.
         */
        public List<BlockPos> outlineBlocks() {
            if (radius == 0) {
                return List.of(center);
            }
            int cx = center.getX();
            int cy = center.getY();
            int cz = center.getZ();
            long limit = (long) radius * radius + radius;

            Set<BlockPos> outline = new LinkedHashSet<>();
            int x = radius;
            for (int z = 0; z <= x; z++) {
                long z2 = (long) z * z;
                while (x > 0 && (long) x * x + z2 > limit) {
                    x--;
                }
                if (x < z) {
                    break;
                }
                for (int px = x; px >= z; px--) {
                    long px2 = (long) px * px;
                    boolean outerX = (long) (px + 1) * (px + 1) + z2 > limit;
                    boolean outerZ = px2 + (long) (z + 1) * (z + 1) > limit;
                    if (!outerX && !outerZ) {
                        break;
                    }
                    addOctants(outline, cx, cy, cz, px, z);
                }
            }
            return new ArrayList<>(outline);
        }

        public int blockCount() {
            return outlineBlocks().size();
        }

        private static void addOctants(Set<BlockPos> out, int cx, int cy, int cz, int x, int z) {
            out.add(new BlockPos(cx + x, cy, cz + z));
            out.add(new BlockPos(cx - x, cy, cz + z));
            out.add(new BlockPos(cx + x, cy, cz - z));
            out.add(new BlockPos(cx - x, cy, cz - z));
            out.add(new BlockPos(cx + z, cy, cz + x));
            out.add(new BlockPos(cx - z, cy, cz + x));
            out.add(new BlockPos(cx + z, cy, cz - x));
            out.add(new BlockPos(cx - z, cy, cz - x));
        }
    }
}
