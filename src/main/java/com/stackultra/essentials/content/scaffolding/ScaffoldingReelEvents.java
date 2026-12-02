package com.stackultra.essentials.content.scaffolding;

import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.content.ItemPullHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

/** Absorbs picked-up scaffolding into a reel that already holds the same type. Server-side only. */
@EventBusSubscriber(modid = CreateEssentials.MOD_ID)
public class ScaffoldingReelEvents {

    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (event.canPickup().isFalse())
            return;
        Player player = event.getPlayer();
        if (player.level().isClientSide())
            return;
        ItemEntity entity = event.getItemEntity();
        if (!ItemPullHelper.isAllowedTarget(entity.getTarget(), player.getUUID()))
            return;
        ItemStack picked = entity.getItem();
        if (!ScaffoldingReelItem.isValidScaffolding(picked))
            return;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(picked.getItem());

        boolean absorbedAny = false;
        for (ItemStack reel : player.getInventory().items) {
            if (absorb(player, entity, picked, id, reel)) {
                absorbedAny = true;
                if (picked.isEmpty())
                    break;
            }
        }
        if (!picked.isEmpty()) {
            for (ItemStack reel : player.getInventory().offhand) {
                if (absorb(player, entity, picked, id, reel)) {
                    absorbedAny = true;
                    if (picked.isEmpty())
                        break;
                }
            }
        }

        if (absorbedAny) {
            if (picked.isEmpty()) {
                entity.discard();
                event.setCanPickup(TriState.FALSE);
            } else {
                entity.setItem(picked.copy());
            }
        }
    }

    private static boolean absorb(Player player, ItemEntity entity, ItemStack picked, ResourceLocation id,
                                  ItemStack reel) {
        if (!(reel.getItem() instanceof ScaffoldingReelItem))
            return false;
        ScaffoldingReelContents c = ScaffoldingReelItem.getContents(reel);
        // Only reels already holding this exact type.
        if (c.isEmpty() || !c.blockId().get().equals(id))
            return false;
        int n = c.insertable(id, picked.getCount());
        if (n <= 0)
            return false;
        ScaffoldingReelItem.setContents(reel, c.with(id, n));
        player.take(entity, n);
        player.awardStat(Stats.ITEM_PICKED_UP.get(picked.getItem()), n);
        picked.shrink(n);
        return true;
    }
}
