package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKeyType;
import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.util.BlockApiCache;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.integration.ExecutionRouteOwners;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache", remap = false)
public abstract class AdvancedAeDirectionalTargetCacheMixin {
    @Unique private Thread aco$targetThread;
    @Unique private boolean aco$enteringNativeFind;
    @Shadow @Final private IActionSource src;
    @Shadow @Final private HashMap<Direction, Map<AEKeyType, ExternalStorageStrategy>> strategiesMap;

    @Shadow abstract PatternProviderTarget find(Direction side);

    @Shadow
    private PatternProviderTarget wrapMeStorage(MEStorage storage) {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1)
    private void aco$bindTargetThread(ServerLevel level, BlockPos pos, Direction face,
            IActionSource source, CallbackInfo ci) {
        if (level != null && level.getServer().isSameThread()) aco$targetThread = Thread.currentThread();
    }

    @Inject(method = "find", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void aco$observeNativeTarget(Direction side, CallbackInfoReturnable<PatternProviderTarget> cir) {
        if (aco$targetThread != Thread.currentThread()) return;
        if (aco$enteringNativeFind) {
            // Consume the bridge before the native body. A wrapper callback can enter a new query.
            aco$enteringNativeFind = false;
            return;
        }
        if (!OrderedExecutionFeatures.crafting() || !ExecutionRouteOwners.directionalTarget()
                || !ProviderBlockObservation.hasConnectedLookup()) return;
        try (var observation = ProviderBlockObservation.open()) {
            aco$enteringNativeFind = true;
            try {
                cir.setReturnValue(find(side));
            } finally {
                aco$enteringNativeFind = false;
            }
        }
    }

    @Redirect(method = "find",
            at = @At(value = "INVOKE", target =
                    "Lappeng/util/BlockApiCache;find(Lnet/minecraft/core/Direction;)Ljava/lang/Object;"),
            require = 0, allow = 1)
    private Object aco$resolveDirectStorage(BlockApiCache<?> cache, Direction side) {
        if (aco$targetThread != Thread.currentThread()
                || !OrderedExecutionFeatures.crafting() || !ExecutionRouteOwners.directionalTarget()) return cache.find(side);
        var scope = OrderedBalmDispatch.currentScope();
        var previous = scope.enter(OrderedBalmDispatch.Lookup.TARGET);
        try {
            var strategies = strategiesMap.getClass() == HashMap.class ? strategiesMap.get(side) : null;
            return ProviderBlockObservation.findDirectional(this, cache, side,
                    strategies != null && strategies.getClass() == IdentityHashMap.class);
        } finally {
            scope.restore(previous);
        }
    }

    @Redirect(method = "find", at = @At(value = "INVOKE", target =
            "Lappeng/api/behaviors/ExternalStorageStrategy;createWrapper(ZLjava/lang/Runnable;)Lappeng/api/storage/MEStorage;"),
            require = 1, allow = 1)
    private MEStorage aco$resolveObservedWrapper(ExternalStorageStrategy strategy, boolean extractableOnly,
            Runnable invalidationListener) {
        if (aco$targetThread != Thread.currentThread() || !OrderedExecutionFeatures.crafting()
                || !ExecutionRouteOwners.directionalTarget() || !ProviderBlockObservation.hasConnectedLookup()) {
            return strategy.createWrapper(extractableOnly, invalidationListener);
        }
        return ProviderBlockObservation.createObservedWrapper(this, strategy, extractableOnly, invalidationListener);
    }

    @Inject(method = "find(Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;",
            at = @At(value = "NEW", target = "(Ljava/util/Map;)Lappeng/me/storage/CompositeStorage;"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0)
    private void aco$routeDirectionalInsert(Direction requestedSide, CallbackInfoReturnable<PatternProviderTarget> cir,
            Direction resolvedSide, MEStorage directStorage, IdentityHashMap<AEKeyType, MEStorage> externalStorages) {
        // This point is after every capability/strategy call and the native non-empty check.
        if (ACOConfig.enableCountedProcessingTransfers() && (requestedSide != null
                || OrderedExecutionFeatures.crafting() && ExecutionRouteOwners.directionalNativeStorage())) {
            var target = wrapMeStorage(new AdvancedAeDirectionalTargetStorage(externalStorages));
            if (target instanceof MekanismPatternReceipt.Target owned) owned.aco$privateExternalComposite(src);
            cir.setReturnValue(target);
        }
    }

}
