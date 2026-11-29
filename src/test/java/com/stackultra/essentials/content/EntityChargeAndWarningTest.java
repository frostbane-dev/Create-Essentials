package com.stackultra.essentials.content;

import com.stackultra.essentials.content.magnet.MagnetTier;
import com.stackultra.essentials.registry.AllDataComponents;
import com.stackultra.essentials.registry.AllItems;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests covering the v1.1.0 entity-based magnet charge refactor:
 * <ul>
 *   <li>Entity-based charge consumption (1 charge per pulled ItemEntity, zero per-tick drain)</li>
 *   <li>Capacity I-III scaling across Rotational Magnet, Precision Magnet, and Magnetic Backpack</li>
 *   <li>Legacy DataComponent value clamping compatibility</li>
 *   <li>Copper Backtank 1:10 air-to-charge ratio &amp; 15 air / 150 charges per 2 ticks pacing</li>
 *   <li>20% low-charge warning anti-spam latch (resets only above 25%)</li>
 *   <li>Formatted charge display strings</li>
 * </ul>
 */
class EntityChargeAndWarningTest {

    private static final int BASE_BACKTANK_AIR = 900;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void capacityScalingMatchesExactTierTargets() {
        // Rotational Magnet: 1,800 base (2,400 / 3,000 / 3,600)
        assertEquals(1_800, MagnetTier.TIER_1.maxCharge(0));
        assertEquals(2_400, MagnetTier.TIER_1.maxCharge(1));
        assertEquals(3_000, MagnetTier.TIER_1.maxCharge(2));
        assertEquals(3_600, MagnetTier.TIER_1.maxCharge(3));

        // Precision Magnet: 4,500 base (6,000 / 7,500 / 9,000)
        assertEquals(4_500, MagnetTier.TIER_2.maxCharge(0));
        assertEquals(6_000, MagnetTier.TIER_2.maxCharge(1));
        assertEquals(7_500, MagnetTier.TIER_2.maxCharge(2));
        assertEquals(9_000, MagnetTier.TIER_2.maxCharge(3));

        // Magnetic Backpack: 9,000 base (12,000 / 15,000 / 18,000)
        assertEquals(9_000, MagnetTier.BACKPACK.maxCharge(0));
        assertEquals(12_000, MagnetTier.BACKPACK.maxCharge(1));
        assertEquals(15_000, MagnetTier.BACKPACK.maxCharge(2));
        assertEquals(18_000, MagnetTier.BACKPACK.maxCharge(3));

        // Clamping out-of-range enchantment levels
        assertEquals(1_800, MagnetTier.TIER_1.maxCharge(-2));
        assertEquals(3_600, MagnetTier.TIER_1.maxCharge(99));
        assertEquals(18_000, MagnetTier.BACKPACK.maxCharge(10));
    }

    @Test
    void legacySavedChargeComponentsClampSafelyToNewMaxCapacity() {
        // Legacy Rotational Magnet saved with old 6,000 ticks > new 1,800 max
        ItemStack legacyRotational = new ItemStack(AllItems.ROTATIONAL_MAGNET.get());
        legacyRotational.set(AllDataComponents.CHARGE, 6_000);
        assertEquals(1_800, AllItems.ROTATIONAL_MAGNET.get().getCharge(legacyRotational));

        // Legacy Precision Magnet saved with old 12,000 ticks > new 4,500 max
        ItemStack legacyPrecision = new ItemStack(AllItems.PRECISION_MAGNET.get());
        legacyPrecision.set(AllDataComponents.CHARGE, 12_000);
        assertEquals(4_500, AllItems.PRECISION_MAGNET.get().getCharge(legacyPrecision));

        // Default newly-created stacks start at full base charge
        assertEquals(1_800, AllItems.ROTATIONAL_MAGNET.get().getCharge(new ItemStack(AllItems.ROTATIONAL_MAGNET.get())));
        assertEquals(4_500, AllItems.PRECISION_MAGNET.get().getCharge(new ItemStack(AllItems.PRECISION_MAGNET.get())));
        assertEquals(9_000, AllItems.MAGNETIC_BACKPACK.get().getCharge(new ItemStack(AllItems.MAGNETIC_BACKPACK.get())));
    }

