package com.stackultra.essentials.content.magnet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe;
import com.stackultra.essentials.registry.AllDataComponents;
import com.stackultra.essentials.registry.AllRecipeSerializers;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Mechanical Crafting upgrade recipe for Rotational Magnet -> Precision Magnet.
 * Preserves {@link DataComponents#ENCHANTMENTS} (and {@link DataComponents#STORED_ENCHANTMENTS})
 * as well as {@link DataComponents#CUSTOM_NAME} from the input Rotational Magnet.
 */
public class PrecisionMagnetRecipe extends MechanicalCraftingRecipe {

    private final ItemStack result;

    public PrecisionMagnetRecipe(String group, CraftingBookCategory category, ShapedRecipePattern pattern,
                                 ItemStack result, boolean acceptMirrored) {
        super(group, category, pattern, result, acceptMirrored);
        this.result = result;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack output = super.assemble(input, registries);
        ItemEnchantments.Mutable mergedEnchantments = new ItemEnchantments.Mutable(
                output.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY));

        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty())
                continue;
            if (stack.getItem() instanceof RotationalMagnetItem) {
                if (stack.has(DataComponents.CUSTOM_NAME)) {
                    output.set(DataComponents.CUSTOM_NAME, stack.get(DataComponents.CUSTOM_NAME));
                }
                mergeComponent(stack.get(DataComponents.ENCHANTMENTS), mergedEnchantments);
                mergeComponent(stack.get(DataComponents.STORED_ENCHANTMENTS), mergedEnchantments);
            }
        }

        ItemEnchantments finalEnchantments = mergedEnchantments.toImmutable();
        if (!finalEnchantments.isEmpty()) {
            output.set(DataComponents.ENCHANTMENTS, finalEnchantments);
        }
        output.set(AllDataComponents.CHARGE, 0);
        return output;
    }

    private static void mergeComponent(ItemEnchantments enchantments, ItemEnchantments.Mutable target) {
        if (enchantments == null || enchantments.isEmpty())
            return;
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            int level = entry.getIntValue();
            if (level > target.getLevel(entry.getKey())) {
                target.set(entry.getKey(), level);
            }
        }
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return AllRecipeSerializers.PRECISION_MAGNET.get();
    }

    public static class Serializer implements RecipeSerializer<PrecisionMagnetRecipe> {

        public static final MapCodec<PrecisionMagnetRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.STRING.optionalFieldOf("group", "").forGetter(PrecisionMagnetRecipe::getGroup),
                        CraftingBookCategory.CODEC.optionalFieldOf("category", CraftingBookCategory.MISC)
                                .forGetter(PrecisionMagnetRecipe::category),
                        ShapedRecipePattern.MAP_CODEC.forGetter(recipe -> recipe.pattern),
                        ItemStack.STRICT_CODEC.fieldOf("result").forGetter(recipe -> recipe.result),
                        Codec.BOOL.optionalFieldOf("accept_mirrored", true)
                                .forGetter(PrecisionMagnetRecipe::acceptsMirrored)
                )
                .apply(instance, PrecisionMagnetRecipe::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, PrecisionMagnetRecipe> STREAM_CODEC =
                StreamCodec.of(Serializer::toNetwork, Serializer::fromNetwork);

        @Override
        public MapCodec<PrecisionMagnetRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, PrecisionMagnetRecipe> streamCodec() {
            return STREAM_CODEC;
        }

        private static PrecisionMagnetRecipe fromNetwork(RegistryFriendlyByteBuf buffer) {
            String group = buffer.readUtf();
            CraftingBookCategory category = buffer.readEnum(CraftingBookCategory.class);
            ShapedRecipePattern pattern = ShapedRecipePattern.STREAM_CODEC.decode(buffer);
            ItemStack result = ItemStack.STREAM_CODEC.decode(buffer);
            boolean acceptMirrored = buffer.readBoolean();
            return new PrecisionMagnetRecipe(group, category, pattern, result, acceptMirrored);
        }

        private static void toNetwork(RegistryFriendlyByteBuf buffer, PrecisionMagnetRecipe recipe) {
            buffer.writeUtf(recipe.getGroup());
            buffer.writeEnum(recipe.category());
            ShapedRecipePattern.STREAM_CODEC.encode(buffer, recipe.pattern);
            ItemStack.STREAM_CODEC.encode(buffer, recipe.result);
            buffer.writeBoolean(recipe.acceptsMirrored());
        }
    }
}
