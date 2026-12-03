package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.AssemblerMatrixBusyCountCache;
import com.syaru.ae2craftingoptimizer.optimization.OptimizationMetrics;
import com.syaru.ae2craftingoptimizer.optimization.ServerTickClock;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(
        targets = "com.glodblock.github.extendedae.common.me.matrix.ClusterAssemblerMatrix",
        priority = 1100,
        remap = false)
public abstract class ExtendedAeAssemblerMatrixClusterCacheMixin {
    @Unique
    private static final String ACO$CLUSTER = "com.glodblock.github.extendedae.common.me.matrix.ClusterAssemblerMatrix";
    @Unique
    private static final String ACO$CRAFTER = "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter";
    @Unique
    private static final String ACO$PLUS_CRAFTER = "com.extendedae_plus.content.matrix.CrafterCorePlusBlockEntity";
    @Unique
    private long aco$statusTick = Long.MIN_VALUE;
    @Unique
    private boolean aco$statusValue;
    @Unique
    private boolean aco$statusSeen;
    @Unique
    private Object aco$lastAvailableCrafter;
    @Unique
    private boolean aco$routeKnown;
    @Unique
    private volatile boolean aco$routeUnowned;
    @Unique
    private Thread aco$routeThread;

    @Inject(method = "getAvailableCrafter", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$reuseAvailableCrafter(CallbackInfoReturnable<Object> cir) {
        if (aco$routeKnown && aco$canReuseRoute()) cir.setReturnValue(aco$lastAvailableCrafter);
    }

    @Inject(method = "getAvailableCrafter", at = @At("RETURN"), require = 0)
    private void aco$rememberAvailableCrafter(CallbackInfoReturnable<Object> cir) {
        if (aco$canReuseRoute()) {
            aco$lastAvailableCrafter = cir.getReturnValue();
            aco$routeKnown = true;
        }
    }

    @Unique
    private boolean aco$canReuseRoute() {
        return !aco$routeUnowned && aco$routeThread == Thread.currentThread()
                && ACOConfig.cacheAssemblerMatrixRouting() && ACO$CLUSTER.equals(getClass().getName())
                && MatrixRouteOwner.VERIFIED;
    }

    @Inject(method = "addCrafter", at = @At("HEAD"), require = 0)
    private void aco$bindRouteOwner(@Coerce Object crafter, CallbackInfo ci) {
        aco$routeKnown = false;
        if (aco$routeUnowned) return;
        var owner = Thread.currentThread();
        if (aco$routeThread == null) aco$routeThread = owner;
        if (aco$routeThread != owner || crafter == null
                || !ACO$CRAFTER.equals(crafter.getClass().getName()) && !ACO$PLUS_CRAFTER.equals(crafter.getClass().getName())) {
            aco$routeUnowned = true;
        }
    }

    @Inject(method = "addCrafter", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ReferenceSet;add(Ljava/lang/Object;)Z"), require = 0)
    private void aco$invalidateBeforeAddingMembership(CallbackInfo ci) {
        aco$routeKnown = false;
    }

    @Inject(method = "updateCrafter", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lit/unimi/dsi/fastutil/objects/ReferenceSet;remove(Ljava/lang/Object;)Z"), require = 0)
    private void aco$invalidateBeforeReplacingMembership(CallbackInfo ci) {
        aco$routeKnown = false;
        if (aco$routeThread != Thread.currentThread()) aco$routeUnowned = true;
    }

    @Inject(method = "getBusyCrafterAmount", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$reuseBusyCount(CallbackInfoReturnable<Integer> cir) {
        Integer cached = AssemblerMatrixBusyCountCache.get(this);
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }

    @Inject(method = "getBusyCrafterAmount", at = @At("RETURN"), require = 0)
    private void aco$storeBusyCount(CallbackInfoReturnable<Integer> cir) {
        AssemblerMatrixBusyCountCache.put(this, cir.getReturnValue());
    }

    @Inject(method = {"updateCrafter", "addCrafter", "destroy"}, at = @At("HEAD"), require = 0)
    private void aco$invalidateBusyCount(CallbackInfo ci) {
        AssemblerMatrixBusyCountCache.invalidate(this);
    }

    @Inject(method = "destroy", at = @At("HEAD"), require = 0)
    private void aco$endRouteOwnership(CallbackInfo ci) {
        aco$routeUnowned = true;
        aco$lastAvailableCrafter = null;
    }

    @Inject(method = {"addTileEntity", "done", "destroy"}, at = @At("HEAD"), require = 0)
    private void aco$invalidateStatusCoalescingForStructureChange(CallbackInfo ci) {
        aco$statusSeen = false;
    }

    @Inject(method = "updateStatus", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$coalesceStatusUpdate(boolean status, CallbackInfo ci) {
        if (!ACOConfig.coalesceAssemblerMatrixStatusUpdates()) {
            return;
        }
        long tick = ServerTickClock.currentTick();
        if (tick == 0L) {
            return;
        }
        if (aco$statusSeen && aco$statusTick == tick && aco$statusValue == status) {
            OptimizationMetrics.recordAssemblerMatrixStatusUpdateCoalesced();
            ci.cancel();
            return;
        }
        aco$statusSeen = true;
        aco$statusTick = tick;
        aco$statusValue = status;
    }

    private static final class MatrixRouteOwner {
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final String ROUTING = ACO + "ExtendedAeAssemblerMatrixClusterCacheMixin";
        private static final String BUSY = ACO + "ExtendedAePlusAssemblerMatrixBusyCaptureMixin";
        private static final String PLUS = "extendedae_plus.mixins.json:extendedae.common.matrix.ClusterAssemblerMatrixMixin";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("expatternprovider",
                ACO$CLUSTER.replace('.', '/') + ".class",
                "3f52b5686f7303c5aea730b020709b61fce36ae9d47d3ecb11ea5a5c17f5a1aa")
                && (ScopedTransformOwners.matchesPhysical(ACO$CLUSTER, Set.of(ROUTING), Set.of(ROUTING))
                    || OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                            "com/extendedae_plus/mixin/extendedae/common/matrix/ClusterAssemblerMatrixMixin.class",
                            "efb7b67e5693da1b23ed9a74817ae7bcc2eae2f06450c4a763d5105f113ac81a")
                        && ScopedTransformOwners.matchesPhysical(
                            ACO$CLUSTER, Set.of(ROUTING, PLUS), Set.of(ROUTING, PLUS, BUSY)));
    }
}
