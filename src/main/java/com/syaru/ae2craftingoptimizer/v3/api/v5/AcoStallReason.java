package com.syaru.ae2craftingoptimizer.v3.api.v5;

/** Why a step of a job does not go on now ({@link AcoStallDiagnostic}). */
public enum AcoStallReason {
    /** The player, or another mod, paused the craft. */
    PAUSED,
    /** The network has not the power for one more craft, or the CPU itself is off. */
    NO_ENERGY,
    /** No provider on the grid has the pattern, or none of those that have it is online. */
    NO_PROVIDER,
    /** The providers still hold what an earlier push left, wait for their crafting lock, or block for their machine. */
    PROVIDER_BUSY,
    /** No machine beside the providers has room for the inputs, or there is none. */
    TARGET_FULL,
    /** The inputs went out, and what they make has not come back. */
    WAITING_OUTPUT,
    /** The CPU lacks an input: an earlier step has to make it first. */
    WAITING_INPUT,
    /**
     * A provider that does not say what it would take, which may take the inputs at the next tick or refuse them; or a job
     * short of its amount with nothing left to do or await (a pattern of it no longer exists), which only a cancel ends.
     */
    UNKNOWN
}
