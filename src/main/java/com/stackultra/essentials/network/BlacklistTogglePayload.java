package com.stackultra.essentials.network;

import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.content.backpack.MagneticBackpackBlockEntity;
import com.stackultra.essentials.content.backpack.MagneticBackpackEquipment;
import com.stackultra.essentials.content.backpack.MagneticBackpackMenu;
import com.stackultra.essentials.content.magnet.MagnetEquipment;
import com.stackultra.essentials.content.magnet.RotationalMagnetBlockEntity;
import com.stackultra.essentials.content.magnet.RotationalMagnetMenu;
import com.stackultra.essentials.registry.ExtraDataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record BlacklistTogglePayload(BlockPos pos, boolean toggleEquippedFirst) implements CustomPacketPayload {

    public static final Type<BlacklistTogglePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CreateEssentials.MOD_ID, "blacklist_toggle"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BlacklistTogglePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, BlacklistTogglePayload::pos,
                    ByteBufCodecs.BOOL, BlacklistTogglePayload::toggleEquippedFirst,
                    BlacklistTogglePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BlacklistTogglePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator() || !player.isAlive())
                return;
            if (!player.containerMenu.stillValid(player))
                return;

            if (payload.toggleEquippedFirst()) {
                // Strictly bound to an open, valid item GUI; never fall through if the GUI closed mid-flight
                if (player.containerMenu instanceof MagneticBackpackMenu openBackpack
                        && !openBackpack.isBlockEntityContext()
                        && !openBackpack.getBackpackStack().isEmpty()) {
                    ItemStack stack = openBackpack.getBackpackStack();
                    toggle(stack);
                    MagneticBackpackEquipment.syncMagneticBackpack(player, stack);
                    return;
                }
                if (player.containerMenu instanceof RotationalMagnetMenu openMagnet
                        && !openMagnet.isBlockEntityContext()
                        && !openMagnet.getMagnetStack().isEmpty()
                        && openMagnet.getMagnetStack().getItem() instanceof com.stackultra.essentials.content.magnet.RotationalMagnetItem magnetItem
                        && magnetItem.getTier().hasFilterSlots()) {
                    ItemStack stack = openMagnet.getMagnetStack();
                    toggle(stack);
                    MagnetEquipment.syncMagnet(player, stack);
                }
                return;
            }

            if (player.distanceToSqr(Vec3.atCenterOf(payload.pos())) > 64.0D)
                return;
            if (player.containerMenu instanceof MagneticBackpackMenu openBackpack
                    && openBackpack.isBlockEntityContext()
                    && openBackpack.getBlockEntity() != null
                    && openBackpack.getBlockEntity().getBlockPos().equals(payload.pos())
                    && !openBackpack.getBlockEntity().isRemoved()) {
                openBackpack.getBlockEntity().toggleBlacklist();
            } else if (player.containerMenu instanceof RotationalMagnetMenu openMagnet
                    && openMagnet.isBlockEntityContext()
                    && openMagnet.getBlockEntity() != null
                    && openMagnet.getBlockEntity().getBlockPos().equals(payload.pos())
                    && !openMagnet.getBlockEntity().isRemoved()
                    && openMagnet.getBlockEntity().getTier().hasFilterSlots()) {
                openMagnet.getBlockEntity().toggleBlacklist();
            }
        });
    }

    private static void toggle(ItemStack stack) {
        stack.set(ExtraDataComponents.BLACKLIST,
                !stack.getOrDefault(ExtraDataComponents.BLACKLIST, false));
    }
}
