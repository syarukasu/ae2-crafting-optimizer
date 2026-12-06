package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.GTCountedInputPush;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderTargetQueryMixin implements ProviderBlockObservation.InitialTarget {
    @Shadow @Final private Set<AEKey> patternInputs;
    @Shadow private PatternProviderTarget findAdapter(Direction side) { throw new AssertionError(); }
    @Unique private int aco$adapterCandidate;

    @Unique
    private PatternProviderTarget aco$orderedFind(boolean requested, PatternProviderLogic provider,
            IPatternDetails pattern, Direction side) {
        // `requested` is the value the caller already read for this same lookup.
        if (!requested) return findAdapter(side);
        boolean authorized = pattern != null
            && pattern.getClass() == AEProcessingPattern.class
            && aco$authorizedProvider(provider)
            && OrderedExecutionFeatures.crafting();
        return aco$findWithBalmScope(side, authorized);
    }

    @Unique
    private static boolean aco$authorizedProvider(PatternProviderLogic provider) {
        // Shared by the initial and residual lookups; subclasses keep the unscoped original lookup.
        return provider != null && provider.getClass() == PatternProviderLogic.class;
    }

    @Unique
    private PatternProviderTarget aco$findWithBalmScope(Direction side, boolean authorized) {
        var scope = OrderedBalmDispatch.currentScope();
        var prev = scope.enter(authorized ? OrderedBalmDispatch.Lookup.TARGET : OrderedBalmDispatch.Lookup.NONE);
        if (!authorized && prev == OrderedBalmDispatch.Lookup.NONE) {
            return findAdapter(side);
        }
        try {
            return findAdapter(side);
        } finally {
            scope.restore(prev);
        }
    }

    @Override
    public void aco$observeAdapterCandidate(boolean empty) {
        aco$adapterCandidate = empty ? 1 : 2;
    }

    @Inject(method = "pushPattern", at = @At("HEAD"), require = 1)
    private void aco$enterPush(IPatternDetails pattern, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (OrderedExecutionFeatures.craftingRequested()) ProviderBlockObservation.clearInitialReceiver();
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.enterProvider(this);
        GTCountedInputPush.enterNativePush((PatternProviderLogic) (Object) this, pattern, inputs);
    }

    @Inject(method = "pushPattern", at = @At("RETURN"), require = 1)
    private void aco$leaveObservedPush(IPatternDetails pattern, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (OrderedExecutionFeatures.craftingRequested()) ProviderBlockObservation.clearInitialReceiver();
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.leaveProvider(this);
    }

    @Inject(method = "updatePatterns", at = @At("HEAD"), require = 1)
    private void aco$invalidatePatternTypes(CallbackInfo ci) {
        GTCountedInputPush.invalidateSharedTypes();
    }

    @Inject(method = "findAdapter", at = @At(value = "NEW",
            target = "appeng/helpers/patternprovider/PatternProviderTargetCache"), require = 0, allow = 1)
    private void aco$forgetClosedReceiverAtConstruction(CallbackInfoReturnable<PatternProviderTarget> cir) {
        ProviderBlockObservation.forgetColdTarget();
    }

    @Inject(method = "pushPattern", at = @At(value = "INVOKE", target =
            "Lappeng/api/implementations/blockentities/ICraftingMachine;pushPattern("
                    + "Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;"
                    + "Lnet/minecraft/core/Direction;)Z"), require = 1)
    private void aco$releasePayload(CallbackInfoReturnable<Boolean> cir) {
        // A machine may keep or modify the array, including when it declines.
        GTCountedInputPush.invalidateSharedTypes();
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE", target =
            "Lappeng/helpers/patternprovider/PatternProviderLogic;findAdapter(Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;"), require = 1)
    private PatternProviderTarget aco$resolveRelevantTypes(PatternProviderLogic provider, Direction side,
            IPatternDetails pattern, KeyCounter[] inputs) {
        var target = aco$resolveLiveTarget(provider, side, pattern, inputs);
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.resolved(provider, side, target);
        return target;
    }

    @Unique
    private PatternProviderTarget aco$resolveLiveTarget(PatternProviderLogic provider, Direction side,
            IPatternDetails pattern, KeyCounter[] inputs) {
        int candidate = aco$adapterCandidate;
        aco$adapterCandidate = 0;
        boolean requested = OrderedExecutionFeatures.craftingRequested();
        var taken = requested ? ProviderBlockObservation.takeClosedReceiver(provider, side) : null;
        var takenEmpty = requested ? ProviderBlockObservation.takeEmptyEndpoint(provider, side) : null;
        Supplier<PatternProviderTarget> legacy = () -> {
            var closed = taken;
            var empty = takenEmpty;
            if (!ACOConfig.enableCountedProcessingTransfers()) return aco$orderedFind(requested, provider, pattern, side);
            if ((closed != null || empty != null) && !ProviderBlockObservation.admitsClosedReceiver(pattern)) {
                // A foreign supportsPushInputsToExternalInventory callback can replace the receiver.
                closed = null;
                empty = null;
            }
            boolean filter = CountedNativeContracts.defaultExternalPush(pattern);
            try (var observation = (!filter && (closed != null || empty != null)
                    || candidate != 0 && ProviderBlockObservation.isAvailable()
                    && (candidate == 1 || ProviderBlockObservation.hasConnectedLookup()))
                    ? ProviderBlockObservation.open() : null) {
                if (observation != null && !filter) {
                    observation.setClosedReceiver(closed);
                    observation.setInitialEmpty(empty);
                }
                if (!filter) return aco$orderedFind(requested, provider, pattern, side);
                // #245: retain native find/insert and close even when an addon callback throws.
                try (var scope = GTCountedInputPush.openTargetQuery(provider, pattern, inputs, patternInputs)) {
                    return aco$orderedFind(requested, provider, pattern, side);
                }
            }
        };
        return (Object) this instanceof DirectPushRouter.Host host
                ? host.aco$directPushTarget(side, pattern, inputs, legacy) : legacy.get();
    }

    @Redirect(method = "sendStacksOut", at = @At(value = "INVOKE", target =
            "Lappeng/helpers/patternprovider/PatternProviderLogic;findAdapter(Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;"), require = 0, allow = 1)
    private PatternProviderTarget aco$resolveResidualTarget(PatternProviderLogic provider, Direction side) {
        var target = aco$findLiveResidualTarget(provider, side);
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.residualResolved(provider, side, target);
        return target;
    }

    @Unique
    private PatternProviderTarget aco$findLiveResidualTarget(PatternProviderLogic provider, Direction side) {
        if (!OrderedExecutionFeatures.craftingRequested()) return findAdapter(side);
        boolean authorized = aco$authorizedProvider(provider) && OrderedExecutionFeatures.crafting();
        // Start after the real insert and its callbacks. Never carry a receiver or capability into this lookup.
        try (var observation = authorized && ProviderBlockObservation.hasConnectedLookup()
                ? ProviderBlockObservation.open() : null) {
            return aco$findWithBalmScope(side, authorized);
        }
    }
}
