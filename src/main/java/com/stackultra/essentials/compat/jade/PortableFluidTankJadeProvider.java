package com.stackultra.essentials.compat.jade;

import com.stackultra.essentials.CreateEssentials;
import com.stackultra.essentials.content.fluid.PortableFluidTankItem;
import com.stackultra.essentials.registry.AllItems;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.JadeIds;
import snownee.jade.api.TooltipPosition;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.fluid.JadeFluidObject;
import snownee.jade.api.theme.IThemeHelper;
import snownee.jade.api.ui.BoxStyle;
import snownee.jade.api.ui.IDisplayHelper;
import snownee.jade.api.ui.IElement;
import snownee.jade.api.ui.IElementHelper;
import snownee.jade.api.ui.ProgressStyle;

/**
 * Renders Jade's native graphical fluid tank bar when looking at a dropped
 * {@link PortableFluidTankItem} {@link ItemEntity}, replacing the item tooltip's Unicode text bar
 * in Jade's HUD while keeping the inventory item tooltip unchanged.
 */
public enum PortableFluidTankJadeProvider implements IEntityComponentProvider {
    INSTANCE;

    public static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(CreateEssentials.MOD_ID, "portable_fluid_tank");

    @Override
    public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
        if (!(accessor.getEntity() instanceof ItemEntity itemEntity))
            return;

        ItemStack stack = itemEntity.getItem();
        if (!stack.is(AllItems.PORTABLE_FLUID_TANK.get()))
            return;

        // Strip Jade's generic ItemTooltipProvider output so the Unicode progress bar isn't duplicated.
        tooltip.remove(JadeIds.MC_ITEM_TOOLTIP);

        FluidStack fluid = PortableFluidTankItem.getFluid(stack);
        IElementHelper helper = IElementHelper.get();
        String capacityText = PortableFluidTankItem.formatAmount(PortableFluidTankItem.CAPACITY) + " mB";

        if (fluid.isEmpty()) {
            IElement overlay = helper.fluid(JadeFluidObject.empty());
            ProgressStyle style = helper.progressStyle().overlay(overlay);
            Component emptyLabel = Component.translatable(
                    "createessentials.portable_fluid_tank.tooltip.empty",
                    PortableFluidTankItem.formatAmount(0),
                    PortableFluidTankItem.formatAmount(PortableFluidTankItem.CAPACITY));
            tooltip.add(helper.progress(0.0F, emptyLabel, style, BoxStyle.getNestedBox(), true));
            return;
        }

        JadeFluidObject jadeFluid = JadeFluidObject.of(
                fluid.getFluid(), fluid.getAmount(), fluid.getComponentsPatch());
        IElement fluidOverlay = helper.fluid(jadeFluid);
        ProgressStyle progressStyle = helper.progressStyle().overlay(fluidOverlay);
        float ratio = Math.min(1.0F, (float) fluid.getAmount() / PortableFluidTankItem.CAPACITY);

        Component fluidName = IThemeHelper.get().info(IDisplayHelper.get().stripColor(fluid.getHoverName()));
        Component amountText = Component.translatable(
                "jade.fluid.with_capacity",
                IThemeHelper.get().info(PortableFluidTankItem.formatAmount(fluid.getAmount()) + " mB"),
                capacityText);
        Component label = Component.translatable("jade.fluid", fluidName, amountText);

        tooltip.add(helper.progress(ratio, label, progressStyle, BoxStyle.getNestedBox(), true));
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public int getDefaultPriority() {
        // Run after Jade's vanilla ItemTooltipProvider (BODY = 0) so we can cleanly replace its text lines.
        return TooltipPosition.BODY + 50;
    }
}
