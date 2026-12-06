package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = {
    "net.blay09.mods.balm.forge.capability.ForgeBalmCapabilities$BlockEntityCapabilityProvider",
    "net.blay09.mods.balm.api.capability.CapabilityType"
}, remap = false)
public final class OrderedBalmWitnessMixin {
    private OrderedBalmWitnessMixin() {}
}