    @Test
    void entityConsumptionChargesExactlyOncePerPulledItemEntityAndStopsAtZero() {
        Object entityA = new Object();
        Object entityB = new Object();
        Object entityC = new Object();

        try {
            int charge = 2;

            // First tick pulling entityA consumes exactly 1 charge
            charge = MagnetChargeHelper.consumeChargeForEntity(entityA, charge);
            assertEquals(1, charge);
            assertTrue(MagnetChargeHelper.isEntityCharged(entityA));

            // Subsequent ticks pulling the SAME entityA while in flight consume 0 extra charges
            for (int tick = 0; tick < 15; tick++) {
                charge = MagnetChargeHelper.consumeChargeForEntity(entityA, charge);
                assertEquals(1, charge, "Repeated ticks for an already-charged ItemEntity must not consume extra charge");
            }

            // Pulling a second distinct ItemEntity consumes the last charge
            charge = MagnetChargeHelper.consumeChargeForEntity(entityB, charge);
            assertEquals(0, charge);
            assertTrue(MagnetChargeHelper.isEntityCharged(entityB));

            // Third entity cannot be pulled when charge is 0
            assertEquals(-1, MagnetChargeHelper.consumeChargeForEntity(entityC, charge));
            assertFalse(MagnetChargeHelper.isEntityCharged(entityC));
        } finally {
            MagnetChargeHelper.clearEntityState(entityA);
            MagnetChargeHelper.clearEntityState(entityB);
            MagnetChargeHelper.clearEntityState(entityC);
        }
    }

    @Test
    void baseBacktankFillsOneBackpackTwoPrecisionOrFiveRotationalMagnetsAtPacedRate() {
        // 1) 1 base Magnetic Backpack (9,000) consumes exactly 900 air across 60 transfers (every 2 ticks)
        assertBacktankFillsExactCount(MagnetTier.BACKPACK.maxCharge(0), 1);

        // 2) 2 base Precision Magnets (4,500 each) consume exactly 900 air total
        assertBacktankFillsExactCount(MagnetTier.TIER_2.maxCharge(0), 2);

        // 3) 5 base Rotational Magnets (1,800 each) consume exactly 900 air total
        assertBacktankFillsExactCount(MagnetTier.TIER_1.maxCharge(0), 5);
    }

    private static void assertBacktankFillsExactCount(int maxChargePerItem, int itemCount) {
        AtomicInteger air = new AtomicInteger(BASE_BACKTANK_AIR);

        for (int i = 0; i < itemCount; i++) {
            ItemStack stack = new ItemStack(Items.COMPASS);
            int charge = 0;
            int ticks = 0;
            int transferTicks = 0;
            try {
                while (charge < maxChargePerItem && ticks < 500) {
                    int beforeCharge = charge;
                    BacktankChargeController.StepResult step = BacktankChargeController.step(
                            stack, charge, maxChargePerItem, true, air.get(),
                            consumed -> air.addAndGet(-consumed));
                    int delta = step.nextCharge() - beforeCharge;
                    if (delta > 0) {
                        transferTicks++;
                        assertTrue(delta <= BacktankChargeController.MAX_CHARGES_PER_TRANSFER,
                                "Single transfer must never exceed 150 charges");
                        assertTrue(step.airConsumed() <= BacktankChargeController.MAX_AIR_PER_TRANSFER,
                                "Single transfer must never exceed 15 air");
                        assertEquals(0, ticks % BacktankChargeController.TRANSFER_INTERVAL_TICKS,
                                "Transfers must occur strictly every 2 ticks");
                    } else {
                        assertEquals(0, step.airConsumed());
                    }
                    charge = step.nextCharge();
                    ticks++;
                }

                assertEquals(maxChargePerItem, charge, "Item " + i + " should reach 100% charge");
                int expectedTransfers = maxChargePerItem / BacktankChargeController.MAX_CHARGES_PER_TRANSFER;
                assertEquals(expectedTransfers, transferTicks);
                assertTrue(ticks > 1, "Backtank must never drain instantaneously in 1 tick");
            } finally {
                BacktankChargeController.clearState(stack);
            }
        }

        assertEquals(0, air.get(),
                "900 Backtank air must be fully and exactly consumed across " + itemCount
                        + " items of capacity " + maxChargePerItem);
    }

