package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGridConnection;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.InWorldGridNode;
import com.syaru.ae2craftingoptimizer.access.GridConnectionRouteObserved;
import com.syaru.ae2craftingoptimizer.access.GridConnectionSnapshotAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GridNode.class, remap = false)
public abstract class GridWorldConnectionSnapshotMixin implements GridConnectionSnapshotAccess {
    @Shadow @Final protected List<GridConnection> connections;
    @Shadow @Final private ServerLevel level;
    @Unique private EnumMap<Direction, IGridConnection> aco$worldConnections;
    @Unique private volatile boolean aco$foreignMutation;
    @Unique private static volatile byte aco$ownership;

    @Inject(method = "getInWorldConnections", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$reuseWorldConnections(CallbackInfoReturnable<Map<Direction, IGridConnection>> callback) {
        if (OrderedExecutionFeatures.crafting() && !aco$foreignMutation && aco$serverThread()
                && aco$worldConnections != null) {
            callback.setReturnValue(aco$worldConnections.clone());
        }
    }

    @Inject(method = "getInWorldConnections", at = @At("RETURN"), require = 0)
    private void aco$rememberWorldConnections(CallbackInfoReturnable<Map<Direction, IGridConnection>> callback) {
        if (aco$worldConnections != null || aco$foreignMutation || !OrderedExecutionFeatures.crafting()
                || !aco$serverThread()
                || !(callback.getReturnValue() instanceof EnumMap<Direction, IGridConnection> result)) {
            return;
        }
        Class<?> nodeType = getClass();
        if (nodeType != InWorldGridNode.class || connections.isEmpty()) {
            return;
        }
        for (var connection : connections) {
            if (connection.getClass() != GridConnection.class || !(connection instanceof GridConnectionRouteObserved)) {
                return;
            }
        }
        if (aco$ownsConnections()) {
            aco$worldConnections = result.clone();
        }
    }

    @Inject(method = { "addConnection", "removeConnection" }, at = @At("HEAD"), require = 0)
    private void aco$invalidateBeforeMembershipChange(IGridConnection connection, CallbackInfo callback) {
        aco$invalidateWorldConnections();
    }

    @Inject(method = "destroy", at = @At(value = "INVOKE", target = "Ljava/util/List;clear()V"), require = 0)
    private void aco$invalidateBeforeClearing(CallbackInfo callback) {
        aco$invalidateWorldConnections();
    }

    @Inject(method = "setControllerRoute", at = @At(value = "INVOKE",
            target = "Ljava/util/List;remove(Ljava/lang/Object;)Z"), require = 0)
    private void aco$invalidateBeforeReordering(CallbackInfo callback) {
        aco$invalidateWorldConnections();
    }

    @Unique
    private void aco$invalidateWorldConnections() {
        if (aco$serverThread()) {
            aco$worldConnections = null;
        } else {
            aco$foreignMutation = true;
        }
    }

    @Unique
    private boolean aco$serverThread() {
        return level != null && level.getServer().isSameThread();
    }

    @Override
    public void aco$rejectForeignRouteMutation() {
        // A native server-thread swap preserves the direction at each endpoint. A foreign
        // read/write can interleave with the individual field stores, so disable reuse first.
        if (!aco$serverThread()) {
            aco$foreignMutation = true;
        }
    }

    @Unique
    private static boolean aco$ownsConnections() {
        byte verdict = aco$ownership;
        if (verdict == 0) {
            try {
                verdict = ScopedTransformOwners.matchesSingleWovenMixin("appeng.me.GridConnection",
                        "ae2_crafting_optimizer.mixins.json:GridConnectionRouteObservationMixin")
                        && ScopedTransformOwners.matchesPhysical("appeng.me.InWorldGridNode", Set.of(), Set.of())
                        && ScopedTransformOwners.matchesSingleWovenMixin("appeng.me.GridNode",
                                "ae2_crafting_optimizer.mixins.json:GridWorldConnectionSnapshotMixin")
                        ? (byte) 1 : (byte) -1;
            } catch (RuntimeException | LinkageError unavailable) {
                verdict = -1;
            }
            aco$ownership = verdict;
        }
        return verdict > 0;
    }
}
