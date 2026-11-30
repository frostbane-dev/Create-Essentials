package com.stackultra.essentials.content.demagnetizer;

import com.simibubi.create.api.stress.BlockStressValues;
import com.stackultra.essentials.registry.AllBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DemagnetizingRodTest {

    @AfterEach
    void cleanupTracker() {
        DemagnetizingFieldTracker.clearAll();
    }

    @Test
    void radiusClampingEnforcesTwoToSixteen() {
        assertEquals(2, DemagnetizingFieldTracker.clampRadius(-10));
        assertEquals(2, DemagnetizingFieldTracker.clampRadius(0));
        assertEquals(2, DemagnetizingFieldTracker.clampRadius(1));
        assertEquals(2, DemagnetizingFieldTracker.clampRadius(2));
        assertEquals(6, DemagnetizingFieldTracker.clampRadius(DemagnetizingFieldTracker.DEFAULT_RADIUS));
        assertEquals(16, DemagnetizingFieldTracker.clampRadius(16));
        assertEquals(16, DemagnetizingFieldTracker.clampRadius(17));
        assertEquals(16, DemagnetizingFieldTracker.clampRadius(100));
    }

    @Test
    void speedThresholdRequiresAtLeastSixteenRpmInEitherDirection() {
        assertFalse(DemagnetizingFieldTracker.isSpeedSufficient(0.0F));
        assertFalse(DemagnetizingFieldTracker.isSpeedSufficient(15.99F));
        assertFalse(DemagnetizingFieldTracker.isSpeedSufficient(-15.99F));
        assertTrue(DemagnetizingFieldTracker.isSpeedSufficient(16.0F));
        assertTrue(DemagnetizingFieldTracker.isSpeedSufficient(-16.0F));
        assertTrue(DemagnetizingFieldTracker.isSpeedSufficient(64.0F));
        assertTrue(DemagnetizingFieldTracker.isSpeedSufficient(-256.0F));
    }

    @Test
    void fieldBoundsMatchExactInclusiveCubeAroundOrigin() {
        BlockPos origin = new BlockPos(10, 64, -5);
        AABB bounds = DemagnetizingFieldTracker.computeFieldBounds(origin, 6);

        // min = pos - 6, max = pos + 6 + 1  ->  13x13x13 block cube
        assertEquals(4.0, bounds.minX);
        assertEquals(58.0, bounds.minY);
        assertEquals(-11.0, bounds.minZ);
        assertEquals(17.0, bounds.maxX);
        assertEquals(71.0, bounds.maxY);
        assertEquals(2.0, bounds.maxZ);
        assertEquals(13.0, bounds.getXsize());
        assertEquals(13.0, bounds.getYsize());
        assertEquals(13.0, bounds.getZsize());

        // Clamped out-of-range radii still produce valid bounds
        AABB minBounds = DemagnetizingFieldTracker.computeFieldBounds(BlockPos.ZERO, 0);
        assertEquals(5.0, minBounds.getXsize());
        AABB maxBounds = DemagnetizingFieldTracker.computeFieldBounds(BlockPos.ZERO, 99);
        assertEquals(33.0, maxBounds.getXsize());
    }

    @Test
    void itemInsideFieldChecksBoundaryAndOutsidePositions() {
        BlockPos origin = new BlockPos(0, 10, 0);

        // Center of rod
        assertTrue(DemagnetizingFieldTracker.isPositionInField(origin, 2, 0.5, 10.5, 0.5));
        // Lower inclusive boundary (-2, 8, -2)
        assertTrue(DemagnetizingFieldTracker.isPositionInField(origin, 2, -2.0, 8.0, -2.0));
        // Just inside upper boundary (+3, 13, +3)
        assertTrue(DemagnetizingFieldTracker.isPositionInField(origin, 2, 2.999, 12.999, 2.999));

        // Outside on each axis
        assertFalse(DemagnetizingFieldTracker.isPositionInField(origin, 2, -2.001, 10.5, 0.5));
        assertFalse(DemagnetizingFieldTracker.isPositionInField(origin, 2, 3.0, 10.5, 0.5));
        assertFalse(DemagnetizingFieldTracker.isPositionInField(origin, 2, 0.5, 7.999, 0.5));
        assertFalse(DemagnetizingFieldTracker.isPositionInField(origin, 2, 0.5, 13.0, 0.5));
        assertFalse(DemagnetizingFieldTracker.isPositionInField(origin, 2, 0.5, 10.5, -2.001));
        assertFalse(DemagnetizingFieldTracker.isPositionInField(origin, 2, 0.5, 10.5, 3.0));
    }

    @Test
    void dimensionKeyedTrackerIsolatesDimensionsAndHandlesUpdatesAndRemoval() {
        BlockPos rodPos = new BlockPos(20, 70, 30);

        assertFalse(DemagnetizingFieldTracker.isProtected(Level.OVERWORLD, 20.5, 70.5, 30.5));

        // Activate in Overworld with radius 4
        DemagnetizingFieldTracker.update(Level.OVERWORLD, rodPos, 4, true);
        assertEquals(1, DemagnetizingFieldTracker.activeCount(Level.OVERWORLD));
        assertEquals(0, DemagnetizingFieldTracker.activeCount(Level.NETHER));

        assertTrue(DemagnetizingFieldTracker.isProtected(Level.OVERWORLD, 24.5, 70.5, 30.5));
        assertFalse(DemagnetizingFieldTracker.isProtected(Level.OVERWORLD, 25.5, 70.5, 30.5));
        assertFalse(DemagnetizingFieldTracker.isProtected(Level.NETHER, 20.5, 70.5, 30.5),
                "Active rod in Overworld must not affect items in the Nether");

        // Expand radius to 8
        DemagnetizingFieldTracker.update(Level.OVERWORLD, rodPos, 8, true);
        assertTrue(DemagnetizingFieldTracker.isProtected(Level.OVERWORLD, 28.5, 70.5, 30.5));

        // Deactivate (e.g. unpowered or < 16 RPM)
        DemagnetizingFieldTracker.update(Level.OVERWORLD, rodPos, 8, false);
        assertEquals(0, DemagnetizingFieldTracker.activeCount(Level.OVERWORLD));
        assertFalse(DemagnetizingFieldTracker.isProtected(Level.OVERWORLD, 20.5, 70.5, 30.5));
    }

    @Test
    void registeredBlockExposesSixWayKineticShaftDirectionalShapeAndStressImpact() {
        DemagnetizingRodBlock block = AllBlocks.DEMAGNETIZING_ROD.get();
        assertEquals(Direction.UP, block.defaultBlockState().getValue(DemagnetizingRodBlock.FACING));

        for (Direction facing : Direction.values()) {
            BlockState state = block.defaultBlockState().setValue(DemagnetizingRodBlock.FACING, facing);

            assertEquals(facing.getAxis(), block.getRotationAxis(state),
                    "Rotation axis must match FACING=" + facing);
            for (Direction face : Direction.values()) {
                assertEquals(face == facing.getOpposite(),
                        block.hasShaftTowards(null, BlockPos.ZERO, state, face),
                        "Demagnetizing Rod shaft must connect only on FACING.getOpposite() for FACING=" + facing + " (checked " + face + ")");
            }

            VoxelShape shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            assertNotEquals(Shapes.block(), shape);
            assertFalse(shape.isEmpty());
            assertFalse(state.canOcclude());
            assertEquals(1.0F, state.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), 1e-5F);
            assertTrue(state.propagatesSkylightDown(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
            assertEquals(0, state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        }

        // Verify distinct directional shapes for orthogonal axes
        VoxelShape upShape = block.defaultBlockState().setValue(DemagnetizingRodBlock.FACING, Direction.UP)
                .getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        VoxelShape northShape = block.defaultBlockState().setValue(DemagnetizingRodBlock.FACING, Direction.NORTH)
                .getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        VoxelShape eastShape = block.defaultBlockState().setValue(DemagnetizingRodBlock.FACING, Direction.EAST)
                .getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        assertNotEquals(upShape.bounds(), northShape.bounds());
        assertNotEquals(upShape.bounds(), eastShape.bounds());
        assertNotEquals(northShape.bounds(), eastShape.bounds());

        assertEquals(DemagnetizingRodBlockEntity.STRESS_IMPACT, BlockStressValues.getImpact(block), 1e-5D);
    }
}
