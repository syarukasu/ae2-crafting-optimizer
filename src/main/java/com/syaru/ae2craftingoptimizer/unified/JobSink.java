package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.InsertOutcome;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.List;

/**
 * The v3 executor's {@link BatchSink} for one job on its CPU's grid. Inputs are drawn from the network
 * as tasks need them ({@link JobDraws}). The fast lane hands whole batches to an add-on's contract 3
 * target ({@link SpiBatches}) or inserts them through v2's verified direct sinks, never into a provider
 * whose send list still holds items and never more than its target takes (the probe). The slow lane
 * chooses inputs in ACO as AE2 would ({@link InputResolver}) and hands a provider as many copies as that
 * choice covers in one call ({@link SlowPush}); only what a provider took leaves the job's inventory.
 */
public final class JobSink implements BatchSink {
    private final UnifiedJob job;
    private final SlowInputs slow;
    private final Bindings bindings;
    private final JobDraws draws;
    private final SinkContext context = new SinkContext();
    private final SlowPush push;

    public JobSink(UnifiedJob job, BigCountTable owed) {
        this(job, owed, Providers.AE2);
    }

    public JobSink(UnifiedJob job, BigCountTable owed, Providers providers) {
        this.job = job;
        this.slow = new SlowInputs(job.cpuInventory());
        this.push = new SlowPush(slow.resolution());
        this.bindings = new Bindings(providers);
        this.draws = new JobDraws(owed, job.cpuInventory());
    }

    /** Prepares this sink for one tick of the job on {@code host}'s grid. */
    public void begin(UnifiedHost host, WaitingBitMask mask, long serverTick) {
        context.set(host, mask, serverTick);
    }

    @Override
    public long networkVersion() {
        return context.storageVersion();
    }

    @Override
    public long networkKeyVersion(int keyId) {
        return context.keyVersion(keyId);
    }

    /**
     * Draws inputs into the job's CPU inventory. A draw changes what the CPU saves (held and owed);
     * {@code UnifiedJobs} marks the CPU dirty after the tick whenever either version moved, whether or
     * not anything is pushed, so the network and the CPU are always saved together.
     */
    @Override
    public boolean drawInputs(FlatPattern pattern, long executions) {
        return draws.draw(pattern.patternId(), executions, context);
    }

    @Override
    public List<ProviderBinding> providersFor(int patternId) {
        return bindings.of(patternId, context.grid());
    }

    @Override
    public boolean providerBusy(ProviderBinding binding) {
        return bindings.provider(binding).isBusy();
    }

    /**
     * What the binding's target takes now, or 0: a provider with items in its send list takes nothing
     * more (the send list never grows by fast pushes), and a cached lane found stale is rebuilt.
     */
    @Override
    public long queryFastCapacity(ProviderBinding binding, FlatPattern pattern, long maxBatch) {
        BindingEntry entry = bindings.entry(binding.providerId());
        if (entry.spiAdapter() != null) {
            return spiCapacity(entry, pattern, maxBatch);
        }
        com.syaru.ae2craftingoptimizer.runtime.FlatPattern flat = v2(pattern);
        if (entry.sink() == null || flat == null || entry.provider().isBusy()) {
            return 0;
        }
        if (!entry.fastStillValid()) {
            bindings.invalidate(pattern.patternId());
            return 0;
        }
        return entry.sink().probeMaxBatches(flat, maxBatch);
    }

    private long spiCapacity(BindingEntry entry, FlatPattern pattern, long maxBatch) {
        long limit = entry.provider().isBusy() ? 0
                : SpiBatches.limitOrStale(entry, PatternIds.details(pattern.patternId()), context.level(), maxBatch);
        if (limit < 0) {
            bindings.invalidate(pattern.patternId());
            return 0;
        }
        return limit;
    }

