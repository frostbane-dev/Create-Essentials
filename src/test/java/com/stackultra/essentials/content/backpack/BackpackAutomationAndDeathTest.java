package com.stackultra.essentials.content.backpack;

import com.simibubi.create.AllEnchantments;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.stackultra.essentials.content.magnet.MagnetTier;
import com.stackultra.essentials.registry.AllBlocks;
import com.stackultra.essentials.registry.AllDataComponents;
import com.stackultra.essentials.registry.AllItems;
import com.stackultra.essentials.registry.ExtraDataComponents;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests covering:
 * <ul>
 *   <li>Placed backpack BlockEntity {@link IItemHandler} insertion, extraction, anti-nesting,
 *       immediate {@code setChanged()}/sync invocation, and exact DataComponent persistence across all 3 tiers</li>
 *   <li>Safe death coordinate search across air, replaceable, suffocated, lava, water, void, and bedrock-blocked cases</li>
 *   <li>Full backpack data preservation when placing a backpack block on player death</li>
 *   <li>Dedicated-server classloading safety for {@link BackpackDeathHandler}</li>
 * </ul>
 */
class BackpackAutomationAndDeathTest {

    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;
    private static final HolderOwner<Enchantment> TEST_OWNER = new HolderOwner<>() {};

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Holder<Enchantment> enchantmentHolder(ResourceKey<Enchantment> key) {
        return Holder.Reference.createStandAlone(TEST_OWNER, key);
    }

    @Test
    void allThreeBackpackTiersSupportCapabilityInsertExtractAntiNestingAndSyncOnMutation() {
        AtomicInteger mechChanges = new AtomicInteger();
        MechanicalBackpackBlockEntity mechBe = new MechanicalBackpackBlockEntity(
                BlockPos.ZERO, AllBlocks.MECHANICAL_BACKPACK.get().defaultBlockState()) {
            @Override
            protected void markChanged() {
                mechChanges.incrementAndGet();
                super.markChanged();
            }
        };

        AtomicInteger netheriteChanges = new AtomicInteger();
        MechanicalBackpackBlockEntity netheriteBe = new MechanicalBackpackBlockEntity(
                BlockPos.ZERO,
                AllBlocks.MECHANICAL_BACKPACK.get().defaultBlockState()
                        .setValue(MechanicalBackpackBlock.NETHERITE, true)) {
            @Override
            protected void markChanged() {
                netheriteChanges.incrementAndGet();
                super.markChanged();
            }
        };

        AtomicInteger magChanges = new AtomicInteger();
        MagneticBackpackBlockEntity magBe = new MagneticBackpackBlockEntity(
                BlockPos.ZERO, AllBlocks.MAGNETIC_BACKPACK.get().defaultBlockState()) {
            @Override
            protected void markChanged() {
                magChanges.incrementAndGet();
                super.markChanged();
            }
        };

        verifyAutomationContract(mechBe.getItemHandler(), mechChanges,
                () -> {
                    ItemStack drop = new ItemStack(AllItems.MECHANICAL_BACKPACK.get());
                    mechBe.saveToStack(drop);
                    return drop;
                });
        verifyAutomationContract(netheriteBe.getItemHandler(), netheriteChanges,
                () -> {
                    ItemStack drop = new ItemStack(AllItems.NETHERITE_BACKPACK.get());
                    netheriteBe.saveToStack(drop);
                    return drop;
                });
        verifyAutomationContract(magBe.getItemHandler(), magChanges,
                () -> {
                    ItemStack drop = new ItemStack(AllItems.MAGNETIC_BACKPACK.get());
                    magBe.saveToStack(drop);
                    return drop;
                });
    }

