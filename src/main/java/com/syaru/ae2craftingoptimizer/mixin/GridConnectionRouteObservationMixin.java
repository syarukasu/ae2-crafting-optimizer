package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.pathfinding.IPathItem;
import com.syaru.ae2craftingoptimizer.access.GridConnectionRouteObserved;
import com.syaru.ae2craftingoptimizer.access.GridConnectionSnapshotAccess;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GridConnection.class, remap = false)
public abstract class GridConnectionRouteObservationMixin implements GridConnectionRouteObserved {
    @Unique private GridNode aco$firstEndpoint;
    @Unique private GridNode aco$secondEndpoint;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void aco$captureEndpoints(GridNode first, GridNode second, Direction direction, CallbackInfo callback) {
        aco$firstEndpoint = first;
        aco$secondEndpoint = second;
    }

    @Inject(method = "setControllerRoute", at = @At("HEAD"), require = 1)
    private void aco$checkRouteMutation(IPathItem closest, CallbackInfo callback) {
        // Check both original endpoints before the native branch, whose condition can change.
        if (aco$firstEndpoint instanceof GridConnectionSnapshotAccess first) {
            first.aco$rejectForeignRouteMutation();
        }
        if (aco$secondEndpoint instanceof GridConnectionSnapshotAccess second) {
            second.aco$rejectForeignRouteMutation();
        }
    }
}
