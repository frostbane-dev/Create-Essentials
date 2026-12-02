package com.stackultra.essentials.content.fluid;

import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.content.fluids.tank.FluidTankBlock;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.fluid.SmartFluidTankBehaviour;
import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.registry.AllDataComponents;
import com.stackultra.essentials.registry.AllItems;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidHandlerItemStack;

import javax.annotation.Nullable;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

/**
 * Portable Fluid Tank: stylized miniature Create Fluid Tank / portable flask-dispenser holding
 * up to 8,000 mB (8 buckets) of a single fluid type, backed by {@link AllDataComponents#FLUID_CONTENT}
 * and exposed via {@link Capabilities.FluidHandler#ITEM}.
 *
 * <ul>
 *     <li>Right-click fluid container / Create tank / basin / spout / cauldron:
 *         extracts up to 1,000 mB if empty; pours up to 1,000 mB if non-empty (falling back to
 *         extracting matching fluid if the target container is full).</li>
 *     <li>Right-click Create Item Drain with a non-empty tank: drains up to 1,000 mB into the drain.</li>
 *     <li>Sneak + right-click fluid container / drain / cauldron: extracts up to 1,000 mB of matching fluid.</li>
 *     <li>Right-click fluid source block: absorbs 1,000 mB into tank.</li>
 *     <li>Sneak + right-click solid block face: safely places 1,000 mB into the world.</li>
 * </ul>
 */
public class PortableFluidTankItem extends Item {

    public static final int CAPACITY = 8 * FluidType.BUCKET_VOLUME;
    public static final int TRANSFER_AMOUNT = FluidType.BUCKET_VOLUME;
    public static final int FILL_LEVELS = 8;

    public static final ResourceLocation FLUID_FILL_PROPERTY =
            ResourceLocation.fromNamespaceAndPath(CreateEssentials.MOD_ID, "fluid_fill");

    private static final int BAR_SEGMENTS = 10;
    private static final int DEFAULT_BAR_COLOR = 0x55B8E8;
    private static final int WATER_COLOR = 0x3F76E4;
    private static final int LAVA_COLOR = 0xE85A19;
    private static final int HONEY_COLOR = 0xE8A723;
    private static final int CHOCOLATE_COLOR = 0x6E3B23;
    private static final int TEA_COLOR = 0xA66E4E;
    private static final int MILK_COLOR = 0xECECEC;

    /** Client-registered tint resolver so this common class never imports client-only APIs. */
    private static volatile ToIntFunction<FluidStack> clientColorResolver = stack -> -1;

    public enum TransferDirection {
        NONE,
        TO_TARGET,
        FROM_TARGET
    }

    public record BlockTransferResult(TransferDirection direction, FluidStack moved, ItemStack updatedStack) {
        public static BlockTransferResult none(ItemStack stack) {
            return new BlockTransferResult(TransferDirection.NONE, FluidStack.EMPTY, stack);
        }

        public boolean succeeded() {
            return direction != TransferDirection.NONE && !moved.isEmpty();
        }
    }

    public PortableFluidTankItem(Properties properties) {
        super(properties);
    }