    @Test
    void partialSingleItemTopUpsPreserveExactOneToTenAirRatio() {
        ItemStack stack = new ItemStack(Items.COMPASS);
        int max = MagnetTier.TIER_1.maxCharge(0); // 1,800
        AtomicInteger air = new AtomicInteger(10);

        try {
            // Pull 1 item at a time and top up 10 separate times -> must consume exactly 1 air total
            for (int pull = 0; pull < 10; pull++) {
                int depleted = max - 1;
                BacktankChargeController.StepResult r1 = BacktankChargeController.step(
                        stack, depleted, max, true, air.get(), c -> air.addAndGet(-c));
                assertEquals(max, r1.nextCharge());
                // Advance cooldown tick so next pull can transfer immediately
                BacktankChargeController.step(stack, max, max, true, air.get(), c -> air.addAndGet(-c));
            }
            assertEquals(9, air.get(), "10 single-charge top-ups must consume exactly 1 Backtank air");
        } finally {
            BacktankChargeController.clearState(stack);
        }
    }

    @Test
    void lowChargeWarningAntiSpamLatchFiresOnceAt20PercentAndResetsOnlyAbove25Percent() {
        ItemStack stack = new ItemStack(AllItems.PRECISION_MAGNET.get());
        int max = MagnetTier.TIER_2.maxCharge(0); // 4,500; 20% = 900, 25% = 1,125

        try {
            // Above 20% (901): no warning
            assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, 902, 901, max, true));
            assertFalse(MagnetChargeHelper.isLowChargeWarned(stack));

            // Drops to exactly 20% (900) while active -> fires ONCE and latches
            assertTrue(MagnetChargeHelper.evaluateLowChargeWarning(stack, 901, 900, max, true));
            assertTrue(MagnetChargeHelper.isLowChargeWarned(stack));

            // Subsequent pickups below 20% MUST NOT spam
            for (int c = 900; c > 0; c--) {
                assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, c, c - 1, max, true),
                        "Latch must prevent spam at charge " + (c - 1));
            }

            // Recharging to 25% (1,125) is NOT strictly above 25% -> latch stays set
            assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, 900, 1_125, max, true));
            assertTrue(MagnetChargeHelper.isLowChargeWarned(stack));

            // Dropping back to 20% while still latched -> still no spam
            assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, 1_125, 900, max, true));

            // Recharging strictly above 25% (1,126) -> resets latch!
            assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, 900, 1_126, max, true));
            assertFalse(MagnetChargeHelper.isLowChargeWarned(stack));

            // Next drop to <= 20% while active -> fires ONCE again
            assertTrue(MagnetChargeHelper.evaluateLowChargeWarning(stack, 901, 900, max, true));
            assertTrue(MagnetChargeHelper.isLowChargeWarned(stack));

            // Reset latch while disabled and verify disabled magnet does not warn
            assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, 900, 2_000, max, false));
            assertFalse(MagnetChargeHelper.isLowChargeWarned(stack));
            assertFalse(MagnetChargeHelper.evaluateLowChargeWarning(stack, 901, 900, max, false));
            assertFalse(MagnetChargeHelper.isLowChargeWarned(stack));
        } finally {
            MagnetChargeHelper.clearWarningState(stack);
        }
    }

    @Test
    void formattedChargeStringsAndLowChargeMessageMatchSpec() {
        assertEquals("0", MagnetTier.formatCharge(0));
        assertEquals("999", MagnetTier.formatCharge(999));
        assertEquals("1,800", MagnetTier.formatCharge(1_800));
        assertEquals("4,500", MagnetTier.formatCharge(4_500));
        assertEquals("9,000", MagnetTier.formatCharge(9_000));
        assertEquals("18,000", MagnetTier.formatCharge(18_000));

        Component low20 = MagnetChargeHelper.buildLowChargeMessage(900, 4_500);
        assertEquals(ChatFormatting.GOLD.getColor(), low20.getStyle().getColor().getValue());

        Component crit5 = MagnetChargeHelper.buildLowChargeMessage(200, 4_500);
        assertEquals(ChatFormatting.RED.getColor(), crit5.getStyle().getColor().getValue());
    }
}
