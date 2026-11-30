package com.stackultra.essentials.client;

import com.simibubi.create.CreateClient;
import com.simibubi.create.content.equipment.goggles.GogglesItem;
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
 * {@link Outliner}. Renders the exact demagnetized bounding box ONLY when the local player is
 * wearing Engineer's Goggles and looking directly at (or scrolling the radius of) a Demagnetizing Rod.
 * Immediately clears the outline the instant the player looks away or removes their Goggles.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = CreateEssentials.MOD_ID, value = Dist.CLIENT)
public final class DemagnetizerClientHandler {

    private static final Object HOLOGRAM_SLOT = new Object();

    private static final int ACTIVE_CYAN = 0x44D4F0;
    private static final int INACTIVE_COPPER = 0xD87A3A;
    private static final float LINE_WIDTH = 1 / 16f;
    private static final double INFLATE = 1 / 128d;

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

        DemagnetizingRodBlockEntity target = findLookedAtRod(mc, level);
        if (target == null) {
            clearOutline();
            return;
        }

        AABB box = target.getFieldBounds().inflate(INFLATE);
        int color = target.isFieldActive() ? ACTIVE_CYAN : INACTIVE_COPPER;
        Outliner.getInstance().showAABB(HOLOGRAM_SLOT, box)
                .colored(color)
                .lineWidth(LINE_WIDTH);
        showingHologram = true;
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearOutline();
    }

    private static DemagnetizingRodBlockEntity findLookedAtRod(Minecraft mc, ClientLevel level) {
        BlockPos heldPos = CreateClient.VALUE_SETTINGS_HANDLER.interactHeldPos;
        if (heldPos != null && level.getBlockEntity(heldPos) instanceof DemagnetizingRodBlockEntity heldRod) {
            return heldRod;
        }

        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            if (level.getBlockEntity(bhr.getBlockPos()) instanceof DemagnetizingRodBlockEntity lookedRod) {
                return lookedRod;
            }
        }
        return null;
    }

    private static void clearOutline() {
        if (showingHologram) {
            Outliner.getInstance().remove(HOLOGRAM_SLOT);
            showingHologram = false;
        }
    }
}