    public static void registerClientColorResolver(ToIntFunction<FluidStack> resolver) {
        clientColorResolver = resolver != null ? resolver : stack -> -1;
    }

    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(
                Capabilities.FluidHandler.ITEM,
                (stack, ctx) -> createHandler(stack),
                AllItems.PORTABLE_FLUID_TANK.get()
        );
    }

    // ---------------------------------------------------------------- data & capability helpers

    public static FluidHandlerItemStack createHandler(ItemStack stack) {
        return new FluidHandlerItemStack(() -> AllDataComponents.FLUID_CONTENT, stack, CAPACITY);
    }

    public static FluidStack getFluid(ItemStack stack) {
        return stack.getOrDefault(AllDataComponents.FLUID_CONTENT, SimpleFluidContent.EMPTY).copy();
    }

    public static void setFluid(ItemStack stack, FluidStack fluid) {
        if (fluid == null || fluid.isEmpty()) {
            stack.remove(AllDataComponents.FLUID_CONTENT);
            return;
        }
        int clamped = Mth.clamp(fluid.getAmount(), 0, CAPACITY);
        if (clamped <= 0) {
            stack.remove(AllDataComponents.FLUID_CONTENT);
        } else {
            stack.set(AllDataComponents.FLUID_CONTENT, SimpleFluidContent.copyOf(fluid.copyWithAmount(clamped)));
        }
    }

    public static int getFluidAmount(ItemStack stack) {
        return stack.getOrDefault(AllDataComponents.FLUID_CONTENT, SimpleFluidContent.EMPTY).getAmount();
    }

    public static int getRemainingCapacity(ItemStack stack) {
        return Math.max(0, CAPACITY - getFluidAmount(stack));
    }

    /**
     * Normalized stepped fill property in {@code [0.0, 1.0]} matching the 8 discrete 1,000 mB
     * liquid fill model overrides ({@code 0.0} when empty, {@code 0.125..1.0} for steps 1..8).
     */
    public static float getFillLevelProperty(ItemStack stack) {
        int amount = getFluidAmount(stack);
        if (amount <= 0)
            return 0.0F;
        int step = Mth.clamp((int) Math.ceil((double) amount * FILL_LEVELS / CAPACITY), 1, FILL_LEVELS);
        return step / (float) FILL_LEVELS;
    }

    /**
     * Transfers up to {@code maxAmount} mB from the portable tank into {@code target}.
     * In creative mode, fluid is still inserted into {@code target} without depleting the tank.
     */
    public static FluidStack transferToTarget(ItemStack tankStack, IFluidHandler target, int maxAmount, boolean creative) {
        if (maxAmount <= 0 || target == null)
            return FluidStack.EMPTY;

        FluidStack stored = getFluid(tankStack);
        if (stored.isEmpty())
            return FluidStack.EMPTY;

        int attempt = Math.min(maxAmount, stored.getAmount());
        FluidStack toPush = stored.copyWithAmount(attempt);
        int accepted = target.fill(toPush, IFluidHandler.FluidAction.SIMULATE);
        if (accepted <= 0)
            return FluidStack.EMPTY;

        FluidHandlerItemStack tankHandler = createHandler(tankStack);
        FluidStack drained = creative
                ? stored.copyWithAmount(accepted)
                : tankHandler.drain(stored.copyWithAmount(accepted), IFluidHandler.FluidAction.EXECUTE);
        if (drained.isEmpty())
            return FluidStack.EMPTY;

        int filled = target.fill(drained, IFluidHandler.FluidAction.EXECUTE);
        if (!creative && filled < drained.getAmount()) {
            // Return any unaccepted remainder safely.
            tankHandler.fill(drained.copyWithAmount(drained.getAmount() - filled), IFluidHandler.FluidAction.EXECUTE);
        }
        return filled > 0 ? drained.copyWithAmount(filled) : FluidStack.EMPTY;
    }

    /**
     * Extracts up to {@code maxAmount} mB from {@code target} into the portable tank,
     * matching the currently stored fluid if non-empty.
     */
    public static FluidStack drainFromTarget(ItemStack tankStack, IFluidHandler target, int maxAmount) {
        if (maxAmount <= 0 || target == null)
            return FluidStack.EMPTY;

        int freeSpace = getRemainingCapacity(tankStack);
        if (freeSpace <= 0)
            return FluidStack.EMPTY;

        int toExtract = Math.min(maxAmount, freeSpace);
        FluidHandlerItemStack tankHandler = createHandler(tankStack);
        FluidStack stored = getFluid(tankStack);

        if (!stored.isEmpty()) {
            // Request the exact stored fluid so multi-fluid handlers (e.g. Create Basins) match properly.
            FluidStack request = stored.copyWithAmount(toExtract);
            FluidStack simDrained = target.drain(request, IFluidHandler.FluidAction.SIMULATE);
            if (simDrained.isEmpty())
                return FluidStack.EMPTY;
            int simAccepted = tankHandler.fill(simDrained, IFluidHandler.FluidAction.SIMULATE);
            if (simAccepted <= 0)
                return FluidStack.EMPTY;

            FluidStack drained = target.drain(stored.copyWithAmount(simAccepted), IFluidHandler.FluidAction.EXECUTE);
            if (drained.isEmpty())
                return FluidStack.EMPTY;
            int filled = tankHandler.fill(drained, IFluidHandler.FluidAction.EXECUTE);
            if (filled < drained.getAmount()) {
                target.fill(drained.copyWithAmount(drained.getAmount() - filled), IFluidHandler.FluidAction.EXECUTE);
            }
            return filled > 0 ? drained.copyWithAmount(filled) : FluidStack.EMPTY;
        }

        FluidStack simDrained = target.drain(toExtract, IFluidHandler.FluidAction.SIMULATE);
        if (simDrained.isEmpty())
            return FluidStack.EMPTY;
        int simAccepted = tankHandler.fill(simDrained, IFluidHandler.FluidAction.SIMULATE);
        if (simAccepted <= 0)
            return FluidStack.EMPTY;

        FluidStack drained = target.drain(simDrained.copyWithAmount(simAccepted), IFluidHandler.FluidAction.EXECUTE);
        if (drained.isEmpty())
            return FluidStack.EMPTY;
        int filled = tankHandler.fill(drained, IFluidHandler.FluidAction.EXECUTE);
        if (filled < drained.getAmount()) {
            target.fill(drained.copyWithAmount(drained.getAmount() - filled), IFluidHandler.FluidAction.EXECUTE);
        }
        return filled > 0 ? drained.copyWithAmount(filled) : FluidStack.EMPTY;
    }

    /**
     * Unified bucket-like interaction against any {@link IFluidHandler} block (Create Fluid Tank,
     * Basin, Spout, or third-party tanks):
     * <ul>
     *     <li>Sneaking: always extracts up to {@code maxAmount} of matching fluid from {@code target}.</li>
     *     <li>Normal click when empty: automatically extracts up to {@code maxAmount} from {@code target}.</li>
     *     <li>Normal click when holding fluid: pours up to {@code maxAmount} into {@code target}, or
     *         if {@code target} cannot accept more, falls back to extracting matching fluid.</li>
     * </ul>
     */
    public static BlockTransferResult interactWithFluidHandler(
            ItemStack tankStack, IFluidHandler target, int maxAmount, boolean sneaking, boolean creative) {
        if (target == null || maxAmount <= 0)
            return BlockTransferResult.none(tankStack);

        if (sneaking) {
            FluidStack extracted = drainFromTarget(tankStack, target, maxAmount);
            return extracted.isEmpty()
                    ? BlockTransferResult.none(tankStack)
                    : new BlockTransferResult(TransferDirection.FROM_TARGET, extracted, tankStack);
        }

        FluidStack stored = getFluid(tankStack);
        if (stored.isEmpty()) {
            FluidStack extracted = drainFromTarget(tankStack, target, maxAmount);
            return extracted.isEmpty()
                    ? BlockTransferResult.none(tankStack)
                    : new BlockTransferResult(TransferDirection.FROM_TARGET, extracted, tankStack);
        }

        FluidStack poured = transferToTarget(tankStack, target, maxAmount, creative);
        if (!poured.isEmpty()) {
            return new BlockTransferResult(TransferDirection.TO_TARGET, poured, tankStack);
        }

        if (getRemainingCapacity(tankStack) > 0) {
            FluidStack extracted = drainFromTarget(tankStack, target, maxAmount);
            if (!extracted.isEmpty()) {
                return new BlockTransferResult(TransferDirection.FROM_TARGET, extracted, tankStack);
            }
        }

        return BlockTransferResult.none(tankStack);
    }

    // ---------------------------------------------------------------- interactions

    /**
     * Runs before block interaction so fluid transfers with Create tanks, drains, basins, spouts,
     * and vanilla cauldrons behave consistently without accidentally triggering unrelated block actions.
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null)
            return InteractionResult.PASS;

        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Direction face = context.getClickedFace();
        InteractionHand hand = context.getHand();
        BlockState state = level.getBlockState(pos);

        if (isSupportedCauldron(state)) {
            if (!level.mayInteract(player, pos))
                return InteractionResult.FAIL;
            if (level.isClientSide)
                return InteractionResult.SUCCESS;
            return interactWithCauldron(level, player, hand, pos, state, stack);
        }

        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (isCreateFluidTank(state, blockEntity)) {
            return InteractionResult.FAIL;
        }
        if (blockEntity instanceof ItemDrainBlockEntity drainBe) {
            if (!level.mayInteract(player, pos))
                return InteractionResult.FAIL;
            return handleItemDrain(level, player, hand, pos, stack, drainBe);
        }

        IFluidHandler target = findBlockFluidHandler(level, pos, face);
        if (target == null)
            return InteractionResult.PASS;

        if (!level.mayInteract(player, pos))
            return InteractionResult.FAIL;
        if (level.isClientSide)
            return InteractionResult.SUCCESS;

        return handleBlockFluidHandler(level, player, hand, pos, stack, target);
    }

    /**
     * Sneak + Right-Click on a non-fluid-handler block places 1,000 mB of stored fluid into the world.
     * Normal Right-Click returns PASS so world fluid source pickup can run in {@link #use}.
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isSecondaryUseActive())
            return InteractionResult.PASS;

        Level level = context.getLevel();
        InteractionHand hand = context.getHand();
        ItemStack stack = context.getItemInHand();
        BlockPos clickedPos = context.getClickedPos();
        Direction face = context.getClickedFace();
        FluidStack stored = getFluid(stack);

        if (stored.isEmpty()) {
            if (!level.isClientSide)
                sendEmptyStatus(player);
            return InteractionResult.FAIL;
        }
        if (stored.getAmount() < TRANSFER_AMOUNT) {
            if (!level.isClientSide) {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.not_enough",
                                formatAmount(TRANSFER_AMOUNT)).withStyle(ChatFormatting.RED),
                        true);
            }
            return InteractionResult.FAIL;
        }

        Fluid fluid = stored.getFluid();
        BlockState clickedState = level.getBlockState(clickedPos);
        if (isCreateFluidTank(clickedState, level.getBlockEntity(clickedPos)))
            return InteractionResult.FAIL;
        boolean canPlaceInClicked = clickedState.getBlock() instanceof LiquidBlockContainer container
                && container.canPlaceLiquid(player, level, clickedPos, clickedState, fluid);
        BlockPos placePos = canPlaceInClicked ? clickedPos : clickedPos.relative(face);

        if (!level.mayInteract(player, placePos) || !player.mayUseItemAt(placePos, face, stack))
            return InteractionResult.FAIL;

        if (level.isClientSide)
            return InteractionResult.SUCCESS;

        boolean creative = player.getAbilities().instabuild;
        FluidStack toPlace = stored.copyWithAmount(TRANSFER_AMOUNT);
        ItemStack workingStack = creative ? stack.copy() : stack;
        FluidHandlerItemStack workingHandler = createHandler(workingStack);

        boolean placed = FluidUtil.tryPlaceFluid(player, level, hand, placePos, workingHandler, toPlace);
        if (!placed)
            return InteractionResult.FAIL;

        if (!creative) {
            syncHandStack(player, hand, workingHandler.getContainer());
        }

        // FluidUtil.tryPlaceFluid passes `player` to level.playSound, which skips playback for that player
        // when called server-only; emit the sound for the placing player as well.
        if (!fluid.getFluidType().isVaporizedOnPlacement(level, placePos, toPlace)) {
            SoundEvent emptySound = getEmptySound(toPlace);
            player.playNotifySound(emptySound, SoundSource.BLOCKS, 1.0F, 1.0F);
        }

        level.gameEvent(player, GameEvent.FLUID_PLACE, placePos);
        sendFluidStatus(player, player.getItemInHand(hand), toPlace);
        return InteractionResult.CONSUME;
    }

    /**
     * Normal Right-Click targeting a world fluid source block absorbs 1,000 mB into the tank.
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isSecondaryUseActive())
            return InteractionResultHolder.pass(stack);

        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK)
            return InteractionResultHolder.pass(stack);

        BlockPos pos = hit.getBlockPos();
        Direction face = hit.getDirection();
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, face, stack))
            return InteractionResultHolder.fail(stack);

        FluidState fluidState = level.getFluidState(pos);
        BlockState blockState = level.getBlockState(pos);
        if (fluidState.isEmpty() || !fluidState.isSource() || !(blockState.getBlock() instanceof BucketPickup pickup))
            return InteractionResultHolder.pass(stack);

        FluidStack candidate = new FluidStack(fluidState.getType(), TRANSFER_AMOUNT);
        FluidHandlerItemStack handler = createHandler(stack);
        if (handler.fill(candidate, IFluidHandler.FluidAction.SIMULATE) < TRANSFER_AMOUNT) {
            if (!level.isClientSide) {
                FluidStack current = getFluid(stack);
                if (!current.isEmpty() && !FluidStack.isSameFluidSameComponents(current, candidate)) {
                    player.displayClientMessage(
                            Component.translatable("createessentials.portable_fluid_tank.mismatch",
                                    current.getHoverName()).withStyle(ChatFormatting.RED),
                            true);
                } else {
                    sendFullStatus(player, stack);
                }
            }
            return InteractionResultHolder.fail(stack);
        }

        if (level.isClientSide)
            return InteractionResultHolder.success(stack);

        ItemStack pickedBucket = pickup.pickupBlock(player, level, pos, blockState);
        if (pickedBucket.isEmpty())
            return InteractionResultHolder.fail(stack);

        FluidStack pickedFluid = FluidUtil.getFluidContained(pickedBucket).orElse(candidate);
        if (pickedFluid.isEmpty())
            pickedFluid = candidate;

        FluidStack toInsert = pickedFluid.copyWithAmount(TRANSFER_AMOUNT);
        if (handler.fill(toInsert, IFluidHandler.FluidAction.SIMULATE) < TRANSFER_AMOUNT) {
            level.setBlock(pos, blockState, 11);
            return InteractionResultHolder.fail(stack);
        }

        int filled = handler.fill(toInsert, IFluidHandler.FluidAction.EXECUTE);
        if (filled < TRANSFER_AMOUNT) {
            if (filled > 0) {
                handler.drain(pickedFluid.copyWithAmount(filled), IFluidHandler.FluidAction.EXECUTE);
            }
            level.setBlock(pos, blockState, 11);
            return InteractionResultHolder.fail(stack);
        }

        ItemStack updated = handler.getContainer();
        syncHandStack(player, hand, updated);

        SoundEvent fillSound = getFillSound(pickedFluid, pickup, blockState);
        level.playSound(null, pos, fillSound, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
        sendFluidStatus(player, updated, pickedFluid);
        return InteractionResultHolder.consume(updated);
    }

    // ---------------------------------------------------------------- block / drain / cauldron helpers

    public static boolean isCreateFluidTank(@Nullable BlockState state, @Nullable BlockEntity blockEntity) {
        if (blockEntity instanceof FluidTankBlockEntity)
            return true;
        if (state == null)
            return false;
        if (state.getBlock() instanceof FluidTankBlock)
            return true;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id != null && "create".equals(id.getNamespace())
                && ("fluid_tank".equals(id.getPath()) || "creative_fluid_tank".equals(id.getPath()));
    }

    @Nullable
    private static IFluidHandler findBlockFluidHandler(Level level, BlockPos pos, Direction face) {
        IFluidHandler sided = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, face);
        if (sided != null)
            return sided;
        return level.getCapability(Capabilities.FluidHandler.BLOCK, pos, null);
    }

    private static boolean isSupportedCauldron(BlockState state) {
        return state.is(Blocks.CAULDRON) || state.is(Blocks.WATER_CAULDRON) || state.is(Blocks.LAVA_CAULDRON);
    }

    private static void syncHandStack(Player player, InteractionHand hand, ItemStack stack) {
        player.setItemInHand(hand, stack);
        if (!player.level().isClientSide) {
            player.inventoryMenu.broadcastChanges();
        }
    }

    /**
     * Handles Create's {@link ItemDrainBlockEntity}, whose internal {@link SmartFluidTankBehaviour}
     * calls {@code forbidInsertion()} by default (temporarily unlocked by {@code ItemDrainBlock}
     * during manual bucket/container emptying).
     */
    private InteractionResult handleItemDrain(
            Level level, Player player, InteractionHand hand, BlockPos pos, ItemStack stack, ItemDrainBlockEntity drainBe) {
        SmartFluidTankBehaviour drainTank = BlockEntityBehaviour.get(level, pos, SmartFluidTankBehaviour.TYPE);
        if (drainTank == null)
            return InteractionResult.PASS;

        boolean sneaking = player.isSecondaryUseActive();
        FluidStack stored = getFluid(stack);

        // If empty tank & drain is empty while holding a physical item on top, let ItemDrainBlock pick up the item.
        if (!sneaking && stored.isEmpty() && drainTank.getPrimaryHandler().isEmpty() && !drainBe.getHeldItemStack().isEmpty()) {
            return InteractionResult.PASS;
        }

        if (level.isClientSide)
            return InteractionResult.SUCCESS;

        if (sneaking || stored.isEmpty()) {
            if (getRemainingCapacity(stack) <= 0) {
                sendFullStatus(player, stack);
                return InteractionResult.CONSUME;
            }
            FluidStack extracted = drainFromTarget(stack, drainTank.getCapability(), TRANSFER_AMOUNT);
            if (extracted.isEmpty()) {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.target_empty")
                                .withStyle(ChatFormatting.GRAY),
                        true);
                return InteractionResult.CONSUME;
            }
            syncHandStack(player, hand, stack);
            drainBe.notifyUpdate();
            level.playSound(null, pos, getFillSound(extracted, null, null), SoundSource.BLOCKS, 0.85F, 1.0F);
            sendFluidStatus(player, stack, extracted);
            return InteractionResult.CONSUME;
        }

        // Normal Right-Click with a non-empty tank: temporarily allow insertion just like ItemDrainBlock.useItemOn
        FluidStack moved;
        drainTank.allowInsertion();
        try {
            moved = transferToTarget(stack, drainTank.getCapability(), TRANSFER_AMOUNT, player.getAbilities().instabuild);
        } finally {
            drainTank.forbidInsertion();
        }

        if (moved.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("createessentials.portable_fluid_tank.target_full")
                            .withStyle(ChatFormatting.GRAY),
                    true);
            return InteractionResult.CONSUME;
        }

        syncHandStack(player, hand, stack);
        drainBe.notifyUpdate();
        level.playSound(null, pos, getEmptySound(moved), SoundSource.BLOCKS, 0.85F, 1.0F);
        sendFluidStatus(player, stack, moved);
        return InteractionResult.CONSUME;
    }

    private InteractionResult handleBlockFluidHandler(
            Level level, Player player, InteractionHand hand, BlockPos pos, ItemStack stack, IFluidHandler target) {
        boolean sneaking = player.isSecondaryUseActive();
        boolean creative = player.getAbilities().instabuild;

        if (sneaking && getRemainingCapacity(stack) <= 0) {
            sendFullStatus(player, stack);
            return InteractionResult.CONSUME;
        }

        FluidStack before = getFluid(stack);
        BlockTransferResult result = interactWithFluidHandler(stack, target, TRANSFER_AMOUNT, sneaking, creative);

        if (!result.succeeded()) {
            if (sneaking || before.isEmpty()) {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.target_empty")
                                .withStyle(ChatFormatting.GRAY),
                        true);
            } else {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.target_full")
                                .withStyle(ChatFormatting.GRAY),
                        true);
            }
            return InteractionResult.CONSUME;
        }

        syncHandStack(player, hand, result.updatedStack());
        SoundEvent sound = result.direction() == TransferDirection.TO_TARGET
                ? getEmptySound(result.moved())
                : getFillSound(result.moved(), null, null);
        level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.85F, 1.0F);
        sendFluidStatus(player, result.updatedStack(), result.moved());
        return InteractionResult.CONSUME;
    }

    private InteractionResult interactWithCauldron(
            Level level, Player player, InteractionHand hand, BlockPos pos, BlockState state, ItemStack stack) {
        boolean sneaking = player.isSecondaryUseActive();
        FluidStack stored = getFluid(stack);
        FluidHandlerItemStack handler = createHandler(stack);

        boolean cauldronFullWater = state.is(Blocks.WATER_CAULDRON)
                && state.getValue(LayeredCauldronBlock.LEVEL) == LayeredCauldronBlock.MAX_FILL_LEVEL;
        boolean cauldronFullLava = state.is(Blocks.LAVA_CAULDRON);
        FluidStack cauldronFluid = FluidStack.EMPTY;
        if (cauldronFullWater) {
            cauldronFluid = new FluidStack(Fluids.WATER, TRANSFER_AMOUNT);
        } else if (cauldronFullLava) {
            cauldronFluid = new FluidStack(Fluids.LAVA, TRANSFER_AMOUNT);
        }

        boolean matchingFullCauldron = !stored.isEmpty()
                && !cauldronFluid.isEmpty()
                && FluidStack.isSameFluidSameComponents(stored, cauldronFluid)
                && getRemainingCapacity(stack) >= TRANSFER_AMOUNT;
        boolean shouldExtract = sneaking
                || (stored.isEmpty() && !cauldronFluid.isEmpty())
                || matchingFullCauldron;

        if (shouldExtract) {
            // Drain full cauldron into tank
            if (cauldronFluid.isEmpty()) {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.target_empty")
                                .withStyle(ChatFormatting.GRAY),
                        true);
                return InteractionResult.CONSUME;
            }
            if (handler.fill(cauldronFluid, IFluidHandler.FluidAction.SIMULATE) < TRANSFER_AMOUNT) {
                FluidStack current = getFluid(stack);
                if (!current.isEmpty() && !FluidStack.isSameFluidSameComponents(current, cauldronFluid)) {
                    player.displayClientMessage(
                            Component.translatable("createessentials.portable_fluid_tank.mismatch",
                                    current.getHoverName()).withStyle(ChatFormatting.RED),
                            true);
                } else {
                    sendFullStatus(player, stack);
                }
                return InteractionResult.CONSUME;
            }

            int filled = handler.fill(cauldronFluid, IFluidHandler.FluidAction.EXECUTE);
            if (filled < TRANSFER_AMOUNT) {
                if (filled > 0) {
                    handler.drain(cauldronFluid.copyWithAmount(filled), IFluidHandler.FluidAction.EXECUTE);
                }
                return InteractionResult.FAIL;
            }
            ItemStack updated = handler.getContainer();
            syncHandStack(player, hand, updated);
            level.setBlockAndUpdate(pos, Blocks.CAULDRON.defaultBlockState());
            level.playSound(null, pos, getFillSound(cauldronFluid, null, null), SoundSource.BLOCKS, 1.0F, 1.0F);
            level.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
            sendFluidStatus(player, updated, cauldronFluid);
            return InteractionResult.CONSUME;
        }

        // Pour from tank into empty (or partially filled water) cauldron
        if (stored.isEmpty()) {
            sendEmptyStatus(player);
            return InteractionResult.CONSUME;
        }

        boolean isWater = stored.getFluid().isSame(Fluids.WATER);
        boolean isLava = stored.getFluid().isSame(Fluids.LAVA);
        if (!isWater && !isLava) {
            return InteractionResult.FAIL;
        }

        BlockState filledState = null;
        if (isWater
                && (state.is(Blocks.CAULDRON)
                || (state.is(Blocks.WATER_CAULDRON) && state.getValue(LayeredCauldronBlock.LEVEL) < LayeredCauldronBlock.MAX_FILL_LEVEL))) {
            filledState = Blocks.WATER_CAULDRON.defaultBlockState()
                    .setValue(LayeredCauldronBlock.LEVEL, LayeredCauldronBlock.MAX_FILL_LEVEL);
        } else if (isLava && state.is(Blocks.CAULDRON)) {
            filledState = Blocks.LAVA_CAULDRON.defaultBlockState();
        }

        if (filledState == null) {
            boolean sameFluidFull = (isWater && cauldronFullWater) || (isLava && cauldronFullLava);
            if (sameFluidFull) {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.target_full")
                                .withStyle(ChatFormatting.GRAY),
                        true);
            } else {
                player.displayClientMessage(
                        Component.translatable("createessentials.portable_fluid_tank.mismatch",
                                stored.getHoverName()).withStyle(ChatFormatting.RED),
                        true);
            }
            return InteractionResult.CONSUME;
        }

        if (stored.getAmount() < TRANSFER_AMOUNT) {
            player.displayClientMessage(
                    Component.translatable("createessentials.portable_fluid_tank.not_enough",
                            formatAmount(TRANSFER_AMOUNT)).withStyle(ChatFormatting.RED),
                    true);
            return InteractionResult.CONSUME;
        }

        if (!player.getAbilities().instabuild) {
            FluidStack drained = handler.drain(TRANSFER_AMOUNT, IFluidHandler.FluidAction.EXECUTE);
            if (drained.getAmount() != TRANSFER_AMOUNT) {
                if (!drained.isEmpty()) {
                    handler.fill(drained, IFluidHandler.FluidAction.EXECUTE);
                }
                return InteractionResult.FAIL;
            }
            syncHandStack(player, hand, handler.getContainer());
        }
        level.setBlockAndUpdate(pos, filledState);
        level.playSound(null, pos, getEmptySound(stored), SoundSource.BLOCKS, 1.0F, 1.0F);
        level.gameEvent(player, GameEvent.FLUID_PLACE, pos);
        sendFluidStatus(player, player.getItemInHand(hand), stored);
        return InteractionResult.CONSUME;
    }

    // ---------------------------------------------------------------- sounds & ActionBar feedback

    private static SoundEvent getFillSound(FluidStack fluid, @Nullable BucketPickup pickup, @Nullable BlockState state) {
        SoundEvent sound = fluid.getFluidType().getSound(fluid, SoundActions.BUCKET_FILL);
        if (sound != null)
            return sound;
        if (pickup != null && state != null) {
            return pickup.getPickupSound(state).orElse(SoundEvents.BUCKET_FILL);
        }
        return fluid.getFluid().isSame(Fluids.LAVA) ? SoundEvents.BUCKET_FILL_LAVA : SoundEvents.BUCKET_FILL;
    }

    private static SoundEvent getEmptySound(FluidStack fluid) {
        SoundEvent sound = fluid.getFluidType().getSound(fluid, SoundActions.BUCKET_EMPTY);
        if (sound != null)
            return sound;
        return fluid.getFluid().isSame(Fluids.LAVA) ? SoundEvents.BUCKET_EMPTY_LAVA : SoundEvents.BUCKET_EMPTY;
    }

    private static void sendEmptyStatus(Player player) {
        player.displayClientMessage(
                Component.translatable("createessentials.portable_fluid_tank.empty").withStyle(ChatFormatting.GRAY),
                true);
    }

    private static void sendFullStatus(Player player, ItemStack stack) {
        FluidStack current = getFluid(stack);
        if (current.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("createessentials.portable_fluid_tank.full").withStyle(ChatFormatting.GOLD),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable("createessentials.portable_fluid_tank.status",
                            current.getHoverName(), formatAmount(current.getAmount()), formatAmount(CAPACITY))
                            .withStyle(style -> style.withColor(getFluidColor(current))),
                    true);
        }
    }

    private static void sendFluidStatus(Player player, ItemStack stack, FluidStack lastFluid) {
        FluidStack current = getFluid(stack);
        if (current.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("createessentials.portable_fluid_tank.status",
                            lastFluid.getHoverName(), formatAmount(0), formatAmount(CAPACITY))
                            .withStyle(ChatFormatting.GRAY),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable("createessentials.portable_fluid_tank.status",
                            current.getHoverName(), formatAmount(current.getAmount()), formatAmount(CAPACITY))
                            .withStyle(style -> style.withColor(getFluidColor(current))),
                    true);
        }
    }

    public static String formatAmount(int amount) {
        return NumberFormat.getIntegerInstance(Locale.US).format(amount);
    }

    // ---------------------------------------------------------------- visuals & tooltip

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(oldStack, newStack);
    }

    public static int getFluidColor(FluidStack stack) {
        if (stack == null || stack.isEmpty())
            return DEFAULT_BAR_COLOR;

        int clientTint = clientColorResolver.applyAsInt(stack);
        if (clientTint != -1) {
            return clientTint & 0xFFFFFF;
        }

        Fluid fluid = stack.getFluid();
        if (fluid.isSame(Fluids.WATER))
            return WATER_COLOR;
        if (fluid.isSame(Fluids.LAVA))
            return LAVA_COLOR;

        ResourceLocation key = BuiltInRegistries.FLUID.getKey(fluid);
        if (key != null) {
            String path = key.getPath();
            if (path.contains("honey"))
                return HONEY_COLOR;
            if (path.contains("chocolate"))
                return CHOCOLATE_COLOR;
            if (path.contains("tea"))
                return TEA_COLOR;
            if (path.contains("milk"))
                return MILK_COLOR;
        }

        if (fluid.getFluidType().getTemperature(stack) >= 800)
            return LAVA_COLOR;

        return DEFAULT_BAR_COLOR;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return getFluidAmount(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int amount = getFluidAmount(stack);
        if (amount <= 0)
            return 0;
        return Mth.clamp(Math.round(13.0F * amount / CAPACITY), 1, 13);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return getFluidColor(getFluid(stack));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        FluidStack fluid = getFluid(stack);
        if (fluid.isEmpty()) {
            tooltip.add(Component.translatable("createessentials.portable_fluid_tank.tooltip.empty",
                    formatAmount(0), formatAmount(CAPACITY)).withStyle(ChatFormatting.GRAY));
        } else {
            int color = getFluidColor(fluid);
            int amount = fluid.getAmount();
            MutableComponent dot = Component.literal("\u25CF ").withStyle(style -> style.withColor(color));
            MutableComponent info = Component.translatable("createessentials.portable_fluid_tank.tooltip.stored",
                    fluid.getHoverName().copy().withStyle(style -> style.withColor(color)),
                    formatAmount(amount),
                    formatAmount(CAPACITY)).withStyle(ChatFormatting.GRAY);
            tooltip.add(dot.append(info));

            int filledSegments = Mth.clamp(Math.round((float) amount * BAR_SEGMENTS / CAPACITY), 1, BAR_SEGMENTS);
            int percent = Mth.clamp(Math.round(100.0F * amount / CAPACITY), 1, 100);
            MutableComponent bar = Component.literal("[")
                    .withStyle(ChatFormatting.DARK_GRAY)
                    .append(Component.literal("\u2588".repeat(filledSegments)).withStyle(style -> style.withColor(color)))
                    .append(Component.literal("\u2591".repeat(BAR_SEGMENTS - filledSegments)).withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal("] " + percent + "%").withStyle(ChatFormatting.DARK_GRAY));
            tooltip.add(bar);
        }
    }
}

