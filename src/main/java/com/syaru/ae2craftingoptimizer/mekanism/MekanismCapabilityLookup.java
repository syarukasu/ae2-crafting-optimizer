package com.syaru.ae2craftingoptimizer.mekanism;

import mekanism.common.capabilities.resolver.ICapabilityResolver;
import net.minecraftforge.common.capabilities.Capability;

/** Reads the current Mekanism-owned resolver without exposing its mutable registry. */
public interface MekanismCapabilityLookup {
    ICapabilityResolver aco$findResolver(Capability<?> capability);
}
