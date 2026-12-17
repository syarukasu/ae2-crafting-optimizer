package com.syaru.ae2craftingoptimizer.unified;

import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.InsertOutcome;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * A job's fast lane: whole batches handed to an add-on's contract 3 target ({@link SpiBatches}) or
 * inserted through verified direct sinks, never into a provider whose send list still holds items
 * and never more than its target takes (the probe). Stock or energy found short of the step's booking is
 * counted and logged ({@link #drift}); the lane stays. It is given up for the rest of the job, in memory,
 * only once a target throws, as what it holds is then not known ({@link #demote}): the job's pushes then
 * all take the slow lane, AE2's push per copy.
 */
final class FastLane {
    private static final Logger LOG = LogUtils.getLogger();
    private final Bindings bindings;
    private final UnifiedJob job;
    private boolean demoted;
    private boolean drifted;

    FastLane(Bindings bindings, UnifiedJob job) {
        this.bindings = bindings;
        this.job = job;
    }

    Bindings bindings() {
        return bindings;
    }

    boolean demoted() {
        return demoted;
    }

    /** Gives up the lane for the rest of the job; the first time is logged and counted. */
    void demote(String reason) {
        if (!demoted) {
            demoted = true;
            Diag.count(Diag.Counter.BATCH_DEMOTIONS);
            LOG.warn("ACO: job {} leaves the fast lane for AE2's push per copy: {}", job.meta().jobId(), reason);
        }
    }

    /** Counts a booking found short; the first of the job is logged. The lane stays. */
    void drift(String reason) {
        Diag.count(Diag.Counter.BATCH_DRIFTS);
        if (!drifted) {
            drifted = true;
            LOG.warn("ACO: job {} found less than a fast push booked, pushed what is there: {}",
                    job.meta().jobId(), reason);
        }
    }

    /**
     * What the binding's target takes now, or 0: a provider with items in its send list takes nothing
     * more (the send list never grows by fast pushes), and a cached lane found stale is rebuilt.
     */
    long capacity(ProviderBinding binding, FlatPattern pattern, Level level, long maxBatch) {
        BindingEntry entry = bindings.entry(binding.providerId());
        ProviderPort port = ProviderPort.fast(entry);
        if (port == ProviderPort.SPI) {
            return spiCapacity(entry, pattern, level, maxBatch);
        }
        if (port != ProviderPort.DIRECT || !pattern.direct() || entry.provider().isBusy()) {
            return 0;
        }
        if (!entry.fastStillValid()) {
            bindings.invalidate(pattern.patternId());
            return 0;
        }
        return entry.sink().probeMaxBatches(pattern, maxBatch);
    }

    private long spiCapacity(BindingEntry entry, FlatPattern pattern, Level level, long maxBatch) {
        long limit = entry.provider().isBusy() ? 0
                : SpiBatches.limitOrStale(entry, PatternIds.details(pattern.patternId()), level, maxBatch);
        if (limit < 0) {
            bindings.invalidate(pattern.patternId());
            return 0;
        }
        return limit;
    }

    /**
     * Pushes {@code batchCount} copies, as the probe bounded them. {@link InsertOutcome#REFUSED} is false;
     * {@link InsertOutcome#COMPLETE} and {@link InsertOutcome#PARTIAL_QUEUED} commit inputs once.
     */
    boolean push(ProviderBinding binding, FlatPattern pattern, Level level, long batchCount) {
        BindingEntry entry = bindings.entry(binding.providerId());
        if (ProviderPort.fast(entry) == ProviderPort.SPI) {
            return spiPush(entry, pattern, level, batchCount);
        }
        InsertOutcome outcome = pattern.direct() ? insert(bindings.sink(binding), pattern, batchCount)
                : InsertOutcome.REFUSED;
        if (outcome == InsertOutcome.PARTIAL_QUEUED && AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.BATCH_REMAINDERS, 1);
        }
        return outcome != InsertOutcome.REFUSED;
    }

    /**
     * Contract 3's push ({@link SpiBatches#push}). Should the target throw with no receipt showing its batch
     * committed, nothing was handed over: the inputs the executor took out come back, and the lane is given
     * up, as the target's state is not known. Should its receipt be unreadable ({@link SpiBatches.UnknownCommit}),
     * the batch may have committed: the inputs stay out as stranded (never handed back twice), and the lane is
     * given up. A batch whose receipt shows it committed is never handed back.
     */
    boolean spiPush(BindingEntry entry, FlatPattern pattern, Level level, long batchCount) {
        try {
            return SpiBatches.push(entry, PatternIds.details(pattern.patternId()), level, batchCount);
        } catch (SpiBatches.UnknownCommit unknown) {
            CpuTakes.stranded(job.cpuInventory(), pattern, pattern.inputCount(), batchCount);
            demote("a batch target threw and its receipt could not be read");
            throw unknown;
        } catch (RuntimeException | Error failure) {
            CpuTakes.giveBack(job.cpuInventory(), pattern, batchCount);
            demote("a batch target threw");
            throw failure;
        }
    }

    /**
     * Inserts through a direct sink; the executor took the inputs out of the job's inventory before. Should
     * it throw, the keys it began to hand over stay out as stranded inputs ({@link CpuTakes}), the keys it
     * never reached come back, the lane is given up, and the exception goes on.
     */
    InsertOutcome insert(DirectBatchSink sink, FlatPattern flat, long copies) {
        boolean returned = false;
        try {
            InsertOutcome outcome = sink.insertBatches(flat, copies);
            returned = true;
            return outcome;
        } finally {
            if (!returned) {
                CpuTakes.stranded(job.cpuInventory(), flat, sink.keysReached(), copies);
                demote("a direct sink threw");
            }
        }
    }
}
