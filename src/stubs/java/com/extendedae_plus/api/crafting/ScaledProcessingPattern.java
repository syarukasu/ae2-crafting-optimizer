package com.extendedae_plus.api.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AEProcessingPattern;

/** Compile-only stub of ExtendedAE Plus 1.5.1 to 1.6.4: {@code multiplier} crafts of a processing pattern as one. */
public abstract class ScaledProcessingPattern implements IPatternDetails {
    public abstract AEProcessingPattern getOriginal();

    public abstract long getMultiplier();
}
