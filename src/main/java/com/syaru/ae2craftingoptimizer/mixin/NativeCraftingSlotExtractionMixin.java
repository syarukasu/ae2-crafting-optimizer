package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.MaterialExecutionTrace;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = CraftingCpuHelper.class, remap = false, priority = 850)
public abstract class NativeCraftingSlotExtractionMixin {
    @Unique private static final boolean aco$legacySlot = Boolean.getBoolean("aco.measure.nativeSlotExtraction")
            && Boolean.getBoolean("aco.measure.compiledProcessingExecution");

    @Redirect(method = "extractPatternInputs", at = @At(value = "INVOKE", target =
            "Lappeng/crafting/execution/CraftingCpuHelper;extractTemplates(Lappeng/crafting/inv/ICraftingInventory;Lappeng/crafting/execution/InputTemplate;J)J"),
            require = 0, allow = 1)
    private static long aco$extractLiveSlot(ICraftingInventory source, InputTemplate template, long copies,
            IPatternDetails pattern, ICraftingInventory inventory, Level level, KeyCounter expected, KeyCounter containers) {
        if (ACOConfig.nativeExecutionQueriesEnabled() && source.getClass() == ListCraftingInventory.class
                && source instanceof NativeCraftingExtractionAccess nativeSource && level instanceof ServerLevel server
                && server.getServer().isSameThread()) {
            if (OrderedExecutionFeatures.advancedCpuCountedWavesRequested()
                    && CraftingMaterialFlowOwnership.orderedItemSlotConfirmed()) {
                long count = nativeSource.aco$extractOrderedItemTemplates(template.key(), template.amount(), copies);
                if (count != NativeCraftingExtractionAccess.NOT_HANDLED) {
                    if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record("ordered live item slot", pattern, source);
                    return count;
                }
            }
            if (aco$legacySlot && CraftingMaterialFlowOwnership.confirmed()) {
                long count = nativeSource.aco$extractWholeTemplates(template.key(), template.amount(), copies);
                if (count != NativeCraftingExtractionAccess.NOT_HANDLED) {
                    if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record("native loop slot", pattern, source);
                    return count;
                }
            }
        }
        return CraftingCpuHelper.extractTemplates(source, template, copies);
    }
}
