package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.pathfinding.IPathItem;
import com.syaru.ae2craftingoptimizer.access.GridConnectionRouteObserved;
import com.syaru.ae2craftingoptimizer.access.GridConnectionSnapshotAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GridConnection.class, remap = false)
public abstract class GridConnectionRouteObservationMixin implements GridConnectionRouteObserved {
    @Shadow private GridNode sideA;
    @Shadow private GridNode sideB;

    @Inject(method = "setControllerRoute", at = @At("HEAD"), require = 1)
    private void aco$checkRouteMutation(IPathItem closest, CallbackInfo callback) {
        if (sideB == closest) {
            if (sideA instanceof GridConnectionSnapshotAccess first) {
                first.aco$rejectForeignRouteMutation();
            }
            if (sideB instanceof GridConnectionSnapshotAccess second) {
                second.aco$rejectForeignRouteMutation();
            }
        }
    }
}
