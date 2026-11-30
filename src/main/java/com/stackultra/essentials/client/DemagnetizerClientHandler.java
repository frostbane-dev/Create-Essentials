package com.stackultra.essentials.client;

import com.simibubi.create.CreateClient;
import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.content.demagnetizer.DemagnetizingFieldTracker;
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

import java.util.HashSet;
import java.util.Set;

/**
 * Strictly client-side 3D area hologram renderer for the Demagnetizing Rod using Create/Catnip's
 * {@link Outliner}. Renders the exact demagnetized bounding box when:
 * <ul>
 *     <li>The player is looking directly at a Demagnetizing Rod,</li>
 *     <li>The player is adjusting a Demagnetizing Rod's {@code ScrollValueBehaviour}, or</li>
 *     <li>The rod has "Always Show Area" toggled ON.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = CreateEssentials.MOD_ID, value = Dist.CLIENT)
public final class DemagnetizerClientHandler {

    private static final int ACTIVE_CYAN = 0x44D4F0;
    private static final int INACTIVE_COPPER = 0xD87A3A;
    private static final float LINE_WIDTH = 1 / 16f;
    private static final double INFLATE = 1 / 128d;

    private DemagnetizerClientHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused())
            return;

        Set<BlockPos> toRender = new HashSet<>();

        // 1. Pinned "Always Show Area" rods in this dimension
        for (BlockPos pinned : DemagnetizingFieldTracker.getClientPinned(level.dimension())) {
            if (level.isLoaded(pinned)
                    && level.getBlockEntity(pinned) instanceof DemagnetizingRodBlockEntity rod
                    && rod.isAlwaysShowArea()) {
                toRender.add(pinned);
            }
        }

        // 2. Rod the player is directly looking at
        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hitPos = bhr.getBlockPos();
            if (level.getBlockEntity(hitPos) instanceof DemagnetizingRodBlockEntity) {
                toRender.add(hitPos.immutable());
            }
        }

        // 3. Rod whose ScrollValueBehaviour board is currently being adjusted
        BlockPos heldPos = CreateClient.VALUE_SETTINGS_HANDLER.interactHeldPos;
        if (heldPos != null && level.getBlockEntity(heldPos) instanceof DemagnetizingRodBlockEntity) {
            toRender.add(heldPos.immutable());
        }

        if (toRender.isEmpty())
            return;

        Outliner outliner = Outliner.getInstance();
        for (BlockPos pos : toRender) {
            if (!(level.getBlockEntity(pos) instanceof DemagnetizingRodBlockEntity rod))
                continue;
            AABB box = rod.getFieldBounds().inflate(INFLATE);
            int color = rod.isFieldActive() ? ACTIVE_CYAN : INACTIVE_COPPER;
            outliner.showAABB(slotKey(pos), box)
                    .colored(color)
                    .lineWidth(LINE_WIDTH);
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        DemagnetizingFieldTracker.clearClientPinned();
    }

    private static String slotKey(BlockPos pos) {
        return "demagnetizing_rod_" + pos.asLong();
    }
}
