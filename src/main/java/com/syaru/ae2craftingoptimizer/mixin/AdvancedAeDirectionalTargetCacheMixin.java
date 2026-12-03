package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKeyType;
import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.util.BlockApiCache;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
        if (!OrderedExecutionFeatures.crafting() || !RouteOwner.VERIFIED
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
                || !OrderedExecutionFeatures.crafting() || !RouteOwner.VERIFIED) return cache.find(side);
        var scope = OrderedBalmDispatch.currentScope();
        var previous = scope.enter(OrderedBalmDispatch.Lookup.TARGET);
        try {
            return ProviderBlockObservation.findDirect(this, cache, side);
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
                || !RouteOwner.VERIFIED || !ProviderBlockObservation.hasConnectedLookup()) {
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
                || OrderedExecutionFeatures.crafting() && RouteOwner.NATIVE_ORDINARY_STORAGE)) {
            cir.setReturnValue(wrapMeStorage(new AdvancedAeDirectionalTargetStorage(externalStorages)));
        }
    }

    private static final class RouteOwner {
        private static final String TARGET = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache";
        private static final String ADAPTER = TARGET + "$1";
        private static final String COMPOSITE = "appeng.me.storage.CompositeStorage";
        private static final Set<String> MIXINS = Set.of(
                "ae2_crafting_optimizer.mixins.json:AdvancedAeDirectionalTargetCacheMixin");
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(TARGET, MIXINS, MIXINS);
        private static final boolean NATIVE_ORDINARY_STORAGE = verifyOrdinaryStorage();

        private static boolean verifyOrdinaryStorage() {
            if (!VERIFIED || !OptionalAddonMixinContracts.matchesClass("advanced_ae",
                    ADAPTER.replace('.', '/') + ".class",
                    "d29849e7e82e04ea93ed356a59bd872a98d9b51aad91193a17ac44032e505a2e")
                    || !OptionalAddonMixinContracts.matchesClass("ae2", COMPOSITE.replace('.', '/') + ".class",
                    "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9")) return false;
            try {
                var loader = AdvancedAeDirectionalTargetStorage.class.getClassLoader();
                Class.forName(ADAPTER, false, loader);
                Class.forName(COMPOSITE, false, loader);
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return false;
            }
            return ScopedTransformOwners.matchesPhysical(ADAPTER, Set.of(), Set.of())
                    && ScopedTransformOwners.matchesPhysical(COMPOSITE, Set.of(), Set.of(
                            "ae2_crafting_optimizer.mixins.json:ReceiptCompositeMixin",
                            "ae2_crafting_optimizer.mixins.json:CompositeStoragePublicationMixin"));
        }
    }
}
