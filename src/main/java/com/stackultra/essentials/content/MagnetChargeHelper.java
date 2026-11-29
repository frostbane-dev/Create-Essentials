package com.stackultra.essentials.content;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Shared entity-based charge consumption tracking and low-charge warning latch for
 * carried magnets and magnetic backpacks.
 * <p>
 * Guarantees:
 * <ul>
 *   <li>Each pulled {@code ItemEntity} consumes at most 1 charge over its lifetime (1 stack on the
 *       ground = 1 charge, regardless of item count or how many ticks it takes to travel to the player).</li>
 *   <li>When an active magnet's charge drops to {@code <= 20%} of max capacity, a one-shot warning
 *       latch fires and only resets once recharged strictly above {@code 25%}.</li>
 * </ul>
 */
public final class MagnetChargeHelper {

    public static final int LOW_CHARGE_THRESHOLD_PERCENT = 20;
    public static final int LOW_CHARGE_RESET_PERCENT = 25;

    private static final Map<Object, Boolean> CHARGED_ENTITIES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ItemStack, Boolean> LOW_CHARGE_WARNED =
            Collections.synchronizedMap(new WeakHashMap<>());

    private MagnetChargeHelper() {
    }

    /**
     * Attempts to account for pulling the given {@code ItemEntity} (or test key) with
     * {@code currentCharge} remaining.
     *
     * @param entityKey     the {@code ItemEntity} being pulled
     * @param currentCharge current charge available on the magnet ({@code >= 0})
     * @return the resulting charge ({@code currentCharge - 1} if newly charged, {@code currentCharge}
     *         if this entity was already charged on an earlier tick), or {@code -1} if charge is
     *         exhausted and this entity cannot be pulled
     */
    public static int consumeChargeForEntity(Object entityKey, int currentCharge) {
        if (entityKey == null || currentCharge <= 0)
            return -1;
        if (Boolean.TRUE.equals(CHARGED_ENTITIES.get(entityKey)))
            return currentCharge;
        CHARGED_ENTITIES.put(entityKey, Boolean.TRUE);
        return currentCharge - 1;
    }

    public static boolean isEntityCharged(Object entityKey) {
        return entityKey != null && Boolean.TRUE.equals(CHARGED_ENTITIES.get(entityKey));
    }

    public static void clearEntityState(Object entityKey) {
        if (entityKey != null)
            CHARGED_ENTITIES.remove(entityKey);
    }

    public static boolean isLowCharge(int charge, int maxCharge) {
        return maxCharge > 0 && Math.max(0, charge) * 100L <= maxCharge * (long) LOW_CHARGE_THRESHOLD_PERCENT;
    }

    public static boolean isAboveResetThreshold(int charge, int maxCharge) {
        return maxCharge > 0 && Math.max(0, charge) * 100L > maxCharge * (long) LOW_CHARGE_RESET_PERCENT;
    }

    /**
     * Updates the per-stack anti-spam latch and returns {@code true} only on the single transition
     * where an active magnet's charge drops to {@code <= 20%} while unlatched.
     * The latch resets only once the stack is recharged strictly above {@code 25%}.
     */
    public static boolean evaluateLowChargeWarning(ItemStack stack,
                                                   int previousCharge,
                                                   int newCharge,
                                                   int maxCharge,
                                                   boolean enabled) {
        if (stack == null || maxCharge <= 0)
            return false;

        int clampedNew = Math.clamp(newCharge, 0, maxCharge);
        if (isAboveResetThreshold(clampedNew, maxCharge)) {
            LOW_CHARGE_WARNED.remove(stack);
            return false;
        }

        if (!enabled)
            return false;

        int clampedPrev = Math.clamp(previousCharge, 0, maxCharge);
        if (clampedNew < clampedPrev && isLowCharge(clampedNew, maxCharge)) {
            if (!Boolean.TRUE.equals(LOW_CHARGE_WARNED.get(stack))) {
                LOW_CHARGE_WARNED.put(stack, Boolean.TRUE);
                return true;
            }
        }
        return false;
    }

    public static boolean isLowChargeWarned(ItemStack stack) {
        return stack != null && Boolean.TRUE.equals(LOW_CHARGE_WARNED.get(stack));
    }

    public static void clearWarningState(ItemStack stack) {
        if (stack != null)
            LOW_CHARGE_WARNED.remove(stack);
    }

    public static Component buildLowChargeMessage(int charge, int maxCharge) {
        int percent = ChargeDisplay.percent(Math.max(0, charge), Math.max(1, maxCharge));
        ChatFormatting color = percent <= 5 ? ChatFormatting.RED : ChatFormatting.GOLD;
        return Component.translatable("createessentials.message.low_charge", percent + "%")
                .withStyle(color);
    }

    public static void notifyLowCharge(Player player, int charge, int maxCharge) {
        if (player == null)
            return;
        player.displayClientMessage(buildLowChargeMessage(charge, maxCharge), true);
        if (player.level() instanceof ServerLevel serverLevel) {
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_CHIME, SoundSource.PLAYERS, 0.5F, 0.65F);
        }
    }
}
