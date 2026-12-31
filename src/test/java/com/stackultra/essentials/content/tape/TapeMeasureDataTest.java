package com.stackultra.essentials.content.tape;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TapeMeasureDataTest {
    private static final ResourceLocation OVERWORLD = ResourceLocation.withDefaultNamespace("overworld");
    private static final ResourceLocation NETHER = ResourceLocation.withDefaultNamespace("the_nether");

    private static TapeMeasureData.Measurement m(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new TapeMeasureData.Measurement(new BlockPos(x1, y1, z1), new BlockPos(x2, y2, z2));
    }

    @Test
    void sameBlockIsOneByOneByOne() {
        TapeMeasureData.Measurement s = m(5, 64, -3, 5, 64, -3);
        assertEquals(1, s.width());
        assertEquals(1, s.height());
        assertEquals(1, s.depth());
        assertEquals(1L, s.volume());
        assertEquals("1 \u00D7 1 \u00D7 1", s.sizeString());
        assertEquals(new BlockPos(5, 64, -3), s.centerMin());
        assertEquals(new BlockPos(5, 64, -3), s.centerMax());
    }

    @Test
    void dimensionsAreInclusiveAndOrderIndependent() {
        TapeMeasureData.Measurement a = m(0, 0, 0, 4, 2, 9);
        TapeMeasureData.Measurement b = m(4, 2, 9, 0, 0, 0);
        TapeMeasureData.Measurement c = m(4, 0, 9, 0, 2, 0);
        for (TapeMeasureData.Measurement x : new TapeMeasureData.Measurement[]{a, b, c}) {
            assertEquals(5, x.width());
            assertEquals(3, x.height());
            assertEquals(10, x.depth());
            assertEquals(150L, x.volume());
            assertEquals(new BlockPos(0, 0, 0), x.min());
            assertEquals(new BlockPos(4, 2, 9), x.max());
        }
    }

    @Test
    void negativeCoordinates() {
        TapeMeasureData.Measurement x = m(-10, -64, -1, -6, -60, 1);
        assertEquals(5, x.width());
        assertEquals(5, x.height());
        assertEquals(3, x.depth());
        assertEquals(75L, x.volume());
        assertEquals(new BlockPos(-8, -62, 0), x.centerMin());
        assertEquals(new BlockPos(-8, -62, 0), x.centerMax());
    }

    @Test
    void volumeDoesNotOverflow() {
        TapeMeasureData.Measurement x = m(0, -64, 0, 99_999, 319, 99_999);
        assertEquals(100_000L * 384L * 100_000L, x.volume());
    }

    @Test
    void oddAxesHaveSingleCenterBlock() {
        TapeMeasureData.Measurement x = m(0, 0, 0, 6, 4, 2); // 7 x 5 x 3
        assertEquals(new BlockPos(3, 2, 1), x.centerMin());
        assertEquals(new BlockPos(3, 2, 1), x.centerMax());
        assertEquals("3, 2, 1", x.centerString());
    }

    @Test
    void evenAxesHaveTwoCenterBlocks() {
        TapeMeasureData.Measurement x = m(10, 0, -4, 13, 1, 1); // 4 x 2 x 6
        assertEquals(new BlockPos(11, 0, -2), x.centerMin());
        assertEquals(new BlockPos(12, 1, -1), x.centerMax());
        assertEquals("11\u201312, 0\u20131, -2\u2013-1", x.centerString());
    }

    @Test
    void mixedOddAndEvenAxes() {
        TapeMeasureData.Measurement x = m(0, 0, 0, 4, 3, 0); // 5 x 4 x 1
        assertEquals(new BlockPos(2, 1, 0), x.centerMin());
        assertEquals(new BlockPos(2, 2, 0), x.centerMax());
        assertEquals("5 \u00D7 4 \u00D7 1", x.sizeString());
        assertEquals(20L, x.volume());
    }

    @Test
    void clickStateMachine() {
        TapeMeasureData empty = TapeMeasureData.EMPTY;
        assertTrue(empty.isEmpty());
        assertTrue(empty.clickStartsNew(OVERWORLD));
        assertTrue(empty.measurement().isEmpty());

        TapeMeasureData a = TapeMeasureData.start(new BlockPos(1, 2, 3), OVERWORLD);
        assertFalse(a.isEmpty());
        assertFalse(a.isComplete());
        assertFalse(a.clickStartsNew(OVERWORLD));
        assertTrue(a.clickStartsNew(NETHER), "different dimension restarts");

        TapeMeasureData ab = a.withB(new BlockPos(3, 2, 1));
        assertTrue(ab.isComplete());
        assertTrue(ab.clickStartsNew(OVERWORLD), "complete measurement restarts");
        assertEquals(9L, ab.measurement().orElseThrow().volume());
    }

    @Test
    void factoryNormalizesMissingPointA() {
        TapeMeasureData d = TapeMeasureData.of(Optional.empty(), Optional.of(BlockPos.ZERO), Optional.of(OVERWORLD));
        assertSame(TapeMeasureData.EMPTY, d);
    }

    @Test
    void modeCyclingAndClearingPreserveModeCleanly() {
        TapeMeasureData box = TapeMeasureData.EMPTY;
        assertEquals(TapeMeasureData.Mode.BOX, box.mode());
        assertTrue(box.isDefault());

        TapeMeasureData circle = box.cycleMode();
        assertEquals(TapeMeasureData.Mode.CIRCLE, circle.mode());
        assertTrue(circle.isEmpty());
        assertFalse(circle.isDefault());

        TapeMeasureData started = circle.withStart(new BlockPos(10, 64, 10), OVERWORLD);
        assertEquals(TapeMeasureData.Mode.CIRCLE, started.mode());
        assertFalse(started.isEmpty());
        assertFalse(started.isComplete());

        TapeMeasureData done = started.withB(new BlockPos(13, 70, 14));
        assertEquals(TapeMeasureData.Mode.CIRCLE, done.mode());
        assertTrue(done.isComplete());
        assertTrue(done.measurement().isEmpty(), "circle mode must not return cuboid measurement");

        TapeMeasureData.CircleMeasurement c = done.circleMeasurement().orElseThrow();
        assertEquals(new BlockPos(10, 64, 10), c.center());
        assertEquals(5, c.radius(), "3-4-5 horizontal triangle yields radius 5");
        assertEquals(11, c.diameter());

        TapeMeasureData cleared = done.cleared();
        assertEquals(TapeMeasureData.Mode.CIRCLE, cleared.mode(), "clearing must preserve active mode");
        assertTrue(cleared.isEmpty());

        TapeMeasureData backToBox = cleared.cycleMode();
        assertSame(TapeMeasureData.EMPTY, backToBox);
    }

    @Test
    void voxelCircleOutlineMatchesStandardMinecraftCirclesAndSymmetry() {
        // Radius 0 -> single center block
        TapeMeasureData.CircleMeasurement r0 = new TapeMeasureData.CircleMeasurement(new BlockPos(4, 70, -2), 0);
        assertEquals(1, r0.diameter());
        assertEquals(java.util.List.of(new BlockPos(4, 70, -2)), r0.outlineBlocks());

        // Radius 2 (diameter 5) -> classic 12-block Minecraft circle
        TapeMeasureData.CircleMeasurement r2 = new TapeMeasureData.CircleMeasurement(BlockPos.ZERO, 2);
        assertEquals(5, r2.diameter());
        assertEquals(12, r2.blockCount());

        // Radius 3 (diameter 7) -> classic 16-block Minecraft circle
        TapeMeasureData.CircleMeasurement r3 = new TapeMeasureData.CircleMeasurement(BlockPos.ZERO, 3);
        assertEquals(7, r3.diameter());
        assertEquals(16, r3.blockCount());

        // Radius 5 (diameter 11) -> 28-block circle, all on center Y, 8-way symmetric, no duplicates
        BlockPos center = new BlockPos(12, 80, -7);
        TapeMeasureData.CircleMeasurement r5 = new TapeMeasureData.CircleMeasurement(center, 5);
        assertEquals(11, r5.diameter());
        java.util.List<BlockPos> blocks = r5.outlineBlocks();
        assertEquals(28, blocks.size());
        java.util.Set<BlockPos> set = new java.util.HashSet<>(blocks);
        assertEquals(blocks.size(), set.size(), "outline must not contain duplicates");
        for (BlockPos p : blocks) {
            assertEquals(center.getY(), p.getY(), "all circle blocks must lie on center Y");
            int dx = p.getX() - center.getX();
            int dz = p.getZ() - center.getZ();
            assertTrue(set.contains(new BlockPos(center.getX() - dx, center.getY(), center.getZ() + dz)));
            assertTrue(set.contains(new BlockPos(center.getX() + dx, center.getY(), center.getZ() - dz)));
            assertTrue(set.contains(new BlockPos(center.getX() + dz, center.getY(), center.getZ() + dx)));
        }
    }

    @Test
    void circleRadiusIsClampedToMax() {
        TapeMeasureData.CircleMeasurement huge =
                TapeMeasureData.CircleMeasurement.fromPoints(BlockPos.ZERO, new BlockPos(500, 0, 500));
        assertEquals(TapeMeasureData.CircleMeasurement.MAX_RADIUS, huge.radius());
        assertEquals(TapeMeasureData.CircleMeasurement.MAX_RADIUS * 2 + 1, huge.diameter());
        assertTrue(huge.blockCount() > 0);
    }
}
