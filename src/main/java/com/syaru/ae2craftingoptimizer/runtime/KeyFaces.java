package com.syaru.ae2craftingoptimizer.runtime;

import appeng.helpers.patternprovider.PatternProviderTarget;

/**
 * Where each key of a copy ({@link CopyInputs}) goes into one target of a push: the target itself for a provider's bulk
 * push, the face its pattern names for an AdvancedAE batch. {@link CopyTargets#crossBefore} reads each key's room there.
 */
@FunctionalInterface
public interface KeyFaces {
    /** The target, or face of it, key {@code key} of the copy goes into; null when it has none. */
    PatternProviderTarget faceOf(int key);
}
