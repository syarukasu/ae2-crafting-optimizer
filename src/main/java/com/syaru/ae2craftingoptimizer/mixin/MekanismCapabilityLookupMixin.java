package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismCapabilityLookup;
import java.util.Map;
import mekanism.common.capabilities.resolver.ICapabilityResolver;
import net.minecraftforge.common.capabilities.Capability;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.CapabilityCache", remap = false)
public abstract class MekanismCapabilityLookupMixin implements MekanismCapabilityLookup {
    @Shadow @Final private Map<Capability<?>, ICapabilityResolver> capabilityResolvers;

    @Override
    public ICapabilityResolver aco$findResolver(Capability<?> capability) {
        return capabilityResolvers.get(capability);
    }
}
