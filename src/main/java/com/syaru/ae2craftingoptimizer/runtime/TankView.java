package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;

/**
 * The tanks a push target reports for one key type (a Forge fluid handler, a fixture's stand-in): which key each
 * tank holds, its free space, and which keys an empty tank accepts. Read only to prove that the keys of a copy
 * cannot compete for space ({@link TankModel}); the target's own SIMULATE answers must agree with it.
 */
public interface TankView {
    int tanks();

    /** The key tank {@code tank} holds, or null while it is empty. */
    AEKey held(int tank);

    /** The free space of tank {@code tank}. */
    long space(int tank);

    /** Whether tank {@code tank}, empty, accepts {@code key}. */
    boolean accepts(int tank, AEKey key);
}