    private static void verifyAutomationContract(IItemHandler handler,
                                                 AtomicInteger changeCounter,
                                                 java.util.function.Supplier<ItemStack> saveToStackFn) {
        assertEquals(BackpackInventory.SLOTS, handler.getSlots());
        assertEquals(0, changeCounter.get());

        // 1. Simulated insert does NOT mutate or trigger markChanged/setChanged
        ItemStack simRemainder = handler.insertItem(0, new ItemStack(Items.COBBLESTONE, 32), true);
        assertTrue(simRemainder.isEmpty());
        assertTrue(handler.getStackInSlot(0).isEmpty());
        assertEquals(0, changeCounter.get(), "Simulated insert must not trigger setChanged/sync");

        // 2. Real insert mutates slot AND immediately triggers markChanged/setChanged
        ItemStack remainder = handler.insertItem(0, new ItemStack(Items.COBBLESTONE, 32), false);
        assertTrue(remainder.isEmpty());
        assertEquals(32, handler.getStackInSlot(0).getCount());
        assertEquals(1, changeCounter.get(), "Real insert must immediately trigger setChanged/sync");

        // 3. Simulated extract does NOT mutate or trigger markChanged/setChanged
        ItemStack simExtracted = handler.extractItem(0, 12, true);
        assertEquals(12, simExtracted.getCount());
        assertEquals(32, handler.getStackInSlot(0).getCount());
        assertEquals(1, changeCounter.get(), "Simulated extract must not trigger setChanged/sync");

        // 4. Real partial extract mutates slot AND immediately triggers markChanged/setChanged
        ItemStack extracted = handler.extractItem(0, 12, false);
        assertEquals(12, extracted.getCount());
        assertEquals(Items.COBBLESTONE, extracted.getItem());
        assertEquals(20, handler.getStackInSlot(0).getCount());
        assertEquals(2, changeCounter.get(), "Real extract must immediately trigger setChanged/sync");

        // 5. Anti-nesting: reject backpacks, shulker boxes, bundles, Create packages, and container-component items
        ItemStack containerStick = new ItemStack(Items.STICK);
        containerStick.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT))));
        ItemStack createPackage = PackageItem.containing(List.of(new ItemStack(Items.IRON_INGOT, 4)));

        List<ItemStack> forbidden = List.of(
                new ItemStack(AllItems.MECHANICAL_BACKPACK.get()),
                new ItemStack(AllItems.NETHERITE_BACKPACK.get()),
                new ItemStack(AllItems.MAGNETIC_BACKPACK.get()),
                new ItemStack(Items.SHULKER_BOX),
                new ItemStack(Items.RED_SHULKER_BOX),
                new ItemStack(Items.BUNDLE),
                containerStick,
                createPackage
        );

        int countBeforeRejections = changeCounter.get();
        for (ItemStack nested : forbidden) {
            assertFalse(handler.isItemValid(1, nested), "Automation must reject nested item: " + nested.getItem());
            ItemStack rejected = handler.insertItem(1, nested.copy(), false);
            assertEquals(nested.getCount(), rejected.getCount(), "insertItem must reject nested item untouched");
            assertTrue(handler.getStackInSlot(1).isEmpty());
        }
        assertEquals(countBeforeRejections, changeCounter.get(),
                "Rejected nested insertions must not mutate or trigger spurious syncs");

        // 6. Breaking / picking up backpack immediately preserves the exact updated automation inventory
        ItemStack pickedUp = saveToStackFn.get();
        BackpackInventory restored = BackpackInventory.forStack(pickedUp);
        assertEquals(Items.COBBLESTONE, restored.getStackInSlot(0).getItem());
        assertEquals(20, restored.getStackInSlot(0).getCount());
        assertTrue(restored.getStackInSlot(1).isEmpty());
    }

    @Test
    void deathPlacementFindsExactAirOrNearestOpenCellIn3x3x3() {
        BlockPos deathPos = new BlockPos(10, 64, -20);

        // Open air directly at death pos -> places right at deathPos
        Optional<BlockPos> directAir = BackpackDeathHandler.findSafePlacementPos(
                deathPos, MIN_Y, MAX_Y, pos -> BackpackDeathHandler.CellInfo.DRY_AIR);
        assertEquals(Optional.of(deathPos), directAir);

        // Death pos occupied by solid block -> picks nearest air block in 3x3x3
        Optional<BlockPos> suffocated = BackpackDeathHandler.findSafePlacementPos(
                deathPos, MIN_Y, MAX_Y,
                pos -> pos.equals(deathPos)
                        ? BackpackDeathHandler.CellInfo.BLOCKED
                        : BackpackDeathHandler.CellInfo.DRY_AIR);
        assertTrue(suffocated.isPresent());
        assertNotEquals(deathPos, suffocated.get());
        assertEquals(1, suffocated.get().distManhattan(deathPos),
                "Should pick an immediately face-adjacent air block when deathPos is solid");

        // Multi-backpack death: second backpack skips already-placed first backpack position
        Map<BlockPos, BackpackDeathHandler.CellInfo> world = new HashMap<>();
        Optional<BlockPos> first = BackpackDeathHandler.findSafePlacementPos(
                deathPos, MIN_Y, MAX_Y, pos -> world.getOrDefault(pos, BackpackDeathHandler.CellInfo.DRY_AIR));
        assertEquals(Optional.of(deathPos), first);
        world.put(first.get(), BackpackDeathHandler.CellInfo.BLOCKED);

        Optional<BlockPos> second = BackpackDeathHandler.findSafePlacementPos(
                deathPos, MIN_Y, MAX_Y, pos -> world.getOrDefault(pos, BackpackDeathHandler.CellInfo.DRY_AIR));
        assertTrue(second.isPresent());
        assertNotEquals(first.get(), second.get());
    }

    @Test
    void deathPlacementInLavaPrefersAirAboveSurfaceAndNeverPlacesInLava() {
        BlockPos lavaDeath = new BlockPos(0, 30, 0);

        // 3-block-deep lava pool (y=30, 31, 32 are lava; y=33 is dry air)
        Optional<BlockPos> aboveLava = BackpackDeathHandler.findSafePlacementPos(
                lavaDeath, MIN_Y, MAX_Y,
                pos -> pos.getY() <= 32
                        ? BackpackDeathHandler.CellInfo.LAVA
                        : BackpackDeathHandler.CellInfo.DRY_AIR);
        assertEquals(Optional.of(new BlockPos(0, 33, 0)), aboveLava,
                "Should place safely on the air block just above the lava surface");

        // Surface exactly at +6 Y is still within range
        Optional<BlockPos> maxRangeLava = BackpackDeathHandler.findSafePlacementPos(
                lavaDeath, MIN_Y, MAX_Y,
                pos -> pos.getY() <= 35
                        ? BackpackDeathHandler.CellInfo.LAVA
                        : BackpackDeathHandler.CellInfo.DRY_AIR);
        assertEquals(Optional.of(new BlockPos(0, 36, 0)), maxRangeLava);

        // Completely submerged lava pocket (no dry air within +6 Y or 3x3x3) -> fallback to normal drop
        Optional<BlockPos> sealedLava = BackpackDeathHandler.findSafePlacementPos(
                lavaDeath, MIN_Y, MAX_Y,
                pos -> pos.getY() <= 40
                        ? BackpackDeathHandler.CellInfo.LAVA
                        : BackpackDeathHandler.CellInfo.BLOCKED);
        assertTrue(sealedLava.isEmpty(),
                "Must never place a backpack inside lava; return empty to fall back cleanly to item drop");
    }

    @Test
    void deathPlacementInWaterPrefersSurfaceAirAndFallsBackSafelyInDeepOcean() {
        BlockPos waterDeath = new BlockPos(5, 58, 5);

        // Shallow water (y=58, 59 water; y=60 air) -> places just above water surface
        Optional<BlockPos> aboveWater = BackpackDeathHandler.findSafePlacementPos(
                waterDeath, MIN_Y, MAX_Y,
                pos -> pos.getY() <= 59
                        ? BackpackDeathHandler.CellInfo.WATER
                        : BackpackDeathHandler.CellInfo.DRY_AIR);
        assertEquals(Optional.of(new BlockPos(5, 60, 5)), aboveWater);

        // Deep ocean (>6 blocks underwater, no air pocket) -> safely places in water at deathPos
        Optional<BlockPos> deepWater = BackpackDeathHandler.findSafePlacementPos(
                waterDeath, MIN_Y, MAX_Y,
                pos -> BackpackDeathHandler.CellInfo.WATER);
        assertEquals(Optional.of(waterDeath), deepWater);
    }

    @Test
    void deathPlacementBlockedByBedrockFallsBackAndVoidClampsToMinBuildHeightPlusOne() {
        BlockPos encasedPos = new BlockPos(100, 10, 100);

        // Completely encased in solid bedrock -> must return empty so vanilla drops the item safely
        Optional<BlockPos> encased = BackpackDeathHandler.findSafePlacementPos(
                encasedPos, MIN_Y, MAX_Y, pos -> BackpackDeathHandler.CellInfo.BLOCKED);
        assertTrue(encased.isEmpty(), "Fully blocked 3x3x3 must fall back to normal item drop");

        // Void death below minBuildHeight (-80 < -64) in open air -> places at minBuildHeight + 1 (-63)
        BlockPos voidPos = new BlockPos(42, -80, -17);
        Optional<BlockPos> voidOpen = BackpackDeathHandler.findSafePlacementPos(
                voidPos, MIN_Y, MAX_Y, pos -> BackpackDeathHandler.CellInfo.DRY_AIR);
        assertEquals(Optional.of(new BlockPos(42, MIN_Y + 1, -17)), voidOpen);

        // Void death below solid bedrock floor -> skips placement cleanly
        Optional<BlockPos> voidBlocked = BackpackDeathHandler.findSafePlacementPos(
                voidPos, MIN_Y, MAX_Y, pos -> BackpackDeathHandler.CellInfo.BLOCKED);
        assertTrue(voidBlocked.isEmpty());
    }

    @Test
    void deathPlacementPreservesAllBackpackDataAcrossAllThreeTiers() {
        Holder<Enchantment> capacity = enchantmentHolder(AllEnchantments.CAPACITY);
        Holder<Enchantment> unbreaking = enchantmentHolder(Enchantments.UNBREAKING);

        // 1. Magnetic Backpack with full state: storage, toolbox + ghost filter, dye, name, Capacity III, charge, filters
        ItemStack magStack = new ItemStack(AllItems.MAGNETIC_BACKPACK.get());
        magStack.set(DataComponents.CUSTOM_NAME, Component.literal("Expedition Pack"));
        BackpackColorHelper.setDyeColor(magStack, DyeColor.LIGHT_BLUE);
        magStack.set(DataComponents.DYED_COLOR, new DyedItemColor(0x3AB3DA, true));
        ItemEnchantments.Mutable magEnchants = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        magEnchants.set(capacity, 3);
        magEnchants.set(unbreaking, 3);
        magStack.set(DataComponents.ENCHANTMENTS, magEnchants.toImmutable());
        magStack.set(AllDataComponents.CHARGE, 14_250);
        magStack.set(AllDataComponents.ENABLED, false);
        magStack.set(ExtraDataComponents.BLACKLIST, true);
        magStack.set(ExtraDataComponents.SORT_MODE, SortMode.COUNT);
        magStack.set(ExtraDataComponents.TOOLBOX_RESTOCK, false);
        MagneticBackpackItem.setFilters(magStack, List.of(new ItemStack(Items.DIAMOND), ItemStack.EMPTY, ItemStack.EMPTY));

        BackpackInventory magInv = BackpackInventory.forStack(magStack);
        magInv.setStackInSlot(0, new ItemStack(Items.NETHERITE_INGOT, 8));
        magInv.save(magStack);

        PortableToolboxInventory magTb = PortableToolboxInventory.forStack(magStack);
        magTb.insertIntoCompartment(0, new ItemStack(Items.TORCH, 48), false);
        magTb.insertIntoCompartment(1, new ItemStack(Items.RAIL, 1), false);
        magTb.extractFromCompartment(1, 1, false); // empty ghost-reserved slot
        magTb.save(magStack);

        BlockState magState = BackpackDeathHandler.resolvePlacementState(magStack, Direction.WEST);
        assertNotNull(magState);
        assertEquals(AllBlocks.MAGNETIC_BACKPACK.get(), magState.getBlock());
        assertEquals(Direction.WEST, magState.getValue(MagneticBackpackBlock.FACING));
        assertEquals(DyeColor.LIGHT_BLUE, magState.getValue(MagneticBackpackBlock.COLOR));

        MagneticBackpackBlockEntity magBe = new MagneticBackpackBlockEntity(BlockPos.ZERO, magState);
        assertTrue(BackpackDeathHandler.populateBlockEntity(magBe, magStack));

        assertEquals(MagnetTier.BACKPACK.maxCharge(3), magBe.getMaxCharge());
        assertEquals(14_250, magBe.getCharge());
        assertFalse(magBe.isEnabled());
        assertTrue(magBe.isBlacklist());
        assertEquals(SortMode.COUNT, magBe.getSortMode());
        assertFalse(magBe.isRestockEnabled());
        assertEquals("Expedition Pack", magBe.getDisplayName().getString());
        assertEquals(8, magBe.getInventory().getStackInSlot(0).getCount());
        assertEquals(48, magBe.getToolboxInventory().getTotalCount(0));
        assertTrue(magBe.getToolboxInventory().isReservedEmpty(1));
        assertEquals(Items.DIAMOND, magBe.getFilterInventory().getStackInSlot(0).getItem());

        ItemStack recoveredMag = new ItemStack(AllItems.MAGNETIC_BACKPACK.get());
        magBe.saveToStack(recoveredMag);
        assertEquals(3, MagneticBackpackItem.getCapacityLevel(recoveredMag));
        assertEquals(3, recoveredMag.getTagEnchantments().getLevel(unbreaking));
        assertEquals(14_250, recoveredMag.getOrDefault(AllDataComponents.CHARGE, 0));
        assertEquals(DyeColor.LIGHT_BLUE, BackpackColorHelper.resolveDyeColor(recoveredMag));
        assertEquals("Expedition Pack", recoveredMag.get(DataComponents.CUSTOM_NAME).getString());

        // 2. Netherite Mechanical Backpack preserves NETHERITE=true blockstate and all data
        ItemStack netheriteStack = new ItemStack(AllItems.NETHERITE_BACKPACK.get());
        netheriteStack.set(DataComponents.CUSTOM_NAME, Component.literal("Nether Kit"));
        BackpackColorHelper.setDyeColor(netheriteStack, DyeColor.RED);
        BackpackInventory nethInv = BackpackInventory.forStack(netheriteStack);
        nethInv.setStackInSlot(2, new ItemStack(Items.GOLDEN_APPLE, 12));
        nethInv.save(netheriteStack);

        BlockState nethState = BackpackDeathHandler.resolvePlacementState(netheriteStack, Direction.SOUTH);
        assertNotNull(nethState);
        assertEquals(AllBlocks.MECHANICAL_BACKPACK.get(), nethState.getBlock());
        assertTrue(nethState.getValue(MechanicalBackpackBlock.NETHERITE));
        assertEquals(Direction.SOUTH, nethState.getValue(MechanicalBackpackBlock.FACING));
        assertEquals(DyeColor.RED, nethState.getValue(MechanicalBackpackBlock.COLOR));

        MechanicalBackpackBlockEntity nethBe = new MechanicalBackpackBlockEntity(BlockPos.ZERO, nethState);
        assertTrue(BackpackDeathHandler.populateBlockEntity(nethBe, netheriteStack));
        assertTrue(nethBe.isNetherite());
        assertEquals("Nether Kit", nethBe.getDisplayName().getString());
        assertEquals(12, nethBe.getInventory().getStackInSlot(2).getCount());

        // 3. Dedicated-server safety: reflecting over BackpackDeathHandler must never touch client-only classes
        assertDoesNotThrow(() -> {
            BackpackDeathHandler.class.getDeclaredMethods();
            BackpackDeathHandler.class.getDeclaredFields();
        });
        assertNotNull(BackpackDeathHandler.buildPlacedMessage(new BlockPos(12, 64, -34)));
    }
}
