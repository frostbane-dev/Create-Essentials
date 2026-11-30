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
}
