package com.stackultra.essentials.content.tape;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/**
 * Immutable Brass Tape Measure state stored as a data component: up to two corner positions plus the
 * dimension they were recorded in. Pure data/logic (no client classes) so it is dedicated-server safe
 * and unit-testable. Invariant: {@code posB} is only present when {@code posA} is present.
 */
public record TapeMeasureData(Optional<BlockPos> posA, Optional<BlockPos> posB, Optional<ResourceLocation> dimension) {

    public static final TapeMeasureData EMPTY = new TapeMeasureData(Optional.empty(), Optional.empty(), Optional.empty());

    public static final Codec<TapeMeasureData> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.optionalFieldOf("pos_a").forGetter(TapeMeasureData::posA),
            BlockPos.CODEC.optionalFieldOf("pos_b").forGetter(TapeMeasureData::posB),
            ResourceLocation.CODEC.optionalFieldOf("dimension").forGetter(TapeMeasureData::dimension)
    ).apply(i, TapeMeasureData::of));

    public static final StreamCodec<RegistryFriendlyByteBuf, TapeMeasureData> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), TapeMeasureData::posA,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), TapeMeasureData::posB,
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), TapeMeasureData::dimension,
            TapeMeasureData::of);

    /** Normalizing factory: a measurement without point A is always empty. */
    public static TapeMeasureData of(Optional<BlockPos> a, Optional<BlockPos> b, Optional<ResourceLocation> dim) {
        if (a.isEmpty())
            return EMPTY;
        return new TapeMeasureData(a.map(BlockPos::immutable), b.map(BlockPos::immutable), dim);
    }

    public static TapeMeasureData start(BlockPos a, ResourceLocation dim) {
        return of(Optional.of(a), Optional.empty(), Optional.of(dim));
    }

    public TapeMeasureData withB(BlockPos b) {
        return of(posA, Optional.of(b), dimension);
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
     * (sets A), false if it completes the current one (sets B).
     */
    public boolean clickStartsNew(ResourceLocation currentDim) {
        return posA.isEmpty() || posB.isPresent() || !isInDimension(currentDim);
    }

    /** The completed measurement, if both points are set. */
    public Optional<Measurement> measurement() {
        if (!isComplete())
            return Optional.empty();
        return Optional.of(new Measurement(posA.get(), posB.get()));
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
}
