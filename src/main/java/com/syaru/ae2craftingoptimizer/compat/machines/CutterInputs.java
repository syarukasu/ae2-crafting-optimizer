package com.syaru.ae2craftingoptimizer.compat.machines;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.GenericStack;
import appeng.util.inv.AppEngInternalInventory;
import com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter;
import com.glodblock.github.extendedae.recipe.CircuitCutterRecipe;
import com.glodblock.github.extendedae.recipe.util.IngredientStack;
import com.syaru.ae2craftingoptimizer.runtime.target.InventoryProbe;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * The slicer has one item slot and one tank. The two ingredients cannot compete for the same stack.
 * Check them against current contents, in order, without producing sample lists or filtering streams.
 * The output simulation, real execution, power, parallel cards and all notifications stay in place.
 */
public final class CutterInputs {
    private CutterInputs() {
    }

    /** An unknown recipe or inventory shape is left to ExtendedAE. */
    public static boolean supported(TileCircuitCutter host, CircuitCutterRecipe recipe) {
        return recipe.getClass() == CircuitCutterRecipe.class && host.getInput().size() == 1
                && recipe.getInput().getAmount() > 0;
    }

    public static boolean matches(TileCircuitCutter host, CircuitCutterRecipe recipe, ItemStack output) {
        return canOutput(host.getOutput(), output)
                && item(recipe.getInput(), host.getInput().getStackInSlot(0))
                && fluid(recipe.getFluid(), host.getTank().getStack(0));
    }

    private static boolean canOutput(AppEngInternalInventory output, ItemStack result) {
        boolean plain = output.getClass() == AppEngInternalInventory.class
                && output instanceof InventoryProbe probe && probe.aco$slotFilter() == null;
        return output.insertItem(0, plain ? result : result.copy(), true).isEmpty();
    }

    private static boolean item(IngredientStack.Item input, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        var predicate = input.getIngredient();
        ItemStack sample = predicate.getClass().equals(Ingredient.class) ? stack : stack.copy();
        return predicate.test(sample) && sample.getCount() >= input.getAmount();
    }

    private static boolean fluid(IngredientStack.Fluid ingredient, GenericStack tank) {
        if (ingredient.getAmount() <= 0) {
            return true;
        }
        if (tank == null || !(tank.what() instanceof AEFluidKey fluid)) {
            return false;
        }
        var sample = fluid.toStack((int) tank.amount());
        return !sample.isEmpty() && ingredient.getIngredient().test(sample)
                && sample.getAmount() >= ingredient.getAmount();
    }

    /**
     * ExtendedAE declares currentRecipe and findRecipe() two classes above the concrete slicer context.
     * AE2 Overclocked normally probes each class and catches the two failures on every lookup. Start
     * its existing lookup at the same declaring class. The field value itself must never be cached.
     */
    public static final class Owner {
        private static final String CONTEXT =
                "com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter$CutterRecipeContext";

        private Owner() {
        }

        public static Class<?> declaring(Class<?> type) {
            return CONTEXT.equals(type.getName()) ? type.getSuperclass().getSuperclass() : type;
        }

        public static Class<?> method(Class<?> type, String name, Class<?>[] parameters) {
            return "findRecipe".equals(name) && parameters.length == 0 ? declaring(type) : type;
        }
    }
}
