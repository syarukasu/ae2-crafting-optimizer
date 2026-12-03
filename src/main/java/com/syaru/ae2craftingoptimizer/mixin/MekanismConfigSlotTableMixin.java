package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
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
import com.syaru.ae2craftingoptimizer.mekanism.DeclaredTransmissionTypes;

/** Resolves relative faces at configuration writes using the same slot-info objects as Mekanism. */
@Pseudo
@Mixin(targets = "mekanism.common.tile.component.config.ConfigInfo", remap = false)
public abstract class MekanismConfigSlotTableMixin {
    @Shadow @Final private Map<RelativeSide, DataType> sideConfig;
    @Shadow @Final private Map<DataType, ISlotInfo> slotInfo;
    @Unique private static final RelativeSide[] ACO$SIDES = RelativeSide.values();
    @Unique private volatile ISlotInfo[] aco$faceSlots;
    @Unique private static volatile boolean aco$configOwnerVerified;
    @Unique private static volatile long aco$nextOwnerCheck;

    @Unique
    private ISlotInfo[] aco$providerSlotRoutes(RelativeSide side) {
        if (side == null || !OrderedExecutionFeatures.crafting()) return null;
        var slots = aco$faceSlots;
        // Only an unpublished table needs the exact-class check; publication already proved it for this instance.
        if (slots == null && ((Object) this).getClass() == ConfigInfo.class && aco$verifiedConfigOwner()) {
            slots = aco$publishFaceSlots();
        }
        return slots;
    }

    @Unique
    private static boolean aco$verifiedConfigOwner() {
        if (aco$configOwnerVerified) return true;
        if (DeclaredTransmissionTypes.ownsProviderSlotRoutes()) {
            aco$configOwnerVerified = true;
            return true;
        }
        long now = System.nanoTime();
        if (aco$nextOwnerCheck != 0 && now - aco$nextOwnerCheck < 0) return false;
        aco$nextOwnerCheck = now + 1_000_000_000L;
        Set<String> owners = Set.of("ae2_crafting_optimizer.mixins.json:MekanismConfigSlotTableMixin");
        aco$configOwnerVerified = ScopedTransformOwners.matchesPhysical(ConfigInfo.class.getName(), owners, owners);
        return aco$configOwnerVerified;
    }

    @Unique
    private synchronized ISlotInfo[] aco$publishFaceSlots() {
        if (aco$faceSlots != null) return aco$faceSlots;
        if (sideConfig.getClass() != EnumMap.class || slotInfo.getClass() != EnumMap.class) return null;
        var slots = new ISlotInfo[ACO$SIDES.length];
        for (var side : ACO$SIDES) slots[side.ordinal()] = slotInfo.get(sideConfig.get(side));
        return aco$faceSlots = slots;
    }

    @Redirect(method = {
            "addDisabledSides([Lmekanism/api/RelativeSide;)V",
            "setDataType(Lmekanism/common/tile/component/config/DataType;[Lmekanism/api/RelativeSide;)V",
            "incrementDataType(Lmekanism/api/RelativeSide;)Lmekanism/common/tile/component/config/DataType;",
            "decrementDataType(Lmekanism/api/RelativeSide;)Lmekanism/common/tile/component/config/DataType;",
            "addSlotInfo(Lmekanism/common/tile/component/config/DataType;Lmekanism/common/tile/component/config/slot/ISlotInfo;)V"
    }, at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 5, allow = 5)
    @SuppressWarnings({"rawtypes", "unchecked"})
    private synchronized Object aco$writeSlotConfig(Map map, Object key, Object value) {
        var previous = map.put(key, value);
        // Publish invalidation before addSlotInfo visits user-owned containers, which can reenter.
        if (previous != value) aco$faceSlots = null;
        return previous;
    }
}
