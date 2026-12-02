package com.stackultra.essentials.content.backpack;

import com.simibubi.create.AllItems;
import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.compat.curios.CuriosCompat;
import com.stackultra.essentials.network.SyncToolboxLinksPayload;
import com.stackultra.essentials.registry.ExtraDataComponents;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-authoritative portable Create Toolbox controller:
 * - Deterministic backpack targeting (Curios -> Chest -> Main hand -> Offhand -> Inventory)
 * - Always targets player hotbar slots (0-8) and NEVER forces items into offhand
 * - 32-item equip and automatic hotbar refill while Restock is ON (preserving links across empty ghost-reserved slots)
 * - Automatic link re-binding when items are moved or sorted between compartments
 * - Safe return-to-compartment with zero loss/duplication
 * - Full Create ExtendoGripItem compatibility (never touches offhand Extendo Grip)
 * - Syncs locked hotbar bitmask, Restock state, and live 8-compartment snapshot to client in real time
 */
@EventBusSubscriber(modid = CreateEssentials.MOD_ID)
public final class PortableToolboxHandler {

    record ToolboxLink(int compartment, ItemStack itemTemplate) {
    }

    private record SyncedToolboxState(
            int mask,
            boolean restockActive,
            boolean hasBackpack,
            List<ItemStack> displayItems,
            List<Integer> counts
    ) {
        boolean sameAs(@Nullable SyncedToolboxState other) {
            if (other == null)
                return false;
            if (mask != other.mask || restockActive != other.restockActive || hasBackpack != other.hasBackpack)
                return false;
            if (!counts.equals(other.counts))
                return false;
            if (displayItems.size() != other.displayItems.size())
                return false;
            for (int i = 0; i < displayItems.size(); i++) {
                if (!ItemStack.matches(displayItems.get(i), other.displayItems.get(i)))
                    return false;
            }
            return true;
        }
    }

    private record ToolboxFingerprint(
            ItemStack backpackRef,
            @Nullable ItemContainerContents contents,
            @Nullable ItemContainerContents filters,
            boolean restockEnabled,
            int linkMask
    ) {
        boolean matches(ItemStack backpack,
                        @Nullable ItemContainerContents nextContents,
                        @Nullable ItemContainerContents nextFilters,
                        boolean nextRestock,
                        int nextLinkMask) {
            return backpackRef == backpack
                    && restockEnabled == nextRestock
                    && linkMask == nextLinkMask
                    && Objects.equals(contents, nextContents)
                    && Objects.equals(filters, nextFilters);
        }
    }

    static final String PERSISTENT_LINKS_TAG = "CreateEssentialsToolboxLinks";

    private static final Map<UUID, Map<Integer, ToolboxLink>> ACTIVE_LINKS = new ConcurrentHashMap<>();
    private static final Map<UUID, SyncedToolboxState> LAST_SYNCED = new ConcurrentHashMap<>();
    private static final Map<UUID, ToolboxFingerprint> LAST_FINGERPRINT = new ConcurrentHashMap<>();

    private PortableToolboxHandler() {
    }

    static boolean isHotbarSlotLinked(UUID playerId, int hotbarSlot) {
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(playerId);
        return links != null && links.containsKey(hotbarSlot);
    }

    static CompoundTag serializeLinks(@Nullable Map<Integer, ToolboxLink> links, HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        if (links == null || links.isEmpty())
            return root;
        for (Map.Entry<Integer, ToolboxLink> entry : links.entrySet()) {
            int slot = entry.getKey();
            ToolboxLink link = entry.getValue();
            if (slot < 0 || slot >= Inventory.getSelectionSize()
                    || link == null
                    || link.compartment() < 0
                    || link.compartment() >= PortableToolboxInventory.COMPARTMENTS
                    || link.itemTemplate().isEmpty()) {
                continue;
            }
            CompoundTag entryTag = new CompoundTag();
            entryTag.putInt("Compartment", link.compartment());
            entryTag.put("Item", link.itemTemplate().copyWithCount(1).save(registries));
            root.put(String.valueOf(slot), entryTag);
        }
        return root;
    }

