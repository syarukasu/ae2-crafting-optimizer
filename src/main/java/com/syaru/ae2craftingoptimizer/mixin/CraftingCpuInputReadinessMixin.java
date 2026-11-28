package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputObservations;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CraftingCpuHelper.class, remap = false)
public abstract class CraftingCpuInputReadinessMixin {
    @Unique private static final boolean aco$materialFlow = Boolean.getBoolean("aco.measure.nativeCpuMaterialFlow")
            || Boolean.getBoolean("aco.measure.ownedCraftingFlow");
    @Unique private static final boolean aco$compiledProcessing =
            Boolean.getBoolean("aco.measure.compiledProcessingExecution");
    @Inject(method = "extractPatternInputs", at = @At("HEAD"), cancellable = true, require = 1)
    private static void aco$rejectAbsentFirstInput(IPatternDetails pattern, ICraftingInventory source, Level level,
            KeyCounter expected, KeyCounter containers, CallbackInfoReturnable<KeyCounter[]> cir) {
        var readiness = aco$activeReadiness(pattern, source, expected);
        if (readiness != null && readiness.firstInputAbsent(pattern)) {
            // The native first slot would have no candidates and reinsert nothing.
            cir.setReturnValue(null);
            return;
        }
        boolean processing = pattern != null && pattern.getClass() == AEProcessingPattern.class;
        if ((aco$materialFlow || aco$compiledProcessing && processing)
                && ACOConfig.enableNativeExecutionQueries() && pattern != null
                && (pattern.getClass() == AEProcessingPattern.class || pattern.getClass() == AECraftingPattern.class)
                && level instanceof ServerLevel server && server.getServer().isSameThread()
                && !(source instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts())
                && CraftingInputObservations.current(pattern, source, expected) == null
                && CraftingExecutionTemplates.supportsMaterialFlow(source) && CraftingMaterialFlowOwnership.confirmed()) {
            var payload = CraftingExecutionTemplates.extractNativePattern(pattern, source, level, expected, containers);
            // A cancellable HEAD returns directly. Re-resolve the live job after listeners and rollback,
            // exactly as the ordinary RETURN hook does for a failed extraction.
            if (payload == null) aco$recordFailure(pattern, source, expected);
            cir.setReturnValue(payload);
        }
    }

    @Inject(method = "extractPatternInputs", at = @At("RETURN"), require = 1)
    private static void aco$noteFailedExtraction(IPatternDetails pattern, ICraftingInventory source, Level level,
            KeyCounter expected, KeyCounter containers, CallbackInfoReturnable<KeyCounter[]> cir) {
        if (cir.getReturnValue() != null) return;
        aco$recordFailure(pattern, source, expected);
    }

    @Unique
    private static void aco$recordFailure(IPatternDetails pattern, ICraftingInventory source, KeyCounter expected) {
        var readiness = aco$activeReadiness(pattern, source, expected);
        if (readiness != null) readiness.rememberFailedExtraction(pattern);
    }

    @Unique
    private static CraftingInputReadiness aco$activeReadiness(IPatternDetails pattern, ICraftingInventory source,
            KeyCounter expected) {
        if (!ACOConfig.nativeExecutionQueriesEnabled()
                || !(source instanceof CraftingInputReadiness.Inventory access)) return null;
        var readiness = access.aco$readiness();
        if (readiness == null || (source instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts())
                || CraftingInputObservations.current(pattern, source, expected) != null) return null;
        return readiness;
    }
}
