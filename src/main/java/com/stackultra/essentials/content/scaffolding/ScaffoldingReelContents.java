package com.stackultra.essentials.content.scaffolding;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Immutable contents of a Scaffolding Reel: a single scaffolding item id plus a count.
 * Pure data/logic (no client classes, no registry access) so it is safe on dedicated servers
 * and trivially unit-testable. Invariant: type is present iff count &gt; 0.
 */
public record ScaffoldingReelContents(Optional<ResourceLocation> blockId, int count) {

    public static final int MAX_CAPACITY = 256;
    public static final int MAX_EXTRACT = 64;
    public static final int MAX_RETRIEVE = 64;

    public static final ScaffoldingReelContents EMPTY = new ScaffoldingReelContents(Optional.empty(), 0);

    /** Scaffolding types the reel accepts. All of these blocks extend vanilla's ScaffoldingBlock. */
    public static final Set<ResourceLocation> VALID_IDS = Set.of(
            ResourceLocation.withDefaultNamespace("scaffolding"),
            ResourceLocation.fromNamespaceAndPath("create", "andesite_scaffolding"),
            ResourceLocation.fromNamespaceAndPath("create", "brass_scaffolding"),
            ResourceLocation.fromNamespaceAndPath("create", "copper_scaffolding"));

    public static final Codec<ScaffoldingReelContents> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.optionalFieldOf("block_id").forGetter(ScaffoldingReelContents::blockId),
            Codec.intRange(0, MAX_CAPACITY).optionalFieldOf("count", 0).forGetter(ScaffoldingReelContents::count)
    ).apply(i, ScaffoldingReelContents::of));

    public static final StreamCodec<RegistryFriendlyByteBuf, ScaffoldingReelContents> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), ScaffoldingReelContents::blockId,
            ByteBufCodecs.VAR_INT, ScaffoldingReelContents::count,
            ScaffoldingReelContents::of);

    /** Normalizing factory: clamps count, and clears type when empty / drops count when typeless. */
    public static ScaffoldingReelContents of(Optional<ResourceLocation> id, int count) {
        int c = Math.max(0, Math.min(MAX_CAPACITY, count));
        if (c == 0 || id.isEmpty() || !VALID_IDS.contains(id.get()))
            return EMPTY;
        return new ScaffoldingReelContents(id, c);
    }

    public static boolean isValidId(ResourceLocation id) {
        return id != null && VALID_IDS.contains(id);
    }

    public boolean isEmpty() {
        return count <= 0;
    }

    public int remaining() {
        return MAX_CAPACITY - count;
    }

    /** True if the given scaffolding type can be added (valid type and matches stored type, or reel empty). */
    public boolean canAccept(ResourceLocation id) {
        if (!isValidId(id))
            return false;
        return isEmpty() || blockId.get().equals(id);
    }

    /** How many of {@code id} (up to {@code wanted}) can be inserted. */
    public int insertable(ResourceLocation id, int wanted) {
        if (wanted <= 0 || !canAccept(id))
            return 0;
        return Math.min(wanted, remaining());
    }

    /** Returns contents after inserting {@code amount} (clamped to capacity). */
    public ScaffoldingReelContents with(ResourceLocation id, int amount) {
        int n = insertable(id, amount);
        if (n == 0)
            return this;
        return new ScaffoldingReelContents(Optional.of(id), count + n);
    }

    /** Returns contents after removing up to {@code amount}; clears type when reaching zero. */
    public ScaffoldingReelContents without(int amount) {
        int n = Math.max(0, Math.min(amount, count));
        return of(blockId, count - n);
    }

    public int extractable() {
        return Math.min(MAX_EXTRACT, count);
    }

    /** Maximum blocks a single instant retrieval may take given the current count. */
    public int retrievalCap() {
        return Math.max(0, Math.min(MAX_RETRIEVE, remaining()));
    }

    /**
     * Bounded 6-neighbour BFS. {@code accept} decides whether a position is collectable
     * (e.g. same block type and interaction allowed). Stops as soon as {@code limit} positions are collected.
     */
    public static List<BlockPos> collect(BlockPos start, int limit, Predicate<BlockPos> accept) {
        List<BlockPos> result = new ArrayList<>();
        if (limit <= 0 || !accept.test(start))
            return result;
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos s = start.immutable();
        seen.add(s);
        queue.add(s);
        while (!queue.isEmpty() && result.size() < limit) {
            BlockPos cur = queue.poll();
            result.add(cur);
            if (result.size() >= limit)
                break;
            for (Direction d : Direction.values()) {
                BlockPos n = cur.relative(d);
                if (seen.add(n) && accept.test(n))
                    queue.add(n);
            }
        }
        return result;
    }
}
