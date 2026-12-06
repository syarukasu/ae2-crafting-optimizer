package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.DeclaredTransmissionTypes;
import mekanism.common.tile.component.TileComponentConfig;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.CapabilityCache", remap = false)
public abstract class OrderedMekTransmissionMixin {
    @Redirect(method = "isCapabilityDisabled(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Z",
            at = @At(value = "INVOKE", target = "Lmekanism/common/tile/component/TileComponentConfig;isCapabilityDisabled(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Z"),
            require = 0, allow = 1)
    private boolean aco$checkConfiguredType(TileComponentConfig config, Capability<?> cap, Direction side) {
        return DeclaredTransmissionTypes.isDisabled(config, cap, side);
    }
}
