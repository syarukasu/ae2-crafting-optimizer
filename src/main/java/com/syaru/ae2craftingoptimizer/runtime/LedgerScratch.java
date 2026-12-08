package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/** Buffers reused by every listing of one ledger, so a steady-state update allocates nothing. */
final class LedgerScratch {
    private final KeyCounter listing = new KeyCounter();
    private Object2LongOpenHashMap<AEKey> spare = new Object2LongOpenHashMap<>();

    KeyCounter listing() {
        return listing;
    }

    Object2LongOpenHashMap<AEKey> takeSpare() {
        Object2LongOpenHashMap<AEKey> taken = spare;
        taken.clear();
        return taken;
    }

    void giveSpare(Object2LongOpenHashMap<AEKey> returned) {
        returned.clear();
        spare = returned;
    }
}
