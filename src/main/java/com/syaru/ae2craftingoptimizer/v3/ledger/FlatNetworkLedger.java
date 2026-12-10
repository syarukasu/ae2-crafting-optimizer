package com.syaru.ae2craftingoptimizer.v3.ledger;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.BigCounts;
import java.math.BigInteger;
import java.util.Objects;

/**
 * Differential network inventory ledger backed by {@link BigCountTable} (M3).
 *
 * <p>Tracks exact {@code BigInteger} totals (up to {@code 10^1024}) for mixed regular + external +
 * ExtendedAE Plus infinity storage without enumerating infinity cells on every tick.
 */
public final class FlatNetworkLedger {

    private final BigCountTable table;
    private final LedgerDiag diag;
    private long storageGeneration;
    private boolean resyncRequired;

    /** Creates a new empty ledger. */
    public FlatNetworkLedger() {
        this.table = new BigCountTable();
        this.diag = AcoFlags.ENABLE_DIAG ? new LedgerDiag() : null;
        this.storageGeneration = 0L;
        this.resyncRequired = false;
    }

    /**
     * Returns the underlying unified count table.
     *
     * @return internal count table
     */
    public BigCountTable counts() {
        return this.table;
    }

    /**
     * Applies a signed {@code long} delta from a regular cell, drive, or external storage bus.
     *
     * @param keyId dense key ID
     * @param signedDelta positive for insert, negative for extract
     */
    public void applyDeltaLong(final int keyId, final long signedDelta) {
        if (signedDelta == 0L) {
            return;
        }
        BigCounts.applySigned(this.table, keyId, signedDelta);
        if (AcoFlags.ENABLE_DIAG && this.diag != null) {
            this.diag.recordDeltaUpdate();
        }
    }

    /**
     * Applies a direct {@link BigInteger} delta from an infinity cell without scanning other keys.
     *
     * @param keyId dense key ID
     * @param signedDelta positive for insert, negative for extract
     */
    public void applyInfinityDelta(final int keyId, final BigInteger signedDelta) {
        Objects.requireNonNull(signedDelta, "signedDelta");
        final int sign = signedDelta.signum();
        if (sign == 0) {
            return;
        }
        if (sign > 0) {
            this.table.addBig(keyId, signedDelta);
        } else {
            this.table.subtractUpToBig(keyId, signedDelta.negate());
        }
        if (AcoFlags.ENABLE_DIAG && this.diag != null) {
            this.diag.recordDeltaUpdate();
        }
    }

    /**
     * Marks the ledger for resync when cells are inserted/removed or mounts change.
     */
    public void invalidateMountTopology() {
        this.storageGeneration++;
        this.resyncRequired = true;
    }

    /**
     * Returns whether a mount topology change requires resynchronization.
     *
     * @return {@code true} if resync is pending
     */
    public boolean isResyncRequired() {
        return this.resyncRequired;
    }

    /**
     * Returns the monotonic mount topology generation.
     *
     * @return generation counter
     */
    public long storageGeneration() {
        return this.storageGeneration;
    }

    /**
     * Replaces ledger state from a mount resync snapshot.
     *
     * @param rebuilt exact rebuilt totals
     * @param scannedInfinityCells {@code true} only if infinity cells had to be enumerated
     */
    public void commitResyncSnapshot(
            final BigCountTable rebuilt,
            final boolean scannedInfinityCells) {
        Objects.requireNonNull(rebuilt, "rebuilt");
        final int maxSlots = Math.max(this.table.capacity(), rebuilt.capacity());
        for (int id = 0; id < maxSlots; id++) {
            final BigInteger truth = rebuilt.getBig(id);
            if (!this.table.getBig(id).equals(truth)) {
                this.table.setExact(id, truth);
            }
        }
        this.resyncRequired = false;
        if (AcoFlags.ENABLE_DIAG && this.diag != null) {
            this.diag.recordFullResync(scannedInfinityCells);
        }
    }

    /**
     * Flushes only dirty keys to watchers via TZCNT bitset draining.
     *
     * @param sink watcher callback
     * @return number of keys notified
     */
    public int flushWatchers(final StorageWatcherSink sink) {
        Objects.requireNonNull(sink, "sink");
        return this.table.drainDirty(id -> sink.onKeyChanged(id, this.table.getLongClamped(id)));
    }

    /**
     * Independently verifies every key against a ground-truth {@link BigCountTable} built from
     * raw infinity cell {@link BigInteger}s plus regular/external {@code long} totals.
     *
     * @param independentTruth exact ground truth table
     * @return number of mismatched keys (must be {@code 0})
     */
    public int verifyAgainstIndependentTruth(final BigCountTable independentTruth) {
        Objects.requireNonNull(independentTruth, "independentTruth");
        final int limit = Math.max(this.table.capacity(), independentTruth.capacity());
        int mismatches = 0;
        for (int id = 0; id < limit; id++) {
            if (!this.table.getBig(id).equals(independentTruth.getBig(id))) {
                mismatches++;
            }
        }
        if (AcoFlags.ENABLE_DIAG && this.diag != null && mismatches > 0) {
            this.diag.addTruthMismatches(mismatches);
        }
        return mismatches;
    }

    /**
     * Returns diagnostic counters when {@link AcoFlags#ENABLE_DIAG} is enabled, else {@code null}.
     *
     * @return diagnostics or {@code null}
     */
    public LedgerDiag diagOrNull() {
        return this.diag;
    }
}
