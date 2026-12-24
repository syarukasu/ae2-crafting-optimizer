package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.FactorySort;
import java.util.List;
import mekanism.api.inventory.IInventorySlot;
import mekanism.api.recipes.MekanismRecipe;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sorts a factory's inputs without losing any where Mekanism's own sort cannot count them ({@link FactorySort}). */
@Pseudo
@Mixin(targets = "mekanism.common.tile.factory.TileEntityFactory", remap = false)
public abstract class MekFactorySortMixin implements FactorySort.Factory {
    @Shadow
    @Final
    protected List<IInventorySlot> inputSlots;
    @Shadow
    @Final
    protected List<IInventorySlot> outputSlots;

    @Shadow
    public abstract boolean inputProducesOutput(int process, ItemStack input, IInventorySlot output,
            IInventorySlot secondary, boolean updateCache);

    @Shadow
    protected abstract MekanismRecipe getRecipeForInput(int process, ItemStack input, IInventorySlot output,
            IInventorySlot secondary, boolean updateCache);

    @Shadow
    protected abstract int getNeededInput(MekanismRecipe recipe, ItemStack input);

    @Inject(method = "sortInventory", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$sort(CallbackInfo ci) {
        if (FactorySort.uncounted(inputSlots)) {
            FactorySort.sort(this, inputSlots, outputSlots);
            ci.cancel();
        }
    }

    @Override
    public int aco$needed(int process, ItemStack input, IInventorySlot output, IInventorySlot secondary) {
        MekanismRecipe recipe = getRecipeForInput(process, input, output, secondary, true);
        return recipe == null ? 1 : getNeededInput(recipe, input);
    }

    @Override
    public boolean aco$works(int process, ItemStack input, IInventorySlot output, IInventorySlot secondary) {
        return inputProducesOutput(process, input, output, secondary, true);
    }
}
