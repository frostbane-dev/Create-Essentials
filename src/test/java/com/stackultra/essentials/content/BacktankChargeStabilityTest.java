package com.stackultra.essentials.content;

import com.stackultra.essentials.content.magnet.MagnetTier;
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
 * Verifies stabilized Backtank recharge behavior (1 air = 10 charges, up to 15 air = 150 charges
 * every 2 ticks), zero idle per-tick drain, hysteresis against CHARGING flicker, and constant-height
 * inline tooltip status rendering.
 */
class BacktankChargeStabilityTest {

    private static final int PRECISION_MAX = MagnetTier.TIER_2.maxCharge(0); // 4,500 charges
    private static final int BACKTANK_MAX_AIR = 900;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void enabledFullChargeDoesNotDrainChargeOrBacktankWhileIdle() {
        ItemStack stack = new ItemStack(Items.COMPASS);
        int charge = PRECISION_MAX;
        AtomicInteger air = new AtomicInteger(BACKTANK_MAX_AIR);

        try {
            for (int tick = 0; tick < 200; tick++) {
                BacktankChargeController.StepResult result = BacktankChargeController.step(
                        stack, charge, PRECISION_MAX, true, air.get(),
                        consumed -> air.addAndGet(-consumed));

                assertEquals(PRECISION_MAX, result.nextCharge(),
                        "Idle active magnet must hold full charge with zero time-based drain (tick " + tick + ")");
                assertEquals("4,500", MagnetTier.formatCharge(result.nextCharge()));
                assertFalse(result.charging(), "Full magnet should not report CHARGING when no transfer occurs");
                assertTrue(result.activePower(), "Enabled magnet with charge must stay powered");
                charge = result.nextCharge();
            }

            assertEquals(BACKTANK_MAX_AIR, air.get(),
                    "Idle magnet at full charge must consume 0 Backtank air");
        } finally {
            BacktankChargeController.clearState(stack);
        }
    }

    @Test
    void partialChargeRechargesAt15AirPer2TicksAndStaysStable() {
        ItemStack stack = new ItemStack(Items.COMPASS);
        int charge = PRECISION_MAX - 300; // 300 charges missing -> 30 air across 2 transfer pulses (ticks 0 and 2)
        AtomicInteger air = new AtomicInteger(BACKTANK_MAX_AIR);

        try {
            // Tick 0: transfers 15 air = 150 charges
            BacktankChargeController.StepResult t0 = BacktankChargeController.step(
                    stack, charge, PRECISION_MAX, true, air.get(),
                    consumed -> air.addAndGet(-consumed));
            assertEquals(PRECISION_MAX - 150, t0.nextCharge());
            assertEquals(15, t0.airConsumed());
            assertTrue(t0.charging());

            // Tick 1: cooldown tick (0 transfer, still CHARGING via hysteresis)
            BacktankChargeController.StepResult t1 = BacktankChargeController.step(
                    stack, t0.nextCharge(), PRECISION_MAX, true, air.get(),
                    consumed -> air.addAndGet(-consumed));
            assertEquals(PRECISION_MAX - 150, t1.nextCharge());
            assertEquals(0, t1.airConsumed());
            assertTrue(t1.charging());

            // Tick 2: transfers remaining 15 air = 150 charges to reach max
            BacktankChargeController.StepResult t2 = BacktankChargeController.step(
                    stack, t1.nextCharge(), PRECISION_MAX, true, air.get(),
                    consumed -> air.addAndGet(-consumed));
            assertEquals(PRECISION_MAX, t2.nextCharge());
            assertEquals(15, t2.airConsumed());
            assertTrue(t2.charging());
            assertEquals(BACKTANK_MAX_AIR - 30, air.get());
        } finally {
            BacktankChargeController.clearState(stack);
        }
    }

    @Test
    void hysteresisPreventsFlickerBetweenPulsesAndClearsCleanlyAfterWindow() {
        ItemStack stack = new ItemStack(Items.COMPASS);
        int charge = PRECISION_MAX - 500;
        AtomicInteger air = new AtomicInteger(BACKTANK_MAX_AIR);

        try {
            // Prime a transfer tick -> CHARGING = true
            BacktankChargeController.StepResult pulse = BacktankChargeController.step(
                    stack, charge, PRECISION_MAX, true, air.get(),
                    consumed -> air.addAndGet(-consumed));
            assertTrue(pulse.charging());
            charge = pulse.nextCharge();

            // Simulate a 1-tick air interruption -> CHARGING stays true via hysteresis and no per-tick drain
            BacktankChargeController.StepResult briefGap = BacktankChargeController.step(
                    stack, charge, PRECISION_MAX, true, 0, null);
            assertTrue(briefGap.charging(), "Brief interruption must not flicker CHARGING off");
            assertEquals(charge, briefGap.nextCharge(), "No time-based drain during air gap");

            // Backtank returns -> resumes recharging cleanly with zero CHARGING drop
            BacktankChargeController.StepResult recovered = BacktankChargeController.step(
                    stack, charge, PRECISION_MAX, true, air.get(),
                    consumed -> air.addAndGet(-consumed));
            assertTrue(recovered.charging());
            assertEquals(charge + BacktankChargeController.MAX_CHARGES_PER_TRANSFER, recovered.nextCharge());
            charge = recovered.nextCharge();

            // Remove Backtank permanently -> hysteresis holds for HYSTERESIS_TICKS then transitions once to false
            int transitionsToFalse = 0;
            boolean prevCharging = true;
            for (int tick = 0; tick < BacktankChargeController.HYSTERESIS_TICKS + 5; tick++) {
                BacktankChargeController.StepResult noAir = BacktankChargeController.step(
                        stack, charge, PRECISION_MAX, true, 0, null);
                if (tick < BacktankChargeController.HYSTERESIS_TICKS) {
                    assertTrue(noAir.charging(), "Expected hysteresis to hold CHARGING at tick " + tick);
                } else {
                    assertFalse(noAir.charging(), "Expected CHARGING to clear after hysteresis window at tick " + tick);
                }
                if (prevCharging && !noAir.charging())
                    transitionsToFalse++;
                prevCharging = noAir.charging();
                charge = noAir.nextCharge();
            }
            assertEquals(1, transitionsToFalse, "CHARGING must transition cleanly once without oscillation");
        } finally {
            BacktankChargeController.clearState(stack);
        }
    }

    @Test
    void disabledFullChargeDoesNotDrainBacktank() {
        ItemStack stack = new ItemStack(Items.COMPASS);
        AtomicInteger air = new AtomicInteger(BACKTANK_MAX_AIR);

        try {
            BacktankChargeController.StepResult idle = BacktankChargeController.step(
                    stack, PRECISION_MAX, PRECISION_MAX, false, air.get(),
                    consumed -> air.addAndGet(-consumed));
            assertEquals(PRECISION_MAX, idle.nextCharge());
            assertFalse(idle.charging());
            assertFalse(idle.activePower());
            assertEquals(BACKTANK_MAX_AIR, air.get());
        } finally {
            BacktankChargeController.clearState(stack);
        }
    }

    @Test
    void inlineStatusLineRendersChargingWithoutAddingExtraTooltipLines() {
        Component normal = ChargeDisplay.statusLine(true, false);
        Component charging = ChargeDisplay.statusLine(true, true);

        assertFalse(normal.getString().contains("\n"));
        assertFalse(charging.getString().contains("\n"));
        assertTrue(charging.getString().length() > normal.getString().length(),
                "Inline charging tag should append cleanly onto the same Status line");
    }
}
