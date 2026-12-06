package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionRemainders;
import com.syaru.ae2craftingoptimizer.optimization.ThunderboltSharedInputScan;
import com.syaru.ae2craftingoptimizer.optimization.NativeCraftingProviderIndex;
import java.util.Objects;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Avoid rebuilding AE2's whole crafting frame for a proven slot-local remainder. */
@Mixin(value = AECraftingPattern.class, remap = false)
public abstract class CraftingPatternExecutionRemainderMixin
        implements ThunderboltSharedInputScan.ToolReturnPattern, NativeCraftingProviderIndex.PatternSlot {
    @Unique private volatile NativeCraftingProviderIndex.Binding aco$directProviderRoute;

    @Override public NativeCraftingProviderIndex.Binding aco$registeredProviderRoute() {
        return aco$directProviderRoute;
    }

    @Override public void aco$registeredProviderRoute(Object writer, NativeCraftingProviderIndex.Binding route) {
        if (NativeCraftingProviderIndex.mayPublish(writer)) aco$directProviderRoute = route;
    }
    @Shadow @Final private CraftingRecipe recipe;
    @Shadow @Final private GenericStack[] sparseInputs;
    @Shadow @Final private CraftingContainer testFrame;

    @Shadow private ItemStack getRecipeRemainder(int slot, AEItemKey selected) {
        throw new AssertionError();
    }

    @Override
    public boolean aco$compareToolReturn(int slot, AEItemKey selected) {
        var stack = getRecipeRemainder(slot, selected);
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        var tag = stack.getTag();
        // Capability serialization and the stack-size hook precede the comparison in AE2.
        var caps = ThunderboltReturnItemKeyInvoker.aco$serializeReturnCaps(stack);
        boolean sameTool = item == selected.getItem() && item.asItem() == item;
        boolean sameTag = sameTool && Objects.equals(tag, selected.getTag());
        var projected = sameTool && !sameTag ? null
                : ThunderboltReturnItemKeyInvoker.aco$internReturn(item, tag, caps);
        stack.getMaxStackSize();
        return selected.equals(projected);
    }

    @Inject(method = "getRecipeRemainder", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$nativeRemainder(int slot, AEItemKey selected, CallbackInfoReturnable<ItemStack> cir) {
        if (!ACOConfig.enableNativeExecutionQueries() || sparseInputs == null
                || selected == null || slot < 0 || slot >= sparseInputs.length || sparseInputs[slot] == null) {
            return;
        }
        if (CraftingExecutionRemainders.nativeFrame(recipe, testFrame, slot, selected.getItem())) {
            cir.setReturnValue(CraftingExecutionRemainders.remainder(selected));
        } else if (CraftingExecutionRemainders.canProjectRemainder(recipe, testFrame, slot)) {
            cir.setReturnValue(CraftingExecutionRemainders.projectRemainder(testFrame, slot, selected));
        }
    }
}

