package com.syaru.ae2craftingoptimizer.v3.ledger;

/** Diagnostic counters for {@link FlatNetworkLedger}. */
public final class LedgerDiag {

    private long deltaUpdates;
    private long fullResyncCount;
    private long infinityFullScans;
    private long truthMismatchCount;

    public void recordDeltaUpdate() {
        this.deltaUpdates++;
    }

    public void recordFullResync(final boolean scannedInfinityCells) {
        this.fullResyncCount++;
        if (scannedInfinityCells) {
            this.infinityFullScans++;
        }
    }

    public void addTruthMismatches(final long mismatches) {
        this.truthMismatchCount += mismatches;
    }

    public long deltaUpdates() {
        return this.deltaUpdates;
    }

    public long fullResyncCount() {
        return this.fullResyncCount;
    }

    public long infinityFullScans() {
        return this.infinityFullScans;
    }

    public long truthMismatchCount() {
        return this.truthMismatchCount;
    }
}
