package com.stackultra.essentials.content;

import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntConsumer;

/**
 * Stabilized Backtank recharge controller for carried magnets and magnetic backpacks.
 * <p>
 * Guarantees:
 * <ul>
 *   <li>No per-tick operational drain: magnets only consume charges when pulling {@code ItemEntity} stacks.</li>
 *   <li>Exact 1:10 conversion ratio: 1 Backtank air = 10 magnet charges (tracked with exact integer
 *       charge debt so partial top-ups never lose or fabricate air).</li>
 *   <li>Paced transfer rate: transfers up to {@value #MAX_AIR_PER_TRANSFER} air
 *       ({@value #MAX_CHARGES_PER_TRANSFER} charges) every {@value #TRANSFER_INTERVAL_TICKS} ticks
 *       so Backtanks never drain instantaneously.</li>
 *   <li>Uses a {@link #HYSTERESIS_TICKS}-tick hysteresis window so the {@code CHARGING} flag never flickers
 *       between 2-tick transfer pulses.</li>
 * </ul>
 */
public final class BacktankChargeController {

    public static final int CHARGES_PER_AIR = 10;
    public static final int MAX_AIR_PER_TRANSFER = 15;
    public static final int MAX_CHARGES_PER_TRANSFER = MAX_AIR_PER_TRANSFER * CHARGES_PER_AIR;
    public static final int TRANSFER_INTERVAL_TICKS = 2;
    public static final int HYSTERESIS_TICKS = 25;

    private static final class StackChargeState {
        int chargeDebt = 0;
        int ticksUntilTransfer = 0;
        int hysteresisTicks = 0;
    }

    public record StepResult(int nextCharge, boolean charging, boolean activePower, int airConsumed) {
    }

    private static final Map<ItemStack, StackChargeState> STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private BacktankChargeController() {
    }

    /**
     * Advances a single server tick of Backtank recharge for the given item stack.
     *
     * @param stack         the carried magnet or magnetic backpack stack (used as identity key)
     * @param currentCharge current charge in entity-pull charges ({@code 0..maxCharge})
     * @param maxCharge     maximum charge capacity
     * @param enabled       whether the magnet suction is currently turned ON
     * @param availableAir  total available Backtank air across the player's air sources
     * @param airConsumer   callback invoked with the integer air units to consume (if {@code > 0})
     * @return stabilized next charge, charging state, whether suction may run this tick, and air consumed
     */
    public static StepResult step(ItemStack stack,
                                  int currentCharge,
                                  int maxCharge,
                                  boolean enabled,
                                  int availableAir,
                                  IntConsumer airConsumer) {
        if (maxCharge <= 0)
            return new StepResult(0, false, false, 0);

        StackChargeState state = STATES.computeIfAbsent(stack, k -> new StackChargeState());
        int charge = Math.clamp(currentCharge, 0, maxCharge);
        boolean transferred = false;
        int consumed = 0;

        if (state.ticksUntilTransfer > 0) {
            state.ticksUntilTransfer--;
        }

        if (availableAir > 0 && charge < maxCharge && state.ticksUntilTransfer == 0) {
            int deficit = maxCharge - charge;
            long maxAffordableCharges = Math.max(0L, availableAir * (long) CHARGES_PER_AIR - state.chargeDebt);
            int chargeDelta = (int) Math.min(deficit, Math.min(MAX_CHARGES_PER_TRANSFER, maxAffordableCharges));

            if (chargeDelta > 0) {
                charge += chargeDelta;
                state.chargeDebt += chargeDelta;
                int airToConsume = Math.min(state.chargeDebt / CHARGES_PER_AIR, availableAir);
                if (airToConsume > 0) {
                    state.chargeDebt -= airToConsume * CHARGES_PER_AIR;
                    consumed = airToConsume;
                    if (airConsumer != null)
                        airConsumer.accept(airToConsume);
                }
                transferred = true;
                state.ticksUntilTransfer = TRANSFER_INTERVAL_TICKS;
            }
        }

        boolean charging;
        if (transferred) {
            state.hysteresisTicks = HYSTERESIS_TICKS;
            charging = true;
        } else if (state.hysteresisTicks > 0) {
            state.hysteresisTicks--;
            charging = true;
        } else {
            charging = false;
        }

        int finalCharge = Math.clamp(charge, 0, maxCharge);
        return new StepResult(finalCharge, charging, enabled && finalCharge > 0, consumed);
    }

    public static void clearState(ItemStack stack) {
        STATES.remove(stack);
    }
}
