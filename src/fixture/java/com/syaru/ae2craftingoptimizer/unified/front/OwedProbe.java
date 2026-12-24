package com.syaru.ae2craftingoptimizer.unified.front;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;

/** Fixture access to a slot's owed counts, which only the unified package reaches. */
public final class OwedProbe {
    private OwedProbe() {
    }

    /**
     * Moves everything {@code job} holds back to owed, as a slot still owes the part of a key beyond a long, or the
     * owed counts a saved slot brings back; returns what moved (for the caller to put back in its network).
     */
    public static BigCountTable oweHeld(ClusterJobs jobs, UnifiedJob job) {
        BigCountTable held = job.cpuInventory();
        BigCountTable owed = jobs.slot(job.meta().jobId()).tables().owed();
        BigCountTable moved = new BigCountTable();
        held.forEachNonZero(id -> {
            owed.addBig(id, held.getBig(id));
            moved.addBig(id, held.getBig(id));
        });
        held.clearAll();
        return moved;
    }
}
