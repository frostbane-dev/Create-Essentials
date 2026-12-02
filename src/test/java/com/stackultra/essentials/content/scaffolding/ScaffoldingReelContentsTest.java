package com.stackultra.essentials.content.scaffolding;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ScaffoldingReelContentsTest {
    private static final ResourceLocation VANILLA = ResourceLocation.withDefaultNamespace("scaffolding");
    private static final ResourceLocation BRASS = ResourceLocation.fromNamespaceAndPath("create", "brass_scaffolding");

    @Test
    void emptyHasNoType() {
        assertTrue(ScaffoldingReelContents.EMPTY.isEmpty());
        assertTrue(ScaffoldingReelContents.EMPTY.blockId().isEmpty());
        assertEquals(256, ScaffoldingReelContents.EMPTY.remaining());
    }

    @Test
    void acceptsOnlyValidTypes() {
        assertTrue(ScaffoldingReelContents.EMPTY.canAccept(VANILLA));
        assertTrue(ScaffoldingReelContents.EMPTY.canAccept(ResourceLocation.fromNamespaceAndPath("create", "andesite_scaffolding")));
        assertTrue(ScaffoldingReelContents.EMPTY.canAccept(ResourceLocation.fromNamespaceAndPath("create", "copper_scaffolding")));
        assertFalse(ScaffoldingReelContents.EMPTY.canAccept(ResourceLocation.withDefaultNamespace("stone")));
    }

    @Test
    void onlyOneTypeAtATime() {
        ScaffoldingReelContents c = ScaffoldingReelContents.EMPTY.with(VANILLA, 10);
        assertEquals(10, c.count());
        assertFalse(c.canAccept(BRASS));
        assertSame(c, c.with(BRASS, 5));
        assertTrue(c.canAccept(VANILLA));
    }

    @Test
    void capacityIsClamped() {
        ScaffoldingReelContents c = ScaffoldingReelContents.EMPTY.with(VANILLA, 1000);
        assertEquals(256, c.count());
        assertEquals(0, c.insertable(VANILLA, 5));
        assertEquals(0, c.retrievalCap());
        assertEquals(6, ScaffoldingReelContents.EMPTY.with(VANILLA, 250).insertable(VANILLA, 100));
    }

    @Test
    void typeClearsWhenEmptied() {
        ScaffoldingReelContents c = ScaffoldingReelContents.EMPTY.with(BRASS, 3).without(3);
        assertTrue(c.isEmpty());
        assertTrue(c.blockId().isEmpty());
        assertTrue(c.canAccept(VANILLA));
        assertEquals(0, ScaffoldingReelContents.EMPTY.without(5).count());
    }

    @Test
    void extractCappedAtOneStack() {
        assertEquals(64, ScaffoldingReelContents.EMPTY.with(VANILLA, 200).extractable());
        assertEquals(20, ScaffoldingReelContents.EMPTY.with(VANILLA, 20).extractable());
    }

    @Test
    void normalizationRepairsInvalidData() {
        assertEquals(ScaffoldingReelContents.EMPTY, ScaffoldingReelContents.of(Optional.of(VANILLA), 0));
        assertEquals(ScaffoldingReelContents.EMPTY, ScaffoldingReelContents.of(Optional.empty(), 9));
        assertEquals(ScaffoldingReelContents.EMPTY,
                ScaffoldingReelContents.of(Optional.of(ResourceLocation.withDefaultNamespace("stone")), 9));
        assertEquals(256, ScaffoldingReelContents.of(Optional.of(VANILLA), 999).count());
    }

    @Test
    void retrievalCapRespectsRemainingCapacity() {
        assertEquals(64, ScaffoldingReelContents.EMPTY.retrievalCap());
        assertEquals(64, ScaffoldingReelContents.EMPTY.with(VANILLA, 192).retrievalCap());
        assertEquals(30, ScaffoldingReelContents.EMPTY.with(VANILLA, 226).retrievalCap());
    }

    @Test
    void bfsStopsAtLimitAndOnlyVisitsAccepted() {
        Set<BlockPos> line = new HashSet<>();
        for (int i = 0; i < 100; i++) line.add(new BlockPos(i, 0, 0));
        Set<BlockPos> tested = new HashSet<>();
        List<BlockPos> got = ScaffoldingReelContents.collect(new BlockPos(0, 0, 0), 10, p -> {
            tested.add(p);
            return line.contains(p);
        });
        assertEquals(10, got.size());
        assertEquals(10, new HashSet<>(got).size());
        assertTrue(got.stream().allMatch(line::contains));
        assertTrue(tested.size() <= 1 + 6 * 10);
    }

    @Test
    void bfsRespectsConnectivityAndRejectedStart() {
        Set<BlockPos> blocks = Set.of(new BlockPos(0, 0, 0), new BlockPos(0, 1, 0), new BlockPos(5, 5, 5));
        assertEquals(2, ScaffoldingReelContents.collect(BlockPos.ZERO, 64, blocks::contains).size());
        assertTrue(ScaffoldingReelContents.collect(new BlockPos(9, 9, 9), 64, blocks::contains).isEmpty());
        assertTrue(ScaffoldingReelContents.collect(BlockPos.ZERO, 0, blocks::contains).isEmpty());
    }

    @Test
    void loadFromSlotUsesSafeTakeCreditsOnlyActualExtractedAndMarksSlotChanged() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();

        net.minecraft.world.item.ItemStack reel =
                new net.minecraft.world.item.ItemStack(com.stackultra.essentials.registry.AllItems.SCAFFOLDING_REEL.get());

        // 1. Read-only slot (mayPickup == false): safeTake returns EMPTY, reel must NOT be credited
        net.minecraft.world.SimpleContainer readOnlyContainer = new net.minecraft.world.SimpleContainer(1);
        readOnlyContainer.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SCAFFOLDING, 16));
        boolean[] readOnlyChanged = {false};
        net.minecraft.world.inventory.Slot readOnlySlot = new net.minecraft.world.inventory.Slot(readOnlyContainer, 0, 0, 0) {
            @Override
            public boolean mayPickup(net.minecraft.world.entity.player.Player player) {
                return false;
            }

            @Override
            public void setChanged() {
                super.setChanged();
                readOnlyChanged[0] = true;
            }
        };
        assertEquals(0, ScaffoldingReelItem.loadFromSlot(reel, readOnlySlot, null));
        assertEquals(0, ScaffoldingReelItem.getContents(reel).count());
        assertEquals(16, readOnlySlot.getItem().getCount());
        assertFalse(readOnlyChanged[0]);

        // 2. Partial-take slot (returns only 5 even when 16 requested): reel must credit only 5 and call setChanged
        net.minecraft.world.SimpleContainer partialContainer = new net.minecraft.world.SimpleContainer(1);
        partialContainer.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SCAFFOLDING, 16));
        boolean[] partialChanged = {false};
        net.minecraft.world.inventory.Slot partialSlot = new net.minecraft.world.inventory.Slot(partialContainer, 0, 0, 0) {
            @Override
            public net.minecraft.world.item.ItemStack remove(int amount) {
                return super.remove(Math.min(5, amount));
            }

            @Override
            public void setChanged() {
                super.setChanged();
                partialChanged[0] = true;
            }
        };
        assertEquals(5, ScaffoldingReelItem.loadFromSlot(reel, partialSlot, null));
        assertEquals(5, ScaffoldingReelItem.getContents(reel).count());
        assertEquals(11, partialSlot.getItem().getCount());
        assertTrue(partialChanged[0], "loadFromSlot must call slot.setChanged() after extraction");
    }
}
