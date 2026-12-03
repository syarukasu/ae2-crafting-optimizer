package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.DeclaredTransmissionTypes;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import java.util.EnumMap;
import java.util.Map;
import mekanism.api.RelativeSide;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mekanism.common.tile.component.config.ConfigInfo", remap = false)
public abstract class MekanismProviderSlotRoutesMixin {
    @Shadow @Final private Map<RelativeSide, DataType> sideConfig;
    @Shadow @Final private Map<DataType, ISlotInfo> slotInfo;

    @Unique private static final RelativeSide[] ACO$SIDES = RelativeSide.values();
    @Unique private volatile ISlotInfo[] aco$slotRoutes;

    @Unique
    private ISlotInfo[] aco$providerSlotRoutes(RelativeSide side) {
        if (side == null || ((Object) this).getClass() != ConfigInfo.class) return null;
        var routes = aco$slotRoutes;
        if (routes != null) return routes;
        if (!OrderedBalmDispatch.currentScope().isActive() || !DeclaredTransmissionTypes.ownsProviderSlotRoutes()
                || sideConfig == null || sideConfig.getClass() != EnumMap.class
                || slotInfo == null || slotInfo.getClass() != EnumMap.class) return null;
        return aco$prepareSlotRoutes();
    }

    @Unique
    private ISlotInfo[] aco$prepareSlotRoutes() {
        synchronized (sideConfig) {
            var routes = aco$slotRoutes;
            if (routes == null) {
                routes = new ISlotInfo[ACO$SIDES.length];
                for (var side : ACO$SIDES) routes[side.ordinal()] = slotInfo.get(sideConfig.get(side));
                aco$slotRoutes = routes;
            }
            return routes;
        }
    }

    @Redirect(method = {"addDisabledSides", "setDataType", "addSlotInfo", "incrementDataType", "decrementDataType"},
            at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 5, allow = 5)
    private <K, V> V aco$writeSlotRoute(Map<K, V> target, K key, V value) {
        if (sideConfig.getClass() != EnumMap.class || target.getClass() != EnumMap.class
                || ((Object) this).getClass() != ConfigInfo.class) return target.put(key, value);
        // Publication and the actual native put share a private monitor.
        synchronized (sideConfig) {
            aco$slotRoutes = null;
            return target.put(key, value);
        }
    }
}
