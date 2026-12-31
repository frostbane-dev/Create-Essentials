package com.stackultra.essentials.client;

import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.content.tape.BrassTapeMeasureItem;
import com.stackultra.essentials.content.tape.TapeMeasureData;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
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
 * Client-only hologram for the Brass Tape Measure, drawn with Create/Catnip's {@link Outliner}.
 * Finds the first tape measure in the local player's inventory whose measurement belongs to the
 * current dimension and keeps its cuboid or circle guide outlines alive each tick, explicitly
 * clearing stale outline slots when canceled, cleared, or switching modes.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = CreateEssentials.MOD_ID, value = Dist.CLIENT)
public final class TapeMeasureClientHandler {

    private static final int BRASS = 0xE0B050;
    private static final int BRASS_SOFT = 0xB8893A;
    private static final int CENTER = 0x7FE8F0;

    private static final float OUTER_WIDTH = 1 / 16f;
    private static final float INNER_WIDTH = 1 / 24f;
    private static final double INFLATE = 1 / 128d;

    private static final Object SLOT_A = new Object();
    private static final Object SLOT_BOX = new Object();
    private static final Object SLOT_CENTER = new Object();
    private static final Object SLOT_PREVIEW = new Object();
    private static final Object SLOT_CIRCLE = new Object();

    private static boolean wasShowingTapeHud = false;
    private static boolean hasActiveOutlines = false;

