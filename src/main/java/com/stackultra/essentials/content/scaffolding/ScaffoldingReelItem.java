package com.stackultra.essentials.content.scaffolding;

import com.stackultra.essentials.registry.AllDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.Optional;

public class ScaffoldingReelItem extends Item {

    private static final int BAR_COLOR = 0xD9A441;

    public ScaffoldingReelItem(Properties properties) {
        super(properties);
    }

    // ---------------------------------------------------------------- data helpers

    public static ScaffoldingReelContents getContents(ItemStack reel) {
        return reel.getOrDefault(AllDataComponents.SCAFFOLDING_REEL, ScaffoldingReelContents.EMPTY);
    }

    public static void setContents(ItemStack reel, ScaffoldingReelContents contents) {
        reel.set(AllDataComponents.SCAFFOLDING_REEL, contents);
    }

    /** Valid scaffolding stack: whitelisted id and a BlockItem for a ScaffoldingBlock (Create's extend it). */
    public static boolean isValidScaffolding(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem bi)
                || !(bi.getBlock() instanceof ScaffoldingBlock))
            return false;
        return ScaffoldingReelContents.isValidId(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static void playInsert(Player player) {
        player.playSound(SoundEvents.BUNDLE_INSERT, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
    }

    private static void playRemove(Player player) {
        player.playSound(SoundEvents.BUNDLE_REMOVE_ONE, 0.8F, 0.8F + player.level().getRandom().nextFloat() * 0.4F);
    }

    /** Moves as much of {@code source} as fits into the reel. Returns amount moved. */
    private static int load(ItemStack reel, ItemStack source) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(source.getItem());
        ScaffoldingReelContents c = getContents(reel);
        int n = c.insertable(id, source.getCount());
        if (n > 0) {
            setContents(reel, c.with(id, n));
            source.shrink(n);
        }
        return n;
    }

    private static Optional<Item> storedItem(ScaffoldingReelContents c) {
        return c.blockId().flatMap(BuiltInRegistries.ITEM::getOptional);
    }

    // ---------------------------------------------------------------- inventory interaction

    @Override
    public boolean overrideStackedOnOther(ItemStack reel, Slot slot, ClickAction action, Player player) {
        if (action != ClickAction.SECONDARY || !slot.allowModification(player))
            return false;
        ItemStack other = slot.getItem();
        if (other.isEmpty()) {
            ScaffoldingReelContents c = getContents(reel);
            Optional<Item> item = storedItem(c);
            if (item.isEmpty() || c.extractable() <= 0)
                return false;
            int n = c.extractable();
            ItemStack out = new ItemStack(item.get(), n);
            ItemStack rest = slot.safeInsert(out);
            int moved = n - rest.getCount();
            if (moved > 0) {
                setContents(reel, c.without(moved));
                playRemove(player);
            }
            return true;
        }
        if (isValidScaffolding(other)) {
            if (load(reel, other) > 0)
                playInsert(player);
            return true;
        }
        return false;
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack reel, ItemStack other, Slot slot, ClickAction action,
                                            Player player, SlotAccess access) {
        if (action != ClickAction.SECONDARY || !slot.allowModification(player))
            return false;
        if (other.isEmpty()) {
            ScaffoldingReelContents c = getContents(reel);
            Optional<Item> item = storedItem(c);
            if (item.isEmpty() || c.extractable() <= 0)
                return false;
            int n = c.extractable();
            setContents(reel, c.without(n));
            access.set(new ItemStack(item.get(), n));
            playRemove(player);
            return true;
        }
        if (isValidScaffolding(other)) {
            if (load(reel, other) > 0)
                playInsert(player);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- world interaction

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        ItemStack reel = ctx.getItemInHand();
        Level level = ctx.getLevel();
        ScaffoldingReelContents contents = getContents(reel);

        if (player != null && player.isShiftKeyDown()) {
            BlockState clicked = level.getBlockState(ctx.getClickedPos());
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(clicked.getBlock().asItem());
            if (clicked.getBlock() instanceof ScaffoldingBlock && contents.canAccept(id)) {
                if (contents.retrievalCap() <= 0) {
                    if (!level.isClientSide)
                        player.displayClientMessage(Component.translatable("createessentials.scaffolding_reel.full"), true);
                    return InteractionResult.FAIL;
                }
                if (level.isClientSide)
                    return InteractionResult.SUCCESS;
                return retrieve(ctx, reel, contents, clicked.getBlock(), id);
            }
        }

        Optional<Item> stored = storedItem(contents);
        if (stored.isEmpty() || !(stored.get() instanceof BlockItem blockItem)) {
            if (player != null && !level.isClientSide)
                player.displayClientMessage(Component.translatable("createessentials.scaffolding_reel.empty"), true);
            return InteractionResult.FAIL;
        }

        ItemStack temp = new ItemStack(blockItem, 1);
        UseOnContext tempCtx = new UseOnContext(level, player, ctx.getHand(), temp,
                new BlockHitResult(ctx.getClickLocation(), ctx.getClickedFace(), ctx.getClickedPos(), ctx.isInside()));
        InteractionResult result = blockItem.useOn(tempCtx);
        if (result.consumesAction() && !level.isClientSide
                && (player == null || !player.getAbilities().instabuild)) {
            setContents(reel, contents.without(1));
        }
        return result;
    }

    private InteractionResult retrieve(UseOnContext ctx, ItemStack reel, ScaffoldingReelContents contents,
                                       Block block, ResourceLocation id) {
        Player player = ctx.getPlayer();
        Level level = ctx.getLevel();
        List<BlockPos> found = ScaffoldingReelContents.collect(ctx.getClickedPos(), contents.retrievalCap(),
                pos -> level.getBlockState(pos).is(block) && level.mayInteract(player, pos));
        if (found.isEmpty())
            return InteractionResult.FAIL;

        for (BlockPos pos : found) {
            BlockState state = level.getBlockState(pos);
            // Flags 2|16: notify clients, skip neighbour shape updates so scaffolding doesn't drop items.
            level.setBlock(pos, state.getFluidState().createLegacyBlock(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        ScaffoldingReelContents updated = contents.with(id, found.size());
        setContents(reel, updated);

        BlockPos p = ctx.getClickedPos();
        level.playSound(null, p, SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, 0.4F, 1.7F);
        player.displayClientMessage(Component.translatable("createessentials.scaffolding_reel.collected",
                found.size(), block.getName(), updated.count(), ScaffoldingReelContents.MAX_CAPACITY), true);
        return InteractionResult.CONSUME;
    }

    // ---------------------------------------------------------------- visuals

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return getContents(stack).count() > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Mth.clamp(Math.round(13.0F * getContents(stack).count() / ScaffoldingReelContents.MAX_CAPACITY), 0, 13);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return BAR_COLOR;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        ScaffoldingReelContents c = getContents(stack);
        Optional<Item> item = storedItem(c);
        if (item.isEmpty()) {
            tooltip.add(Component.translatable("createessentials.scaffolding_reel.tooltip.empty").withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("createessentials.scaffolding_reel.tooltip.stored",
                    item.get().getDescription(), c.count(), ScaffoldingReelContents.MAX_CAPACITY).withStyle(ChatFormatting.GOLD));
        }
        tooltip.add(Component.translatable("createessentials.scaffolding_reel.tooltip.place").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("createessentials.scaffolding_reel.tooltip.collect").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("createessentials.scaffolding_reel.tooltip.inventory").withStyle(ChatFormatting.DARK_GRAY));
    }
}
