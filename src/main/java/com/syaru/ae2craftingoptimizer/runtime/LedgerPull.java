package com.syaru.ae2craftingoptimizer.runtime;

/** How a storage bus of another grid found the ledger it reads ({@link FlatNetworkLedger#pull}). */
enum LedgerPull {
    /** Up to date in the current cascade and not on a cycle: its totals may be read. */
    FRESH,
    /** Its update is running: the bus closes a cycle, and every update on the cycle falls back to AE2's own. */
    CYCLE,
    /** The chain of pulls is too deep: the bus is listed (a listing that comes back to a running ledger still closes a cycle). */
    TOO_DEEP,
    /** The ledger is not in use (AE2's own update runs, on a cycle or not): the bus is listed. */
    UNUSABLE
}