    static Map<Integer, ToolboxLink> deserializeLinks(@Nullable CompoundTag root, HolderLookup.Provider registries) {
        Map<Integer, ToolboxLink> restored = new HashMap<>();
        if (root == null || root.isEmpty())
            return restored;
        for (String key : root.getAllKeys()) {
            int slot;
            try {
                slot = Integer.parseInt(key);
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (slot < 0 || slot >= Inventory.getSelectionSize())
                continue;
            CompoundTag entryTag = root.getCompound(key);
            int compartment = entryTag.getInt("Compartment");
            if (compartment < 0 || compartment >= PortableToolboxInventory.COMPARTMENTS)
                continue;
            ItemStack item = ItemStack.parseOptional(registries, entryTag.getCompound("Item"));
            if (item.isEmpty())
                continue;
            restored.put(slot, new ToolboxLink(compartment, item.copyWithCount(1)));
        }
        return restored;
    }

    static void saveLinks(Player player, @Nullable Map<Integer, ToolboxLink> links) {
        if (player == null)
            return;
        CompoundTag persistent = player.getPersistentData();
        if (links == null || links.isEmpty()) {
            persistent.remove(PERSISTENT_LINKS_TAG);
            return;
        }
        CompoundTag serialized = serializeLinks(links, player.registryAccess());
        if (serialized.isEmpty()) {
            persistent.remove(PERSISTENT_LINKS_TAG);
        } else {
            persistent.put(PERSISTENT_LINKS_TAG, serialized);
        }
    }

    static Map<Integer, ToolboxLink> loadLinks(Player player) {
        if (player == null)
            return new HashMap<>();
        CompoundTag persistent = player.getPersistentData();
        if (!persistent.contains(PERSISTENT_LINKS_TAG))
            return new HashMap<>();
        return deserializeLinks(persistent.getCompound(PERSISTENT_LINKS_TAG), player.registryAccess());
    }

    /**
     * Finds the player's active backpack for portable toolbox & keybind operations.
     * Priority: Curios back slot -> Chest armor -> Main hand -> Offhand -> Player inventory.
     */
    public static ItemStack findPortableToolboxBackpack(Player player) {
        ItemStack curio = CuriosCompat.getBackBackpack(player);
        if (BackpackHelper.isBackpack(curio))
            return curio;

        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (BackpackHelper.isBackpack(chest))
            return chest;

        ItemStack main = player.getMainHandItem();
        if (BackpackHelper.isBackpack(main))
            return main;

        ItemStack off = player.getOffhandItem();
        if (BackpackHelper.isBackpack(off))
            return off;

        for (ItemStack stack : player.getInventory().items) {
            if (BackpackHelper.isBackpack(stack))
                return stack;
        }

        return ItemStack.EMPTY;
    }

    public static boolean isExtendoGrip(ItemStack stack) {
        return stack != null && !stack.isEmpty() && AllItems.EXTENDO_GRIP.isIn(stack);
    }

    public static boolean canPerformHotbarAction(Player player, int requestedHotbarSlot) {
        if (player == null || player.isSpectator() || !player.isAlive())
            return false;
        if (player.containerMenu != player.inventoryMenu)
            return false;
        int targetSlot = (requestedHotbarSlot >= 0 && requestedHotbarSlot < Inventory.getSelectionSize())
                ? requestedHotbarSlot
                : player.getInventory().selected;
        if (targetSlot < 0 || targetSlot >= Inventory.getSelectionSize())
            return false;
        return !isSlotLocked(player, targetSlot);
    }

    static boolean isSlotLocked(Player player, int hotbarSlot) {
        if (player == null || hotbarSlot < 0 || hotbarSlot >= Inventory.getSelectionSize())
            return true;
        if (player.containerMenu instanceof AbstractBackpackMenu backpackMenu) {
            return backpackMenu.lockedInventorySlot == hotbarSlot;
        }
        if (player.containerMenu instanceof com.stackultra.essentials.content.magnet.RotationalMagnetMenu magnetMenu) {
            return com.stackultra.essentials.content.MenuValidationHelper.findPlayerInventorySlot(
                    player, magnetMenu.getMagnetStack()) == hotbarSlot;
        }
        return false;
    }

    public static void equipFromCompartment(ServerPlayer player, int compartment, int requestedHotbarSlot) {
        if (!canPerformHotbarAction(player, requestedHotbarSlot))
            return;
        if (compartment < 0 || compartment >= PortableToolboxInventory.COMPARTMENTS)
            return;
        int targetSlot = (requestedHotbarSlot >= 0 && requestedHotbarSlot < Inventory.getSelectionSize())
                ? requestedHotbarSlot
                : player.getInventory().selected;

        LAST_FINGERPRINT.remove(player.getUUID());
        ItemStack backpack = findPortableToolboxBackpack(player);
        if (backpack.isEmpty()) {
            pushToolboxState(player, ItemStack.EMPTY, null, true);
            return;
        }

        PortableToolboxInventory toolbox = resolveLiveToolbox(player, backpack);
        if (toolbox.getTotalCount(compartment) <= 0) {
            // Client may have been momentarily out of sync; push authoritative state back immediately
            pushToolboxState(player, backpack, toolbox, true);
            return;
        }
        ItemStack template = toolbox.getTemplate(compartment);
        if (template.isEmpty()) {
            pushToolboxState(player, backpack, toolbox, true);
            return;
        }

        // Never overwrite an Extendo Grip or the backpack itself, and never redirect into offhand.
        // If the selected slot holds the backpack itself, fall back to an empty hotbar slot (0-8) if available.
        ItemStack current = player.getInventory().getItem(targetSlot);
        if (isExtendoGrip(current))
            return;
        if (current == backpack) {
            int emptyHotbar = findEmptyHotbarSlot(player.getInventory(), targetSlot);
            if (emptyHotbar < 0)
                return;
            targetSlot = emptyHotbar;
            current = ItemStack.EMPTY;
        }

        int targetCount = PortableToolboxInventory.equipTargetCount(template);
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.computeIfAbsent(player.getUUID(), k -> new HashMap<>());

        // Case 1: Target hotbar slot already holds the same item -> top up toward min(32, maxStackSize)
        if (!current.isEmpty() && ItemStack.isSameItemSameComponents(current, template)) {
            int needed = targetCount - current.getCount();
            if (needed > 0) {
                ItemStack pulled = toolbox.extractFromCompartment(compartment, needed, false);
                if (!pulled.isEmpty()) {
                    current.grow(pulled.getCount());
                    player.getInventory().setItem(targetSlot, current);
                }
            }
            links.put(targetSlot, new ToolboxLink(compartment, template.copyWithCount(1)));
            saveLinks(player, links);
            syncBackpackAndPlayer(player, backpack);
            pushToolboxState(player, backpack, toolbox, true);
            return;
        }

        // Case 2: Target hotbar slot holds a different item -> try returning to its previous/matching compartment
        // or moving to a free inventory slot before equipping.
        if (!current.isEmpty()) {
            ItemStack toDisplace = current.copy();
            ToolboxLink prevLink = links.get(targetSlot);
            if (prevLink != null && toolbox.canAccept(prevLink.compartment(), toDisplace)) {
                toDisplace = toolbox.insertIntoCompartment(prevLink.compartment(), toDisplace, false);
            }
            if (!toDisplace.isEmpty()) {
                int matchingComp = toolbox.findMatchingCompartment(toDisplace);
                if (matchingComp >= 0 && toolbox.canAccept(matchingComp, toDisplace)) {
                    toDisplace = toolbox.insertIntoCompartment(matchingComp, toDisplace, false);
                }
            }
            if (!toDisplace.isEmpty()) {
                int freeSlot = findEmptyMainInventorySlot(player.getInventory(), targetSlot);
                if (freeSlot == -1) {
                    player.getInventory().setItem(targetSlot, toDisplace);
                    syncBackpackAndPlayer(player, backpack);
                    pushToolboxState(player, backpack, toolbox, true);
                    return;
                }
                player.getInventory().setItem(freeSlot, toDisplace);
            }
            player.getInventory().setItem(targetSlot, ItemStack.EMPTY);
        }

        ItemStack pulled = toolbox.extractFromCompartment(compartment, targetCount, false);
        if (!pulled.isEmpty()) {
            player.getInventory().setItem(targetSlot, pulled);
            links.put(targetSlot, new ToolboxLink(compartment, template.copyWithCount(1)));
        } else {
            links.remove(targetSlot);
        }
        saveLinks(player, links);
        syncBackpackAndPlayer(player, backpack);
        pushToolboxState(player, backpack, toolbox, true);
    }

    public static void returnHeldToToolbox(ServerPlayer player, int requestedHotbarSlot) {
        if (!canPerformHotbarAction(player, requestedHotbarSlot))
            return;
        int targetSlot = (requestedHotbarSlot >= 0 && requestedHotbarSlot < Inventory.getSelectionSize())
                ? requestedHotbarSlot
                : player.getInventory().selected;

        LAST_FINGERPRINT.remove(player.getUUID());
        ItemStack backpack = findPortableToolboxBackpack(player);
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(player.getUUID());
        ToolboxLink link = links != null ? links.remove(targetSlot) : null;
        if (link != null) {
            saveLinks(player, links);
        }

        if (backpack.isEmpty()) {
            pushToolboxState(player, ItemStack.EMPTY, null, true);
            return;
        }

        PortableToolboxInventory toolbox = resolveLiveToolbox(player, backpack);
        ItemStack held = player.getInventory().getItem(targetSlot);
        if (held.isEmpty() || isExtendoGrip(held) || held == backpack) {
            pushToolboxState(player, backpack, toolbox, true);
            return;
        }

        ItemStack remaining = held.copy();
        int compartment = -1;
        if (link != null && toolbox.canAccept(link.compartment(), remaining)) {
            compartment = link.compartment();
        } else {
            compartment = toolbox.findMatchingCompartment(remaining);
        }

        if (compartment < 0) {
            pushToolboxState(player, backpack, toolbox, true);
            return;
        }

        remaining = toolbox.insertIntoCompartment(compartment, remaining, false);
        if (remaining.getCount() != held.getCount() || remaining.isEmpty()) {
            player.getInventory().setItem(targetSlot, remaining);
            syncBackpackAndPlayer(player, backpack);
        }
        pushToolboxState(player, backpack, toolbox, true);
    }

    /**
     * Called immediately after any server-side toolbox mutation (GUI slot click, transfer arrows,
     * sort, menu close, or magnetic backpack suction) to re-bind moved compartment links and push
     * authoritative live state to the client with zero delay.
     */
    public static void onToolboxModified(ServerPlayer player,
                                         @Nullable ItemStack modifiedBackpack,
                                         @Nullable PortableToolboxInventory modifiedToolbox) {
        LAST_FINGERPRINT.remove(player.getUUID());
        ItemStack activeBackpack = findPortableToolboxBackpack(player);
        if (activeBackpack.isEmpty()) {
            Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(player.getUUID());
            if (links != null && !links.isEmpty()) {
                links.clear();
                saveLinks(player, links);
            }
            pushToolboxState(player, ItemStack.EMPTY, null, true);
            return;
        }

        PortableToolboxInventory liveToolbox = (modifiedToolbox != null && modifiedBackpack == activeBackpack)
                ? modifiedToolbox
                : resolveLiveToolbox(player, activeBackpack);

        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(player.getUUID());
        if (links != null && !links.isEmpty()) {
            if (rebindMovedLinks(links, liveToolbox)) {
                saveLinks(player, links);
            }
        }
        pushToolboxState(player, activeBackpack, liveToolbox, true);
    }

    /**
     * Handles an explicit client sync request (sent when opening the Alt radial wheel) so the wheel
     * always displays authoritative, up-to-date server compartment contents and positions.
     */
    public static void handleSyncRequest(ServerPlayer player) {
        LAST_FINGERPRINT.remove(player.getUUID());
        ItemStack backpack = findPortableToolboxBackpack(player);
        if (backpack.isEmpty()) {
            pushToolboxState(player, ItemStack.EMPTY, null, true);
            return;
        }
        PortableToolboxInventory toolbox = resolveLiveToolbox(player, backpack);
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(player.getUUID());
        if (links != null && !links.isEmpty()) {
            if (rebindMovedLinks(links, toolbox)) {
                saveLinks(player, links);
            }
        }
        pushToolboxState(player, backpack, toolbox, true);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide() || !(player instanceof ServerPlayer serverPlayer))
            return;
        if (player.isSpectator() || !player.isAlive())
            return;

        UUID uuid = player.getUUID();
        ItemStack backpack = findPortableToolboxBackpack(player);
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(uuid);

        if (backpack.isEmpty()) {
            if (links != null && !links.isEmpty()) {
                links.clear();
                saveLinks(player, links);
            }
            LAST_FINGERPRINT.remove(uuid);
            pushToolboxState(serverPlayer, ItemStack.EMPTY, null, false);
            return;
        }

        boolean hasOpenMenu = player.containerMenu instanceof IBackpackMenu openMenu
                && openMenu.isBackingStack(backpack)
                && openMenu.getToolboxInventory() != null;
        boolean restockEnabled = backpack.getOrDefault(ExtraDataComponents.TOOLBOX_RESTOCK, true);
        ItemContainerContents rawContents = backpack.get(ExtraDataComponents.TOOLBOX_CONTENTS);
        ItemContainerContents rawFilters = backpack.get(ExtraDataComponents.TOOLBOX_FILTERS);
        int linkMask = computeLinkMask(links);

        ToolboxFingerprint prevFp = LAST_FINGERPRINT.get(uuid);
        SyncedToolboxState prevSynced = LAST_SYNCED.get(uuid);
        boolean backpackUnchanged = !hasOpenMenu
                && prevFp != null
                && prevSynced != null
                && prevFp.matches(backpack, rawContents, rawFilters, restockEnabled, linkMask);

        if (links == null || links.isEmpty()) {
            if (backpackUnchanged)
                return;
            PortableToolboxInventory toolbox = resolveLiveToolbox(player, backpack);
            pushToolboxState(serverPlayer, backpack, toolbox, false);
            if (!hasOpenMenu) {
                LAST_FINGERPRINT.put(uuid, new ToolboxFingerprint(backpack, rawContents, rawFilters, restockEnabled, 0));
            }
            return;
        }

        // Fast idle skip when backpack components didn't change and no linked hotbar slot needs unlink/restock
        if (backpackUnchanged && !needsLinkedSlotWork(player, backpack, links, restockEnabled, prevSynced)) {
            return;
        }

        PortableToolboxInventory toolbox = resolveLiveToolbox(player, backpack);
        boolean linksChanged = rebindMovedLinks(links, toolbox);

        boolean anyItemsChanged = false;
        Iterator<Map.Entry<Integer, ToolboxLink>> it = links.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ToolboxLink> entry = it.next();
            int slotKey = entry.getKey();
            ToolboxLink link = entry.getValue();

            if (slotKey < 0 || slotKey >= Inventory.getSelectionSize()) {
                it.remove();
                linksChanged = true;
                continue;
            }

            ItemStack current = player.getInventory().getItem(slotKey);
            if (isExtendoGrip(current) || current == backpack) {
                it.remove();
                linksChanged = true;
                continue;
            }

            ItemStack compFilter = toolbox.getFilter(link.compartment());
            int compCount = toolbox.getTotalCount(link.compartment());

            // Compartment filter was cleared or replaced with a different item -> unlink
            if (compFilter.isEmpty()
                    || !ItemStack.isSameItemSameComponents(compFilter, link.itemTemplate())) {
                it.remove();
                linksChanged = true;
                continue;
            }

            // Player manually placed a different item into this hotbar slot -> unlink
            if (!current.isEmpty()
                    && !ItemStack.isSameItemSameComponents(current, link.itemTemplate())) {
                it.remove();
                linksChanged = true;
                continue;
            }

            // In Creative mode keep link validation/unlinking active, but skip auto-restock extraction
            if (player.isCreative() || !restockEnabled || compCount <= 0)
                continue;

            int targetCount = PortableToolboxInventory.equipTargetCount(link.itemTemplate());
            int currentCount = current.isEmpty() ? 0 : current.getCount();
            int needed = targetCount - currentCount;
            if (needed <= 0)
                continue;

            ItemStack pulled = toolbox.extractFromCompartment(link.compartment(), needed, false);
            if (pulled.isEmpty())
                continue;

            if (current.isEmpty()) {
                player.getInventory().setItem(slotKey, pulled);
            } else {
                current.grow(pulled.getCount());
                player.getInventory().setItem(slotKey, current);
            }
            anyItemsChanged = true;
        }

