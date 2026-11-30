package com.stackultra.essentials.client;

import com.simibubi.create.CreateClient;
import com.simibubi.create.content.equipment.goggles.GogglesItem;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsScreen;
import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.content.demagnetizer.DemagnetizingRodBlockEntity;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Strictly client-side 3D area hologram renderer for the Demagnetizing Rod using Create/Catnip's
 * {@link Outliner}.
 * <ul>
 *     <li>Activates/refreshes only while the local player is wearing Engineer's Goggles AND
 *     looking directly at a {@link DemagnetizingRodBlockEntity} or actively interacting with its
 *     {@code ScrollValueBehaviour}.</li>
 *     <li>Auto-hides 3 seconds ({@value #LINGER_TICKS} ticks) after looking away by explicitly
 *     removing the outline slot.</li>
 *     <li>Disappears immediately when Engineer's Goggles are removed.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = CreateEssentials.MOD_ID, value = Dist.CLIENT)
public final class DemagnetizerClientHandler {

    private static final Object HOLOGRAM_SLOT = new Object();

    private static final int LINGER_TICKS = 60;
    private static final int ACTIVE_CYAN = 0x44D4F0;
    private static final int INACTIVE_COPPER = 0xD87A3A;
    private static final float LINE_WIDTH = 1 / 16f;
    private static final double INFLATE = 1 / 128d;

    private static BlockPos activePos = null;
    private static int remainingTicks = 0;
    private static boolean showingHologram = false;

    private DemagnetizerClientHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            clearOutline();
            return;
        }
        if (mc.isPaused())
            return;

        if (!GogglesItem.isWearingGoggles(mc.player)) {
            clearOutline();
            return;
        }

        BlockPos targetedPos = findActivelyTargetedRodPos(mc, level);
        if (targetedPos != null) {
            activePos = targetedPos;
            remainingTicks = LINGER_TICKS;
        } else if (remainingTicks > 0) {
            remainingTicks--;
        }

        if (remainingTicks <= 0 || activePos == null) {
            clearOutline();
            return;
        }

        if (!(level.getBlockEntity(activePos) instanceof DemagnetizingRodBlockEntity rod)) {
            clearOutline();
            return;
        }

        AABB box = rod.getFieldBounds().inflate(INFLATE);
        int color = rod.isFieldActive() ? ACTIVE_CYAN : INACTIVE_COPPER;
        Outliner.getInstance().showAABB(HOLOGRAM_SLOT, box)
                .colored(color)
                .lineWidth(LINE_WIDTH);
        showingHologram = true;
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearOutline();
    }

    private static BlockPos findActivelyTargetedRodPos(Minecraft mc, ClientLevel level) {
        // Create's ValueSettingsClient does not null interactHeldPos on cancel; only trust it while
        // actively holding (interactHeldTicks >= 0) or while the ValueSettingsScreen is open.
        boolean interactingWithValueBox = CreateClient.VALUE_SETTINGS_HANDLER.interactHeldTicks >= 0
                || mc.screen instanceof ValueSettingsScreen;
        if (interactingWithValueBox) {
            BlockPos heldPos = CreateClient.VALUE_SETTINGS_HANDLER.interactHeldPos;
            if (heldPos != null && level.getBlockEntity(heldPos) instanceof DemagnetizingRodBlockEntity) {
                return heldPos.immutable();
            }
        }

        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hitPos = bhr.getBlockPos();
            if (level.getBlockEntity(hitPos) instanceof DemagnetizingRodBlockEntity) {
                return hitPos.immutable();
            }
        }
        return null;
    }

    private static void clearOutline() {
        activePos = null;
        remainingTicks = 0;
        if (showingHologram) {
            Outliner.getInstance().remove(HOLOGRAM_SLOT);
            showingHologram = false;
        }
    }
}
