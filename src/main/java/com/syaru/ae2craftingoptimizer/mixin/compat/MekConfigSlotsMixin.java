package com.syaru.ae2craftingoptimizer.mixin.compat;

import java.util.Map;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** After the original facing check, answer occupied sides with a single read of Mekanism's own live cache. */
@Pseudo
@Mixin(targets = "mekanism.common.capabilities.holder.ConfigHolder", remap = false)
public abstract class MekConfigSlotsMixin {
    @Shadow
    @Final
    private Map<Direction, ISlotInfo> cachedSlotInfo;

    @Inject(method = "getSlotInfo", at = @At(value = "INVOKE",
            target = "Ljava/util/Map;containsKey(Ljava/lang/Object;)Z"), cancellable = true, require = 0)
    void aco$cachedSide(Direction side, CallbackInfoReturnable<ISlotInfo> result) {
        ISlotInfo hit = cachedSlotInfo.get(side);
        if (hit != null || cachedSlotInfo.containsKey(side)) {
            result.setReturnValue(hit);
        }
    }
}
