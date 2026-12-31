package com.stackultra.essentials.content.tape;

import com.stackultra.essentials.registry.AllDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Optional;

/**
 * Brass Tape Measure: supports Cuboid mode (right-click two blocks to measure the inclusive cuboid
 * between them) and Circle mode (right-click center, then edge to project an integer voxel circle
 * guide). Sneak + right-click clears an active measurement, or cycles mode when empty. All state
 * lives in the {@link TapeMeasureData} component; all mutations happen server-side. Hologram
 * rendering lives in the client-only {@code TapeMeasureClientHandler}.
 */
public class BrassTapeMeasureItem extends Item {

    public BrassTapeMeasureItem(Properties properties) {
        super(properties);
    }

    // ---------------------------------------------------------------- data helpers

    public static TapeMeasureData getData(ItemStack stack) {
        return stack.getOrDefault(AllDataComponents.TAPE_MEASURE, TapeMeasureData.EMPTY);
    }

    public static void setData(ItemStack stack, TapeMeasureData data) {
        if (data.isDefault())
            stack.remove(AllDataComponents.TAPE_MEASURE);
        else
            stack.set(AllDataComponents.TAPE_MEASURE, data);
    }

    public static MutableComponent modeName(TapeMeasureData.Mode mode) {
        return Component.translatable(mode == TapeMeasureData.Mode.CIRCLE
                ? "createessentials.brass_tape_measure.mode.circle"
                : "createessentials.brass_tape_measure.mode.box");
    }

    public static MutableComponent summary(TapeMeasureData.Measurement m) {
        return Component.translatable("createessentials.brass_tape_measure.summary",
                m.sizeString(), m.centerString(), m.volume());
    }

    public static MutableComponent circleSummary(TapeMeasureData.CircleMeasurement c) {
        return Component.translatable("createessentials.brass_tape_measure.circle.summary",
                c.radius(), c.diameter(), c.blockCount(), c.centerString());
    }

    public static MutableComponent circlePreview(TapeMeasureData.CircleMeasurement c) {
        return Component.translatable("createessentials.brass_tape_measure.circle.preview",
                c.radius(), c.diameter(), c.blockCount());
    }

    private static String pos(BlockPos p) {
        return p.getX() + ", " + p.getY() + ", " + p.getZ();
    }

    private static void play(Level level, Player player, SoundEvent sound, float volume, float pitch) {
        level.playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
    }

    // ---------------------------------------------------------------- interaction

    /** Runs before block interaction so measuring works on any block (chests, machines, ...). */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null)
            return InteractionResult.PASS;
        Level level = context.getLevel();
        if (!level.isClientSide) {
            if (player.isSecondaryUseActive())
                clearOrCycleMode(stack, level, player);
            else
                mark(stack, level, player, context.getClickedPos());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isSecondaryUseActive())
            return InteractionResultHolder.pass(stack);
        if (!level.isClientSide)
            clearOrCycleMode(stack, level, player);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void mark(ItemStack stack, Level level, Player player, BlockPos clicked) {
        ResourceLocation dim = level.dimension().location();
        TapeMeasureData data = getData(stack);
        if (data.clickStartsNew(dim)) {
            TapeMeasureData started = data.withStart(clicked, dim);
            setData(stack, started);
            play(level, player, SoundEvents.TRIPWIRE_CLICK_ON, 0.6F, 1.6F);
            String key = started.mode() == TapeMeasureData.Mode.CIRCLE
                    ? "createessentials.brass_tape_measure.circle.center"
                    : "createessentials.brass_tape_measure.point_a";
            player.displayClientMessage(Component.translatable(key, pos(clicked))
                    .withStyle(ChatFormatting.GOLD), true);
            return;
        }
        TapeMeasureData done = data.withB(clicked);
        setData(stack, done);
        play(level, player, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.5F, 1.5F);
        if (done.mode() == TapeMeasureData.Mode.CIRCLE) {
            done.circleMeasurement().ifPresent(c ->
                    player.displayClientMessage(circleSummary(c).withStyle(ChatFormatting.GOLD), true));
        } else {
            done.measurement().ifPresent(m ->
                    player.displayClientMessage(summary(m).withStyle(ChatFormatting.GOLD), true));
        }
    }

    private static void clearOrCycleMode(ItemStack stack, Level level, Player player) {
        TapeMeasureData data = getData(stack);
        if (!data.isEmpty()) {
            setData(stack, data.cleared());
            play(level, player, SoundEvents.FISHING_BOBBER_RETRIEVE, 0.5F, 1.4F);
            player.displayClientMessage(Component.translatable("createessentials.brass_tape_measure.cleared")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        TapeMeasureData next = data.cycleMode();
        setData(stack, next);
        float pitch = next.mode() == TapeMeasureData.Mode.CIRCLE ? 1.35F : 1.05F;
        play(level, player, SoundEvents.UI_BUTTON_CLICK.value(), 0.45F, pitch);
        player.displayClientMessage(Component.translatable(
                        "createessentials.brass_tape_measure.mode_switched", modeName(next.mode()))
                .withStyle(ChatFormatting.AQUA), true);
    }

    // ---------------------------------------------------------------- tooltip

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        TapeMeasureData data = getData(stack);
        tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.mode",
                        modeName(data.mode()).withStyle(ChatFormatting.AQUA))
                .withStyle(ChatFormatting.GRAY));

        if (data.mode() == TapeMeasureData.Mode.CIRCLE) {
            Optional<TapeMeasureData.CircleMeasurement> circle = data.circleMeasurement();
            if (circle.isPresent()) {
                TapeMeasureData.CircleMeasurement c = circle.get();
                tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.circle_size",
                                c.radius(), c.diameter())
                        .withStyle(ChatFormatting.GOLD));
                tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.total", c.blockCount())
                        .withStyle(ChatFormatting.GRAY));
                tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.center", c.centerString())
                        .withStyle(ChatFormatting.GRAY));
            } else if (data.posA().isPresent()) {
                tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.center", pos(data.posA().get()))
                        .withStyle(ChatFormatting.GOLD));
            } else {
                tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.none")
                        .withStyle(ChatFormatting.GRAY));
            }
            return;
        }

        Optional<TapeMeasureData.Measurement> m = data.measurement();
        if (m.isPresent()) {
            TapeMeasureData.Measurement mm = m.get();
            tooltip.add(Component.literal(mm.sizeString()).withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.total", mm.volume())
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.center", mm.centerString())
                    .withStyle(ChatFormatting.GRAY));
        } else if (data.posA().isPresent()) {
            tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.point_a", pos(data.posA().get()))
                    .withStyle(ChatFormatting.GOLD));
        } else {
            tooltip.add(Component.translatable("createessentials.brass_tape_measure.tooltip.none").withStyle(ChatFormatting.GRAY));
        }
    }
}
