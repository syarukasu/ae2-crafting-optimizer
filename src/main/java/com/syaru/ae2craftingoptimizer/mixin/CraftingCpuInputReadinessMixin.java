package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputObservations;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import com.syaru.ae2craftingoptimizer.optimization.MaterialExecutionTrace;
import com.syaru.ae2craftingoptimizer.optimization.OrderedProcessingSlots;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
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
            if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record("first slot absent", pattern, source);
            // The native first slot would have no candidates and reinsert nothing.
            cir.setReturnValue(null);
            return;
        }
        if (readiness != null && readiness.avoidFluidRollback(pattern)) {
            if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record("no fluid debit before missing input", pattern, source);
            cir.setReturnValue(null);
            return;
        }
        boolean processing = ProcessingExecutionProgram.supportsPattern(pattern);
        boolean ordered = OrderedExecutionFeatures.crafting()
                && OrderedProcessingSlots.hasObservedNativeTemplate()
                && ProcessingExecutionProgram.supportsOrderedPattern(pattern)
                && CraftingMaterialFlowOwnership.orderedItemSlotConfirmed();
        if (!ordered && !aco$materialFlow && !(aco$compiledProcessing && processing)) {
            if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record("outside selected pattern classes", pattern, source);
            return;
        }
        String decline = null;
        if (!ACOConfig.enableNativeExecutionQueries()) decline = "feature disabled";
        else if (!ordered && !processing && (pattern == null || pattern.getClass() != AECraftingPattern.class)) decline = "foreign pattern";
        else if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) decline = "outside server";
        else if (source instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts()) decline = "exact inventory";
        else if (CraftingInputObservations.current(pattern, source, expected) != null) decline = "callback observations";
        else if (!CraftingExecutionTemplates.supportsMaterialFlow(source)) decline = "foreign inventory";
        else if (!ordered && !CraftingMaterialFlowOwnership.confirmed()) decline = "foreign mixin";
        if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record(decline == null ? "entered" : decline, pattern, source);
        if (decline == null) {
            KeyCounter[] payload;
            if (ordered) {
                var extraction = CraftingExecutionTemplates.extractOrderedPattern(pattern, source, level, expected, containers);
                if (extraction == null) return;
                payload = extraction.payload();
            } else {
                payload = CraftingExecutionTemplates.extractNativePattern(pattern, source, level, expected, containers);
            }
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