    /**
     * The probe bounds the batch by what the target takes. {@link InsertOutcome#REFUSED} is false;
     * {@link InsertOutcome#COMPLETE} and {@link InsertOutcome#PARTIAL_QUEUED} commit inputs once.
     */
    @Override
    public boolean pushFastBatch(ProviderBinding binding, FlatPattern pattern, long batchCount) {
        BindingEntry entry = bindings.entry(binding.providerId());
        if (entry.spiAdapter() != null) {
            return SpiBatches.push(entry, PatternIds.details(pattern.patternId()), context.level(), batchCount);
        }
        com.syaru.ae2craftingoptimizer.runtime.FlatPattern flat = v2(pattern);
        InsertOutcome outcome = flat == null ? InsertOutcome.REFUSED
                : bindings.sink(binding).insertBatches(flat, batchCount);
        if (outcome == InsertOutcome.PARTIAL_QUEUED && AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.BATCH_REMAINDERS, 1);
        }
        return outcome != InsertOutcome.REFUSED;
    }

    /**
     * The copies of a slow-lane {@code pattern} the job's inventory covers with one choice of inputs
     * ({@link InputResolver}: substitutes, fuzzy variants and container items as AE2 chooses them),
     * at most {@code max}; nothing is taken yet.
     */
    @Override
    public long slowInputsCover(FlatPattern pattern, long max) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        return details == null ? 0L : slow.cover(pattern.patternId(), details, context.level(), max);
    }

    @Override
    public boolean slowInputsReady(FlatPattern pattern) {
        return slowInputsCover(pattern, 1L) > 0L;
    }

    @Override
    public void releaseSlowInputs() {
        slow.forget();
    }

    @Override
    public boolean pushSlowSingle(ProviderBinding binding, FlatPattern pattern) {
        return pushSlowBatch(binding, pattern, 1L) == 1L;
    }

    /**
     * Pushes up to {@code max} copies of a slow-lane {@code pattern} into one provider ({@link SlowPush}),
     * at most what the step's choice of inputs covers and the network's energy pays for. The copies the
     * provider took then leave the job's inventory at once, their energy is drawn, and their outputs and
     * container items are awaited; a refusal or a remainder changes nothing.
     */
    @Override
    public long pushSlowBatch(ProviderBinding binding, FlatPattern pattern, long max) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        BindingEntry entry = bindings.entry(binding.providerId());
        if (entry.couldUpgrade()) {
            bindings.invalidate(pattern.patternId());
        }
        long copies = details == null || entry.provider().isBusy() ? 0L
                : affordable(slow.covering(pattern.patternId(), details, context.level(), max));
        long pushed = copies <= 0L ? 0L : push.push(entry.provider(), details, copies, context.tick());
        if (pushed > 0L) {
            booked(details, pushed);
        }
        return pushed;
    }

    private long affordable(long copies) {
        double power = slow.resolution().power();
        if (copies <= 0L || power <= 0) {
            return copies;
        }
        double available = context.grid().getEnergyService().extractAEPower(power * copies, Actionable.SIMULATE,
                PowerMultiplier.CONFIG);
        return Math.min(copies, (long) Math.floor((available + 0.01) / power));
    }

    private void booked(IPatternDetails details, long pushed) {
        double power = slow.resolution().power();
        slow.pushed(pushed);
        if (power > 0) {
            context.grid().getEnergyService().extractAEPower(power * pushed, Actionable.MODULATE,
                    PowerMultiplier.CONFIG);
        }
        for (GenericStack output : details.getOutputs()) {
            expect(output.what(), output.amount(), pushed);
        }
        for (Object2LongMap.Entry<AEKey> container : slow.resolution().containers()) {
            expect(container.getKey(), container.getLongValue(), pushed);
        }
    }

    private void expect(AEKey key, long perCopy, long copies) {
        int id = KeyIndex.GLOBAL.id(key);
        long amount = AmountMath.exactOrNegative(perCopy, copies);
        if (amount >= 0L) {
            job.expectOutputLong(id, amount, context.mask());
        } else {
            job.expectOutput(id, BigInteger.valueOf(perCopy).multiply(BigInteger.valueOf(copies)), context.mask());
        }
    }

    /** The slow lane checks and draws energy per push itself; the fast lane is bounded here. */
    @Override
    public long boundByEnergy(FlatPattern pattern, long maxBatch) {
        double power = power(pattern);
        if (power <= 0) {
            return maxBatch;
        }
        double available = context.grid().getEnergyService().extractAEPower(power * maxBatch, Actionable.SIMULATE,
                PowerMultiplier.CONFIG);
        return Math.min(maxBatch, (long) Math.floor((available + 0.01) / power));
    }

    @Override
    public void consumeEnergy(FlatPattern pattern, long executedCount) {
        double power = power(pattern);
        if (power > 0) {
            context.grid().getEnergyService().extractAEPower(power * executedCount, Actionable.MODULATE,
                    PowerMultiplier.CONFIG);
        }
    }

    private static double power(FlatPattern pattern) {
        com.syaru.ae2craftingoptimizer.runtime.FlatPattern flat = v2(pattern);
        return flat == null ? 0 : flat.power();
    }

    private static com.syaru.ae2craftingoptimizer.runtime.FlatPattern v2(FlatPattern pattern) {
        return com.syaru.ae2craftingoptimizer.runtime.FlatPattern.of(PatternIds.details(pattern.patternId()));
    }
}
