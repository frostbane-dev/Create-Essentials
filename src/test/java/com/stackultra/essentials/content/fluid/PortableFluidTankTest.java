package com.stackultra.essentials.content.fluid;

import com.mojang.serialization.DataResult;
import com.stackultra.essentials.registry.AllDataComponents;
import com.stackultra.essentials.registry.AllItems;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortableFluidTankTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static PortableFluidTankItem tankItem() {
        return AllItems.PORTABLE_FLUID_TANK.get();
    }

    private static ItemStack newTank() {
        return new ItemStack(tankItem());
    }

    @Test
    void capacityAndStackSizeMatchSpec() {
        ItemStack stack = newTank();
        assertEquals(8_000, PortableFluidTankItem.CAPACITY);
        assertEquals(1, stack.getMaxStackSize());
        assertTrue(PortableFluidTankItem.getFluid(stack).isEmpty());
        assertEquals(0, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(8_000, PortableFluidTankItem.getRemainingCapacity(stack));

        IFluidHandlerItem cap = stack.getCapability(Capabilities.FluidHandler.ITEM);
        assertNotNull(cap, "Capabilities.FluidHandler.ITEM must be registered for Portable Fluid Tank");
        assertEquals(8_000, cap.getTankCapacity(0));
    }

    @Test
    void fluidHandlerFillDrainAndSingleFluidEnforcement() {
        ItemStack stack = newTank();
        IFluidHandlerItem handler = stack.getCapability(Capabilities.FluidHandler.ITEM);
        assertNotNull(handler);

        assertEquals(1, handler.getTanks());
        assertEquals(8_000, handler.getTankCapacity(0));

        // Simulate fill does not mutate
        assertEquals(2_500, handler.fill(new FluidStack(Fluids.WATER, 2_500), IFluidHandler.FluidAction.SIMULATE));
        assertTrue(PortableFluidTankItem.getFluid(stack).isEmpty());

        // Execute fill
        assertEquals(2_500, handler.fill(new FluidStack(Fluids.WATER, 2_500), IFluidHandler.FluidAction.EXECUTE));
        assertEquals(2_500, PortableFluidTankItem.getFluidAmount(stack));
        assertTrue(PortableFluidTankItem.getFluid(stack).getFluid().isSame(Fluids.WATER));

        // Different fluid is rejected while non-empty
        assertEquals(0, handler.fill(new FluidStack(Fluids.LAVA, 1_000), IFluidHandler.FluidAction.EXECUTE));
        assertEquals(2_500, PortableFluidTankItem.getFluidAmount(stack));

        // Fill clamps to 8,000 mB
        assertEquals(5_500, handler.fill(new FluidStack(Fluids.WATER, 10_000), IFluidHandler.FluidAction.EXECUTE));
        assertEquals(8_000, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(0, PortableFluidTankItem.getRemainingCapacity(stack));

        // Drain wrong fluid fails
        assertTrue(handler.drain(new FluidStack(Fluids.LAVA, 1_000), IFluidHandler.FluidAction.EXECUTE).isEmpty());

        // Drain all clears component cleanly
        FluidStack drained = handler.drain(8_000, IFluidHandler.FluidAction.EXECUTE);
        assertEquals(8_000, drained.getAmount());
        assertTrue(PortableFluidTankItem.getFluid(stack).isEmpty());
        assertNull(stack.get(AllDataComponents.FLUID_CONTENT));

        // Once empty, accepts a different fluid
        assertEquals(1_000, handler.fill(new FluidStack(Fluids.LAVA, 1_000), IFluidHandler.FluidAction.EXECUTE));
        assertTrue(PortableFluidTankItem.getFluid(stack).getFluid().isSame(Fluids.LAVA));
    }

    @Test
    void dataComponentCodecRoundTripPreservesFluidAndExactAmount() {
        SimpleFluidContent original = SimpleFluidContent.copyOf(new FluidStack(Fluids.LAVA, 3_456));
        DataResult<Tag> encoded = SimpleFluidContent.CODEC.encodeStart(NbtOps.INSTANCE, original);
        assertTrue(encoded.isSuccess(), () -> "Encode failed: " + encoded.error());

        DataResult<SimpleFluidContent> decoded = SimpleFluidContent.CODEC.parse(NbtOps.INSTANCE, encoded.getOrThrow());
        assertTrue(decoded.isSuccess(), () -> "Decode failed: " + decoded.error());

        FluidStack restored = decoded.getOrThrow().copy();
        assertTrue(restored.getFluid().isSame(Fluids.LAVA));
        assertEquals(3_456, restored.getAmount());
    }

    @Test
    void transferToTargetAndDrainFromTargetRespectIncrementsAndCreativeMode() {
        ItemStack stack = newTank();
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, 2_300));
        FluidTank target = new FluidTank(4_000);

        // Survival transfer: 1,000 mB moved
        FluidStack moved = PortableFluidTankItem.transferToTarget(stack, target, 1_000, false);
        assertEquals(1_000, moved.getAmount());
        assertEquals(1_300, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(1_000, target.getFluidAmount());

        // Creative transfer: target fills without depleting tank
        FluidStack creativeMoved = PortableFluidTankItem.transferToTarget(stack, target, 1_000, true);
        assertEquals(1_000, creativeMoved.getAmount());
        assertEquals(1_300, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(2_000, target.getFluidAmount());

        // Drain from target back into tank
        FluidStack extracted = PortableFluidTankItem.drainFromTarget(stack, target, 1_000);
        assertEquals(1_000, extracted.getAmount());
        assertEquals(2_300, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(1_000, target.getFluidAmount());
    }

    @Test
    void drainFromMultiFluidTargetMatchesStoredFluid() {
        ItemStack stack = newTank();
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.LAVA, 1_000));

        // Simulated multi-tank handler (like a Create Basin holding both water and lava)
        FluidTank waterTank = new FluidTank(4_000);
        waterTank.setFluid(new FluidStack(Fluids.WATER, 2_000));
        FluidTank lavaTank = new FluidTank(4_000);
        lavaTank.setFluid(new FluidStack(Fluids.LAVA, 2_000));

        IFluidHandler multiHandler = new IFluidHandler() {
            @Override
            public int getTanks() {
                return 2;
            }

            @Override
            public FluidStack getFluidInTank(int tank) {
                return tank == 0 ? waterTank.getFluid() : lavaTank.getFluid();
            }

            @Override
            public int getTankCapacity(int tank) {
                return 4_000;
            }

            @Override
            public boolean isFluidValid(int tank, FluidStack fluid) {
                return true;
            }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                return 0;
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                FluidStack fromWater = waterTank.drain(resource, action);
                if (!fromWater.isEmpty())
                    return fromWater;
                return lavaTank.drain(resource, action);
            }

            @Override
            public FluidStack drain(int maxDrain, FluidAction action) {
                FluidStack fromWater = waterTank.drain(maxDrain, action);
                if (!fromWater.isEmpty())
                    return fromWater;
                return lavaTank.drain(maxDrain, action);
            }
        };

        FluidStack extracted = PortableFluidTankItem.drainFromTarget(stack, multiHandler, 1_000);
        assertEquals(1_000, extracted.getAmount());
        assertTrue(extracted.getFluid().isSame(Fluids.LAVA));
        assertEquals(2_000, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(2_000, waterTank.getFluidAmount());
        assertEquals(1_000, lavaTank.getFluidAmount());
    }

    @Test
    void itemBarVisibilityWidthAndServerSafeFluidColors() {
        ItemStack stack = newTank();
        assertFalse(tankItem().isBarVisible(stack));
        assertEquals(0, tankItem().getBarWidth(stack));

        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, 100));
        assertTrue(tankItem().isBarVisible(stack));
        assertEquals(1, tankItem().getBarWidth(stack));
        assertEquals(0x3F76E4, tankItem().getBarColor(stack));

        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.LAVA, 4_000));
        assertEquals(7, tankItem().getBarWidth(stack));
        assertEquals(0xE85A19, tankItem().getBarColor(stack));

        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.LAVA, 8_000));
        assertEquals(13, tankItem().getBarWidth(stack));
    }

    @Test
    void unifiedFluidHandlerInteractionExtractsWhenEmptyPoursWhenFilledAndExtractsOnSneak() {
        ItemStack stack = newTank();
        FluidTank createTank = new FluidTank(8_000);
        createTank.setFluid(new FluidStack(Fluids.WATER, 4_000));

        // 1. Normal Right-Click with empty portable tank extracts 1,000 mB (vanilla bucket-like)
        PortableFluidTankItem.BlockTransferResult emptyClick =
                PortableFluidTankItem.interactWithFluidHandler(stack, createTank, 1_000, false, false);
        assertTrue(emptyClick.succeeded());
        assertEquals(PortableFluidTankItem.TransferDirection.FROM_TARGET, emptyClick.direction());
        assertEquals(1_000, emptyClick.moved().getAmount());
        assertEquals(1_000, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(3_000, createTank.getFluidAmount());

        // 2. Normal Right-Click with non-empty portable tank pours 1,000 mB into target tank
        PortableFluidTankItem.BlockTransferResult pourClick =
                PortableFluidTankItem.interactWithFluidHandler(stack, createTank, 1_000, false, false);
        assertTrue(pourClick.succeeded());
        assertEquals(PortableFluidTankItem.TransferDirection.TO_TARGET, pourClick.direction());
        assertEquals(1_000, pourClick.moved().getAmount());
        assertEquals(0, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(4_000, createTank.getFluidAmount());

        // 3. Sneak + Right-Click always extracts 1,000 mB of matching fluid even when non-empty
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, 2_000));
        PortableFluidTankItem.BlockTransferResult sneakClick =
                PortableFluidTankItem.interactWithFluidHandler(stack, createTank, 1_000, true, false);
        assertTrue(sneakClick.succeeded());
        assertEquals(PortableFluidTankItem.TransferDirection.FROM_TARGET, sneakClick.direction());
        assertEquals(3_000, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(3_000, createTank.getFluidAmount());

        // 4. Normal Right-Click against a FULL tank with matching fluid falls back to extracting 1,000 mB
        createTank.setFluid(new FluidStack(Fluids.WATER, 8_000));
        PortableFluidTankItem.BlockTransferResult fullTargetClick =
                PortableFluidTankItem.interactWithFluidHandler(stack, createTank, 1_000, false, false);
        assertTrue(fullTargetClick.succeeded());
        assertEquals(PortableFluidTankItem.TransferDirection.FROM_TARGET, fullTargetClick.direction());
        assertEquals(4_000, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(7_000, createTank.getFluidAmount());
    }

    @Test
    void fluidUtilCompatibilitySupportsEmptyAndFillTransfersLikeVanillaBucket() {
        ItemStack stack = newTank();
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.LAVA, 3_000));
        FluidTank drainOrTank = new FluidTank(1_500);

        // Emptying up to 1,000 mB via NeoForge FluidUtil (used by FluidUtil.interactWithFluidHandler)
        var emptyResult = net.neoforged.neoforge.fluids.FluidUtil.tryEmptyContainer(stack, drainOrTank, 1_000, null, true);
        assertTrue(emptyResult.isSuccess());
        assertEquals(1_000, drainOrTank.getFluidAmount());
        assertEquals(2_000, PortableFluidTankItem.getFluidAmount(emptyResult.getResult()));

        // Partial pour when Item Drain only has 500 mB remaining capacity
        var partialEmpty = net.neoforged.neoforge.fluids.FluidUtil.tryEmptyContainer(emptyResult.getResult(), drainOrTank, 1_000, null, true);
        assertTrue(partialEmpty.isSuccess());
        assertEquals(1_500, drainOrTank.getFluidAmount());
        assertEquals(1_500, PortableFluidTankItem.getFluidAmount(partialEmpty.getResult()));

        // Filling back via NeoForge FluidUtil
        var fillResult = net.neoforged.neoforge.fluids.FluidUtil.tryFillContainer(partialEmpty.getResult(), drainOrTank, 1_000, null, true);
        assertTrue(fillResult.isSuccess());
        assertEquals(500, drainOrTank.getFluidAmount());
        assertEquals(2_500, PortableFluidTankItem.getFluidAmount(fillResult.getResult()));
    }

    @Test
    void steppedFillLevelPropertyCoversZeroThroughEightThousandMb() {
        ItemStack stack = newTank();
        assertEquals(0.0F, PortableFluidTankItem.getFillLevelProperty(stack));

        // Any positive amount up to 1,000 mB maps to step 1 (0.125)
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, 1));
        assertEquals(0.125F, PortableFluidTankItem.getFillLevelProperty(stack));
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, 1_000));
        assertEquals(0.125F, PortableFluidTankItem.getFillLevelProperty(stack));

        // Exact 1,000 mB bucket steps from 2,000 to 8,000 mB
        for (int bucket = 2; bucket <= 8; bucket++) {
            PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, bucket * 1_000));
            assertEquals(bucket / 8.0F, PortableFluidTankItem.getFillLevelProperty(stack), 1e-6F,
                    "Expected fill level " + (bucket / 8.0F) + " for " + (bucket * 1_000) + " mB");
        }

        // Clearing fluid returns 0.0
        PortableFluidTankItem.setFluid(stack, FluidStack.EMPTY);
        assertEquals(0.0F, PortableFluidTankItem.getFillLevelProperty(stack));
    }

    @Test
    void createFluidTankDirectInteractionIsBlockedWhileOtherFluidBlocksRemainAllowed() {
        var fluidTankState = com.simibubi.create.AllBlocks.FLUID_TANK.getDefaultState();
        var creativeTankState = com.simibubi.create.AllBlocks.CREATIVE_FLUID_TANK.getDefaultState();

        // Both regular and creative Create Fluid Tank blocks must be blocked
        assertTrue(PortableFluidTankItem.isCreateFluidTank(fluidTankState, null));
        assertTrue(PortableFluidTankItem.isCreateFluidTank(creativeTankState, null));
        assertTrue(com.simibubi.create.content.fluids.tank.FluidTankBlockEntity.class
                .isAssignableFrom(com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity.class));

        // Other Create fluid blocks and vanilla blocks must NOT be blocked
        assertFalse(PortableFluidTankItem.isCreateFluidTank(com.simibubi.create.AllBlocks.BASIN.getDefaultState(), null));
        assertFalse(PortableFluidTankItem.isCreateFluidTank(com.simibubi.create.AllBlocks.ITEM_DRAIN.getDefaultState(), null));
        assertFalse(PortableFluidTankItem.isCreateFluidTank(com.simibubi.create.AllBlocks.SPOUT.getDefaultState(), null));
        assertFalse(PortableFluidTankItem.isCreateFluidTank(net.minecraft.world.level.block.Blocks.CAULDRON.defaultBlockState(), null));
        assertFalse(PortableFluidTankItem.isCreateFluidTank(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), null));
        assertFalse(PortableFluidTankItem.isCreateFluidTank(null, null));
    }

    @Test
    void drainFromTargetReturnsUnacceptedRemainderToTarget() {
        ItemStack stack = newTank();
        // Leave only 400 mB free space in portable tank
        PortableFluidTankItem.setFluid(stack, new FluidStack(Fluids.WATER, PortableFluidTankItem.CAPACITY - 400));

        FluidTank backing = new FluidTank(4_000);
        backing.setFluid(new FluidStack(Fluids.WATER, 2_000));

        // Misbehaving target handler that drains 1,000 mB on EXECUTE even when 400 mB was requested
        IFluidHandler overDrainingTarget = new IFluidHandler() {
            @Override
            public int getTanks() {
                return 1;
            }

            @Override
            public FluidStack getFluidInTank(int tank) {
                return backing.getFluid();
            }

            @Override
            public int getTankCapacity(int tank) {
                return backing.getCapacity();
            }

            @Override
            public boolean isFluidValid(int tank, FluidStack fluid) {
                return true;
            }

            @Override
            public int fill(FluidStack resource, FluidAction action) {
                return backing.fill(resource, action);
            }

            @Override
            public FluidStack drain(FluidStack resource, FluidAction action) {
                if (action.execute()) {
                    return backing.drain(1_000, FluidAction.EXECUTE);
                }
                return backing.drain(resource, action);
            }

            @Override
            public FluidStack drain(int maxDrain, FluidAction action) {
                if (action.execute()) {
                    return backing.drain(1_000, FluidAction.EXECUTE);
                }
                return backing.drain(maxDrain, action);
            }
        };

        FluidStack moved = PortableFluidTankItem.drainFromTarget(stack, overDrainingTarget, 1_000);
        assertEquals(400, moved.getAmount());
        assertEquals(PortableFluidTankItem.CAPACITY, PortableFluidTankItem.getFluidAmount(stack));
        assertEquals(1_600, backing.getFluidAmount(),
                "Unaccepted 600 mB remainder must be returned back to target handler");
    }

    @Test
    void getFluidColorPreservesPureBlackAndTreatsMinusOneAsUntinted() {
        try {
            // Pure-black fluid (0xFF000000) must be preserved as 0x000000
            PortableFluidTankItem.registerClientColorResolver(fluid -> 0xFF000000);
            assertEquals(0x000000, PortableFluidTankItem.getFluidColor(new FluidStack(Fluids.WATER, 1_000)));

            // -1 (0xFFFFFFFF) is untinted and falls back to known fluid colors
            PortableFluidTankItem.registerClientColorResolver(fluid -> -1);
            assertEquals(0x3F76E4, PortableFluidTankItem.getFluidColor(new FluidStack(Fluids.WATER, 1_000)));
            assertEquals(0xE85A19, PortableFluidTankItem.getFluidColor(new FluidStack(Fluids.LAVA, 1_000)));
        } finally {
            PortableFluidTankItem.registerClientColorResolver(null);
        }
    }

    @Test
    void registrationAndResourcesMatchModIdAndFillModelsExist() {
        assertEquals("createessentials:portable_fluid_tank",
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(tankItem()).toString());
        assertNotNull(PortableFluidTankItem.class.getResource("/assets/createessentials/models/item/portable_fluid_tank.json"));
        assertNotNull(PortableFluidTankItem.class.getResource("/assets/createessentials/textures/item/portable_fluid_tank.png"));
        assertNotNull(PortableFluidTankItem.class.getResource("/data/createessentials/recipe/portable_fluid_tank.json"));
        for (int level = 1; level <= PortableFluidTankItem.FILL_LEVELS; level++) {
            assertNotNull(
                    PortableFluidTankItem.class.getResource(
                            "/assets/createessentials/models/item/portable_fluid_tank_fill_" + level + ".json"),
                    "Missing progressive fill-level item model for level " + level);
        }
    }
}