    private TapeMeasureClientHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            clearAllOutlines();
            wasShowingTapeHud = false;
            return;
        }
        if (mc.isPaused())
            return;

        boolean showingHud = false;
        ResourceLocation dim = mc.level.dimension().location();
        ItemStack tape = findActiveTape(player.getInventory(), dim);
        if (!tape.isEmpty()) {
            TapeMeasureData data = BrassTapeMeasureItem.getData(tape);
            Outliner outliner = Outliner.getInstance();
            hasActiveOutlines = true;

            if (data.mode() == TapeMeasureData.Mode.CIRCLE) {
                showingHud = renderCircle(mc, player, tape, data, outliner);
            } else {
                showingHud = renderCuboid(mc, player, tape, data, outliner);
            }
        } else {
            clearAllOutlines();
        }

        if (showingHud) {
            wasShowingTapeHud = true;
        } else if (wasShowingTapeHud) {
            if (!isHoldingTape(player)) {
                player.displayClientMessage(Component.empty(), true);
            }
            wasShowingTapeHud = false;
        }
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAllOutlines();
        wasShowingTapeHud = false;
    }

    private static boolean renderCuboid(
            Minecraft mc,
            LocalPlayer player,
            ItemStack tape,
            TapeMeasureData data,
            Outliner outliner
    ) {
        outliner.remove(SLOT_CIRCLE);

        if (data.isComplete()) {
            outliner.remove(SLOT_A);
            outliner.remove(SLOT_PREVIEW);
            TapeMeasureData.Measurement m = data.measurement().orElseThrow();
            outliner.showAABB(SLOT_BOX, box(m.min(), m.max()).inflate(INFLATE))
                    .colored(BRASS)
                    .lineWidth(OUTER_WIDTH);
            outliner.showAABB(SLOT_CENTER, box(m.centerMin(), m.centerMax()).deflate(INFLATE * 4))
                    .colored(CENTER)
                    .lineWidth(INNER_WIDTH);
            if (isHeld(player, tape)) {
                player.displayClientMessage(BrassTapeMeasureItem.summary(m).withStyle(ChatFormatting.GOLD), true);
                return true;
            }
            return false;
        }

        outliner.remove(SLOT_BOX);
        outliner.remove(SLOT_CENTER);
        BlockPos a = data.posA().orElseThrow();
        outliner.showAABB(SLOT_A, box(a, a).inflate(INFLATE))
                .colored(BRASS_SOFT)
                .lineWidth(INNER_WIDTH);

        if (isHeld(player, tape)) {
            HitResult hit = mc.hitResult;
            if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
                TapeMeasureData.Measurement preview = new TapeMeasureData.Measurement(a, bhr.getBlockPos());
                outliner.showAABB(SLOT_PREVIEW, box(preview.min(), preview.max()).inflate(INFLATE * 2))
                        .colored(BRASS)
                        .lineWidth(OUTER_WIDTH);
                player.displayClientMessage(Component.translatable("createessentials.brass_tape_measure.preview",
                        preview.sizeString(), preview.volume()).withStyle(ChatFormatting.YELLOW), true);
                return true;
            }
        }
        outliner.remove(SLOT_PREVIEW);
        return false;
    }

    private static boolean renderCircle(
            Minecraft mc,
            LocalPlayer player,
            ItemStack tape,
            TapeMeasureData data,
            Outliner outliner
    ) {
        outliner.remove(SLOT_A);
        outliner.remove(SLOT_BOX);
        outliner.remove(SLOT_PREVIEW);

        if (data.isComplete()) {
            TapeMeasureData.CircleMeasurement circle = data.circleMeasurement().orElseThrow();
            outliner.showCluster(SLOT_CIRCLE, circle.outlineBlocks())
                    .colored(BRASS)
                    .lineWidth(OUTER_WIDTH);
            outliner.showAABB(SLOT_CENTER, box(circle.center(), circle.center()).deflate(INFLATE * 4))
                    .colored(CENTER)
                    .lineWidth(INNER_WIDTH);
            if (isHeld(player, tape)) {
                player.displayClientMessage(BrassTapeMeasureItem.circleSummary(circle).withStyle(ChatFormatting.GOLD), true);
                return true;
            }
            return false;
        }

        BlockPos center = data.posA().orElseThrow();
        outliner.showAABB(SLOT_CENTER, box(center, center).deflate(INFLATE * 4))
                .colored(CENTER)
                .lineWidth(INNER_WIDTH);

        if (isHeld(player, tape)) {
            HitResult hit = mc.hitResult;
            if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
                TapeMeasureData.CircleMeasurement preview =
                        TapeMeasureData.CircleMeasurement.fromPoints(center, bhr.getBlockPos());
                outliner.showCluster(SLOT_CIRCLE, preview.outlineBlocks())
                        .colored(BRASS)
                        .lineWidth(OUTER_WIDTH);
                player.displayClientMessage(BrassTapeMeasureItem.circlePreview(preview).withStyle(ChatFormatting.YELLOW), true);
                return true;
            }
        }
        outliner.remove(SLOT_CIRCLE);
        return false;
    }

    private static void clearAllOutlines() {
        if (!hasActiveOutlines)
            return;
        Outliner outliner = Outliner.getInstance();
        outliner.remove(SLOT_A);
        outliner.remove(SLOT_BOX);
        outliner.remove(SLOT_CENTER);
        outliner.remove(SLOT_PREVIEW);
        outliner.remove(SLOT_CIRCLE);
        hasActiveOutlines = false;
    }

    /** Main hand, then offhand, then the rest of the inventory. */
    private static ItemStack findActiveTape(Inventory inv, ResourceLocation dim) {
        ItemStack main = inv.player.getItemInHand(InteractionHand.MAIN_HAND);
        if (isActive(main, dim))
            return main;
        ItemStack off = inv.player.getItemInHand(InteractionHand.OFF_HAND);
        if (isActive(off, dim))
            return off;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (isActive(s, dim))
                return s;
        }
        return ItemStack.EMPTY;
    }

    private static boolean isActive(ItemStack stack, ResourceLocation dim) {
        if (!(stack.getItem() instanceof BrassTapeMeasureItem))
            return false;
        TapeMeasureData d = BrassTapeMeasureItem.getData(stack);
        return !d.isEmpty() && d.isInDimension(dim);
    }

    private static boolean isHeld(LocalPlayer player, ItemStack tape) {
        return player.getMainHandItem() == tape || player.getOffhandItem() == tape;
    }

    private static boolean isHoldingTape(LocalPlayer player) {
        return player.getMainHandItem().getItem() instanceof BrassTapeMeasureItem
                || player.getOffhandItem().getItem() instanceof BrassTapeMeasureItem;
    }

    private static AABB box(BlockPos min, BlockPos max) {
        return new AABB(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1, max.getZ() + 1);
    }
}
