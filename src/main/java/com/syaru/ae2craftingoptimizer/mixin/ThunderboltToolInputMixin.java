package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEItemKey;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.optimization.ThunderboltSharedInputScan;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "appeng.crafting.pattern.AECraftingPattern$Input", remap = false)
public abstract class ThunderboltToolInputMixin implements ThunderboltSharedInputScan.ToolReturnProbe {
    @Shadow @Final private AECraftingPattern this$0;
    @Shadow @Final private int slot;

    @Override
    public int aco$compareToolReturn(AEItemKey key) {
        if (this$0.getClass() != AECraftingPattern.class
                || !(this$0 instanceof ThunderboltSharedInputScan.ToolReturnPattern pattern)
                || !key.getItem().getClass().getName().equals("com.gregtechceu.gtceu.api.item.tool.GTToolItem")) return -1;
        return pattern.aco$compareToolReturn(slot, key) ? 1 : 0;
    }
}
