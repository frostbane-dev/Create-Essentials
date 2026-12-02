package com.stackultra.essentials.compat.jade;

import net.minecraft.world.entity.item.ItemEntity;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/**
 * Optional Jade integration discovered automatically via {@link WailaPlugin} only when Jade is
 * installed. No core mod class references this package, keeping Jade 100% optional at runtime.
 */
@WailaPlugin
public class CreateEssentialsJadePlugin implements IWailaPlugin {

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerEntityComponent(PortableFluidTankJadeProvider.INSTANCE, ItemEntity.class);
    }
}
