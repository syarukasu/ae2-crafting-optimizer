package com.extendedae_plus.api.crafting;

import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;

/** Compile-only signature of ExtendedAE Plus 1.6: several crafts of a pattern as one. Never bundled. */
public abstract class ScaledMolecularAssemblerPattern implements IMolecularAssemblerSupportedPattern {
    public abstract IMolecularAssemblerSupportedPattern getOriginal();

    public abstract long getMultiplier();
}
