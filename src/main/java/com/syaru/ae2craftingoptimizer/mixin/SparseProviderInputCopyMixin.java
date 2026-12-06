package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.api.stacks.GenericStack;
import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
import com.syaru.ae2craftingoptimizer.optimization.ProviderPayloadProgram;
import com.syaru.ae2craftingoptimizer.optimization.SparseProviderInputCopy;
import com.syaru.ae2craftingoptimizer.optimization.NativeCraftingProviderIndex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class SparseProviderInputCopyMixin implements NativeCraftingProviderIndex.PatternSlot {
    @Unique private volatile NativeCraftingProviderIndex.Binding aco$directProviderRoute;

    @Override public NativeCraftingProviderIndex.Binding aco$registeredProviderRoute() {
        return aco$directProviderRoute;
    }

    @Override public void aco$registeredProviderRoute(Object writer, NativeCraftingProviderIndex.Binding route) {
        if (NativeCraftingProviderIndex.mayPublish(writer)) aco$directProviderRoute = route;
    }
    @Shadow @Final private GenericStack[] sparseInputs;
    @Unique
    private volatile ProviderPayloadProgram aco$orderedFirst;
    @Unique
    private volatile ProviderPayloadProgram aco$orderedSecond;

    @Unique private volatile ProviderPayloadProgram aco$providerProgram;
    @Unique private volatile boolean aco$programAttempted;
    @Unique private static final boolean aco$copySingleton = Boolean.getBoolean("aco.measure.sparseProviderInputCopy");

    @Inject(method = "pushInputsToExternalInventory", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails;pushInputsToExternalInventory([Lappeng/api/stacks/KeyCounter;Lappeng/api/crafting/IPatternDetails$PatternInputSink;)V"),
            cancellable = true, require = 1, allow = 1)
    private void aco$emitNativeDensePayload(KeyCounter[] payload, IPatternDetails.PatternInputSink sink,
            CallbackInfo ci) {
        if (ProviderPayloadProgram.ENABLED && (Object) getClass() == AEProcessingPattern.class
                && ProviderPayloadProgram.emitDense(payload, sink)) ci.cancel();
    }

    @Inject(method = "pushInputsToExternalInventory", at = @At(value = "NEW",
            target = "()Lappeng/api/stacks/KeyCounter;"), cancellable = true, require = 1, allow = 1)
    private void aco$emitCheckedProcessingPayload(KeyCounter[] payload, IPatternDetails.PatternInputSink sink,
            CallbackInfo ci) {
        if (OrderedExecutionFeatures.crafting()
                && ProcessingExecutionProgram.supportsOrderedPattern((IPatternDetails) (Object) this)) {
            ProviderPayloadProgram.offered();
            ProviderPayloadProgram selected = this.aco$orderedFirst;
            if (selected == null || !selected.matches(payload)) {
                ProviderPayloadProgram second = this.aco$orderedSecond;
                if (second != null && second.matches(payload)) {
                    selected = second;
                } else {
                    ProviderPayloadProgram compiled = ProviderPayloadProgram.compile(sparseInputs, payload);
                    if (compiled != null && compiled.matches(payload)) {
                        this.aco$orderedSecond = this.aco$orderedFirst;
                        this.aco$orderedFirst = compiled;
                        selected = compiled;
                    } else {
                        selected = null;
                    }
                }
            }
            if (selected != null) {
                selected.emit(sparseInputs, payload, sink);
                ci.cancel();
                return;
            }
        }

        if (!ProviderPayloadProgram.ENABLED || (Object) getClass() != AEProcessingPattern.class) return;
        if (!OrderedExecutionFeatures.crafting()) ProviderPayloadProgram.offered();
        if (!aco$programAttempted) {
            aco$providerProgram = ProviderPayloadProgram.compile(sparseInputs, payload);
            aco$programAttempted = true;
        }
        var program = aco$providerProgram;
        if (program != null && program.matches(payload)) {
            program.emit(sparseInputs, payload, sink);
            ci.cancel();
        }
    }

    @Redirect(method = "pushInputsToExternalInventory", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;addAll(Lappeng/api/stacks/KeyCounter;)V"),
            require = 1, allow = 1)
    private void aco$copySparseProviderInput(KeyCounter snapshot, KeyCounter source) {
        if (aco$copySingleton) SparseProviderInputCopy.append(snapshot, source);
        else snapshot.addAll(source);
    }
}
