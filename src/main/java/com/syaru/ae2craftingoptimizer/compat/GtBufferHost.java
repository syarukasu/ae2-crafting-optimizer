package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.networking.IManagedGridNode;

/** The members of GTCEu's ME pattern buffer its own push reads first; the buffer has them already. */
public interface GtBufferHost {
    /** Whether the buffer is part of a formed multiblock. */
    boolean isFormed();

    /** The buffer's grid node. */
    IManagedGridNode getMainNode();

    /** Whether the buffer refuses pushes for now (never in GTCEu 7.5.3). */
    boolean isBusy();
}