        if (anyItemsChanged && rebindMovedLinks(links, toolbox)) {
            linksChanged = true;
        }
        if (linksChanged) {
            saveLinks(player, links);
        }
        if (anyItemsChanged) {
            syncBackpackAndPlayer(serverPlayer, backpack);
        }
        pushToolboxState(serverPlayer, backpack, toolbox, false);
        if (!hasOpenMenu) {
            LAST_FINGERPRINT.put(uuid, new ToolboxFingerprint(
                    backpack,
                    backpack.get(ExtraDataComponents.TOOLBOX_CONTENTS),
                    backpack.get(ExtraDataComponents.TOOLBOX_FILTERS),
                    restockEnabled,
                    computeLinkMask(links)));
        }
    }

    private static boolean needsLinkedSlotWork(Player player,
                                               ItemStack backpack,
                                               Map<Integer, ToolboxLink> links,
                                               boolean restockEnabled,
                                               SyncedToolboxState prevSynced) {
        for (Map.Entry<Integer, ToolboxLink> entry : links.entrySet()) {
            int slotKey = entry.getKey();
            ToolboxLink link = entry.getValue();
            if (slotKey < 0 || slotKey >= Inventory.getSelectionSize())
                return true;

            ItemStack current = player.getInventory().getItem(slotKey);
            if (isExtendoGrip(current) || current == backpack)
                return true;
            if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, link.itemTemplate()))
                return true;

            if (!player.isCreative() && restockEnabled) {
                int comp = link.compartment();
                int cachedCount = (comp >= 0 && comp < prevSynced.counts().size())
                        ? prevSynced.counts().get(comp) : 0;
                if (cachedCount > 0) {
                    int targetCount = PortableToolboxInventory.equipTargetCount(link.itemTemplate());
                    int currentCount = current.isEmpty() ? 0 : current.getCount();
                    if (currentCount < targetCount)
                        return true;
                }
            }
        }
        return false;
    }

    private static int computeLinkMask(@Nullable Map<Integer, ToolboxLink> links) {
        if (links == null || links.isEmpty())
            return 0;
        int mask = 0;
        for (int slot : links.keySet()) {
            if (slot >= 0 && slot < Inventory.getSelectionSize())
                mask |= (1 << slot);
        }
        return mask;
    }

    /**
     * Re-binds active hotbar links if the player moved or sorted items between compartments
     * (e.g. moving 256 items from slot 0 to slot 4), preventing stale compartment references.
     *
     * @return {@code true} if any link was rebound or removed
     */
    static boolean rebindMovedLinks(Map<Integer, ToolboxLink> links, PortableToolboxInventory toolbox) {
        boolean changed = false;
        Iterator<Map.Entry<Integer, ToolboxLink>> it = links.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ToolboxLink> entry = it.next();
            ToolboxLink link = entry.getValue();
            int comp = link.compartment();
            ItemStack compFilter = toolbox.getFilter(comp);
            boolean currentMatches = !compFilter.isEmpty()
                    && ItemStack.isSameItemSameComponents(compFilter, link.itemTemplate());

            if (currentMatches) {
                // If old compartment is now empty (ghost-reserved) while another compartment holds
                // physical items of the same type (e.g. player moved items from slot 1 to slot 5),
                // re-bind to the populated compartment so restock and return follow the moved stack.
                if (toolbox.getTotalCount(comp) <= 0) {
                    int populated = findPopulatedCompartment(toolbox, link.itemTemplate());
                    if (populated >= 0 && populated != comp) {
                        entry.setValue(new ToolboxLink(populated, link.itemTemplate()));
                        changed = true;
                    }
                }
                continue;
            }

            // Old compartment filter was cleared or replaced -> follow item if it moved elsewhere
            int relocated = findPopulatedCompartment(toolbox, link.itemTemplate());
            if (relocated < 0) {
                relocated = toolbox.findMatchingCompartment(link.itemTemplate());
            }
            if (relocated >= 0) {
                entry.setValue(new ToolboxLink(relocated, link.itemTemplate()));
                changed = true;
            } else {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    private static int findPopulatedCompartment(PortableToolboxInventory toolbox, ItemStack template) {
        for (int c = 0; c < PortableToolboxInventory.COMPARTMENTS; c++) {
            if (toolbox.getTotalCount(c) <= 0)
                continue;
            ItemStack t = toolbox.getTemplate(c);
            if (!t.isEmpty() && ItemStack.isSameItemSameComponents(t, template))
                return c;
        }
        return -1;
    }

    private static void restorePersistedLinks(ServerPlayer player, ItemStack backpack, @Nullable PortableToolboxInventory toolbox) {
        UUID uuid = player.getUUID();
        if (backpack.isEmpty() || toolbox == null) {
            ACTIVE_LINKS.remove(uuid);
            return;
        }
        Map<Integer, ToolboxLink> restored = loadLinks(player);
        if (restored.isEmpty()) {
            ACTIVE_LINKS.remove(uuid);
            return;
        }
        rebindMovedLinks(restored, toolbox);
        Iterator<Map.Entry<Integer, ToolboxLink>> it = restored.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ToolboxLink> entry = it.next();
            int slotKey = entry.getKey();
            ToolboxLink link = entry.getValue();
            if (slotKey < 0 || slotKey >= Inventory.getSelectionSize()) {
                it.remove();
                continue;
            }
            ItemStack current = player.getInventory().getItem(slotKey);
            if (isExtendoGrip(current) || current == backpack) {
                it.remove();
                continue;
            }
            ItemStack compFilter = toolbox.getFilter(link.compartment());
            if (compFilter.isEmpty()
                    || !ItemStack.isSameItemSameComponents(compFilter, link.itemTemplate())
                    || (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, link.itemTemplate()))) {
                it.remove();
            }
        }
        if (restored.isEmpty()) {
            ACTIVE_LINKS.remove(uuid);
        } else {
            ACTIVE_LINKS.put(uuid, restored);
        }
        saveLinks(player, restored);
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            UUID uuid = serverPlayer.getUUID();
            LAST_SYNCED.remove(uuid);
            LAST_FINGERPRINT.remove(uuid);
            ItemStack backpack = findPortableToolboxBackpack(serverPlayer);
            PortableToolboxInventory toolbox = backpack.isEmpty() ? null : resolveLiveToolbox(serverPlayer, backpack);
            restorePersistedLinks(serverPlayer, backpack, toolbox);
            pushToolboxState(serverPlayer, backpack, toolbox, true);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Player player = event.getEntity();
        UUID uuid = player.getUUID();
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.remove(uuid);
        if (links != null) {
            saveLinks(player, links);
        }
        LAST_SYNCED.remove(uuid);
        LAST_FINGERPRINT.remove(uuid);
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        Player original = event.getOriginal();
        Player clone = event.getEntity();
        if (clone.level().isClientSide())
            return;
        boolean keepLinks = !event.isWasDeath()
                || clone.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        if (keepLinks && original.getPersistentData().contains(PERSISTENT_LINKS_TAG)) {
            clone.getPersistentData().put(PERSISTENT_LINKS_TAG,
                    original.getPersistentData().getCompound(PERSISTENT_LINKS_TAG).copy());
        } else {
            clone.getPersistentData().remove(PERSISTENT_LINKS_TAG);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            UUID uuid = serverPlayer.getUUID();
            LAST_FINGERPRINT.remove(uuid);
            ItemStack backpack = findPortableToolboxBackpack(serverPlayer);
            if (backpack.isEmpty()) {
                ACTIVE_LINKS.remove(uuid);
                saveLinks(serverPlayer, null);
                pushToolboxState(serverPlayer, ItemStack.EMPTY, null, true);
                return;
            }
            PortableToolboxInventory toolbox = resolveLiveToolbox(serverPlayer, backpack);
            restorePersistedLinks(serverPlayer, backpack, toolbox);
            pushToolboxState(serverPlayer, backpack, toolbox, true);
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            LAST_FINGERPRINT.remove(serverPlayer.getUUID());
            ItemStack backpack = findPortableToolboxBackpack(serverPlayer);
            PortableToolboxInventory toolbox = backpack.isEmpty() ? null : resolveLiveToolbox(serverPlayer, backpack);
            pushToolboxState(serverPlayer, backpack, toolbox, true);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ACTIVE_LINKS.clear();
        LAST_SYNCED.clear();
        LAST_FINGERPRINT.clear();
    }

    public static void notifyRestockToggled(ServerPlayer player, ItemStack backpack) {
        LAST_FINGERPRINT.remove(player.getUUID());
        PortableToolboxInventory toolbox = backpack.isEmpty() ? null : resolveLiveToolbox(player, backpack);
        pushToolboxState(player, backpack, toolbox, true);
    }

    private static void pushToolboxState(ServerPlayer player,
                                         ItemStack backpack,
                                         @Nullable PortableToolboxInventory toolbox,
                                         boolean force) {
        Map<Integer, ToolboxLink> links = ACTIVE_LINKS.get(player.getUUID());
        int mask = computeLinkMask(links);
        boolean hasBackpack = !backpack.isEmpty();
        boolean restockActive = hasBackpack
                && backpack.getOrDefault(ExtraDataComponents.TOOLBOX_RESTOCK, true);

        List<ItemStack> displayItems = new ArrayList<>(PortableToolboxInventory.COMPARTMENTS);
        List<Integer> counts = new ArrayList<>(PortableToolboxInventory.COMPARTMENTS);
        for (int c = 0; c < PortableToolboxInventory.COMPARTMENTS; c++) {
            if (toolbox != null) {
                ItemStack display = toolbox.getDisplayTemplate(c);
                displayItems.add(display.isEmpty() ? ItemStack.EMPTY : display.copyWithCount(1));
                counts.add(toolbox.getTotalCount(c));
            } else {
                displayItems.add(ItemStack.EMPTY);
                counts.add(0);
            }
        }

        SyncedToolboxState next = new SyncedToolboxState(mask, restockActive, hasBackpack, displayItems, counts);
        SyncedToolboxState prev = LAST_SYNCED.get(player.getUUID());
        if (force || !next.sameAs(prev)) {
            LAST_SYNCED.put(player.getUUID(), next);
            PacketDistributor.sendToPlayer(player,
                    new SyncToolboxLinksPayload(mask, restockActive, hasBackpack, displayItems, counts));
        }
    }

    private static PortableToolboxInventory resolveLiveToolbox(Player player, ItemStack backpack) {
        if (player.containerMenu instanceof IBackpackMenu openMenu
                && openMenu.isBackingStack(backpack)
                && openMenu.getToolboxInventory() != null) {
            return openMenu.getToolboxInventory();
        }
        return PortableToolboxInventory.forStack(backpack);
    }

    private static int findEmptyHotbarSlot(Inventory inv, int excludedSlot) {
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            if (i != excludedSlot && inv.items.get(i).isEmpty())
                return i;
        }
        return -1;
    }

    private static int findEmptyMainInventorySlot(Inventory inv, int excludedSlot) {
        for (int i = Inventory.getSelectionSize(); i < inv.items.size(); i++) {
            if (inv.items.get(i).isEmpty())
                return i;
        }
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            if (i != excludedSlot && inv.items.get(i).isEmpty())
                return i;
        }
        return -1;
    }

    private static void syncBackpackAndPlayer(ServerPlayer player, ItemStack backpack) {
        if (backpack.getItem() instanceof MagneticBackpackItem)
            MagneticBackpackEquipment.syncMagneticBackpack(player, backpack);
        else
            BackpackEquipment.syncBackpack(player, backpack);

        player.containerMenu.broadcastChanges();
    }
}
