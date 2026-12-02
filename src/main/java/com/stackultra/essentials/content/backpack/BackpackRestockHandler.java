package com.stackultra.essentials.content.backpack;

import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.registry.ExtraDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = CreateEssentials.MOD_ID)
public class BackpackRestockHandler {

    record PendingRestock(int hotbarSlot, ItemStack template) {
    }

    private static final Map<UUID, PendingRestock> PENDING_RESTOCK = new ConcurrentHashMap<>();

    private BackpackRestockHandler() {
    }

    static boolean isFoodItem(@Nullable ItemStack stack, @Nullable LivingEntity entity) {
        if (stack == null || stack.isEmpty())
            return false;
        return stack.has(DataComponents.FOOD) || stack.getFoodProperties(entity) != null;
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel().isClientSide())
            return;
        if (!(event.getEntity() instanceof Player player))
            return;
        if (player.isCreative() || player.isSpectator() || !player.isAlive())
            return;

        int selectedSlot = player.getInventory().selected;
        if (selectedSlot < 0 || selectedSlot >= Inventory.getSelectionSize())
            return;

        // Defer completely to PortableToolboxHandler when this hotbar slot is linked to a toolbox compartment
        if (PortableToolboxHandler.isHotbarSlotLinked(player.getUUID(), selectedSlot))
            return;

        ItemStack mainHand = player.getMainHandItem();
        if (mainHand.isEmpty() || mainHand.getCount() != 1)
            return;

        Item placedItem = event.getPlacedBlock().getBlock().asItem();
        if (placedItem != mainHand.getItem())
            return;

        PENDING_RESTOCK.put(player.getUUID(), new PendingRestock(selectedSlot, mainHand.copyWithCount(1)));
    }

    /**
     * Queues a hotbar refill when a player consumes the last food item in their selected hotbar slot.
     */
    @SubscribeEvent
    public static void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide())
            return;
        if (player.isCreative() || player.isSpectator() || !player.isAlive())
            return;
        if (player.getUsedItemHand() != InteractionHand.MAIN_HAND)
            return;

        int selectedSlot = player.getInventory().selected;
        if (selectedSlot < 0 || selectedSlot >= Inventory.getSelectionSize())
            return;

        // Defer to PortableToolboxHandler when this hotbar slot is linked to a toolbox compartment
        if (PortableToolboxHandler.isHotbarSlotLinked(player.getUUID(), selectedSlot))
            return;

        ItemStack consumed = event.getItem();
        if (!isFoodItem(consumed, player))
            return;

        // Refill only when the hotbar stack was completely consumed (never overwrite container remainders like bowls)
        if (!event.getResultStack().isEmpty())
            return;

        PENDING_RESTOCK.put(player.getUUID(), new PendingRestock(selectedSlot, consumed.copyWithCount(1)));
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || player.isSpectator() || !player.isAlive())
            return;

        PendingRestock pending = PENDING_RESTOCK.remove(player.getUUID());
        if (pending == null)
            return;

        int slot = pending.hotbarSlot();
        if (slot < 0 || slot >= Inventory.getSelectionSize())
            return;

        if (PortableToolboxHandler.isHotbarSlotLinked(player.getUUID(), slot))
            return;

        if (!player.getInventory().getItem(slot).isEmpty())
            return;

        ItemStack backpack = PortableToolboxHandler.findPortableToolboxBackpack(player);
        if (backpack.isEmpty())
            return;
        if (!backpack.getOrDefault(ExtraDataComponents.TOOLBOX_RESTOCK, true))
            return;

        BackpackInventory inventory = resolveLiveBackpackInventory(player, backpack);
        ItemStack extracted = extractMatchingRestock(inventory, pending.template());
        boolean fromToolbox = false;
        PortableToolboxInventory toolbox = null;

        if (extracted.isEmpty()) {
            toolbox = resolveLiveToolboxInventory(player, backpack);
            extracted = extractMatchingFromToolbox(toolbox, pending.template());
            fromToolbox = !extracted.isEmpty();
        }

        if (!extracted.isEmpty()) {
            player.getInventory().setItem(slot, extracted);
            if (backpack.getItem() instanceof MagneticBackpackItem)
                MagneticBackpackEquipment.syncMagneticBackpack(player, backpack);
            else
                BackpackEquipment.syncBackpack(player, backpack);

            if (fromToolbox && player instanceof ServerPlayer serverPlayer) {
                PortableToolboxHandler.onToolboxModified(serverPlayer, backpack, toolbox);
            }
        }
    }

    static ItemStack extractMatchingRestock(BackpackInventory inventory, ItemStack template) {
        if (inventory == null || template == null || template.isEmpty())
            return ItemStack.EMPTY;
        for (int i = 0; i < inventory.getSlots(); i++) {
            ItemStack inSlot = inventory.getStackInSlot(i);
            if (inSlot.isEmpty() || !ItemStack.isSameItemSameComponents(inSlot, template))
                continue;
            ItemStack extracted = inventory.extractItem(i, inSlot.getMaxStackSize(), false);
            if (!extracted.isEmpty())
                return extracted;
        }
        return ItemStack.EMPTY;
    }

    static ItemStack extractMatchingFromToolbox(PortableToolboxInventory toolbox, ItemStack template) {
        if (toolbox == null || template == null || template.isEmpty())
            return ItemStack.EMPTY;
        int maxAmount = Math.max(1, template.getMaxStackSize());
        for (int c = 0; c < PortableToolboxInventory.COMPARTMENTS; c++) {
            if (toolbox.getTotalCount(c) <= 0)
                continue;
            ItemStack compTemplate = toolbox.getTemplate(c);
            if (!compTemplate.isEmpty() && ItemStack.isSameItemSameComponents(compTemplate, template)) {
                ItemStack extracted = toolbox.extractFromCompartment(c, maxAmount, false);
                if (!extracted.isEmpty())
                    return extracted;
            }
        }
        return ItemStack.EMPTY;
    }

    private static BackpackInventory resolveLiveBackpackInventory(Player player, ItemStack backpack) {
        if (player.containerMenu instanceof MagneticBackpackMenu openMagnetic
                && openMagnetic.isBackingStack(backpack)
                && openMagnetic.getBackpackInventory() != null) {
            return openMagnetic.getBackpackInventory();
        }
        if (player.containerMenu instanceof BackpackMenu openBackpack
                && openBackpack.isBackingStack(backpack)
                && openBackpack.getBackpackInventory() != null) {
            return openBackpack.getBackpackInventory();
        }
        return BackpackInventory.forStack(backpack);
    }

    private static PortableToolboxInventory resolveLiveToolboxInventory(Player player, ItemStack backpack) {
        if (player.containerMenu instanceof IBackpackMenu openMenu
                && openMenu.isBackingStack(backpack)
                && openMenu.getToolboxInventory() != null) {
            return openMenu.getToolboxInventory();
        }
        return PortableToolboxInventory.forStack(backpack);
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING_RESTOCK.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        PENDING_RESTOCK.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        PENDING_RESTOCK.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        PENDING_RESTOCK.clear();
    }
}
