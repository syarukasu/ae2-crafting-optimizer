package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.exec.AssemblyTurns;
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
 * target or a verified direct sink, until the job gives it up ({@link FastLane}). The slow lane
 * chooses inputs in ACO as AE2 would ({@link InputResolver}) and hands a provider as many copies as that
 * choice covers in one call ({@link SlowPush}). In both lanes a push's inputs leave the job's inventory
 * before the provider or target is called and what it was not handed comes back, as in AE2.
 */
public final class JobSink implements BatchSink {
    private final UnifiedJob job;
    private final SlowInputs slow;
    private final FastLane fast;
    private final JobDraws draws;
    private final SinkContext context = new SinkContext();
    private final SlowPush push;

    public JobSink(UnifiedJob job, BigCountTable owed) {
        this(job, owed, Providers.AE2);
    }

    public JobSink(UnifiedJob job, BigCountTable owed, Providers providers) {
        this.job = job;
        this.slow = new SlowInputs(job.cpuInventory());
        this.push = new SlowPush(slow);
        this.fast = new FastLane(new Bindings(providers), job);
        this.draws = new JobDraws(owed, job);
    }

    /** Prepares this sink for one tick of the job on {@code host}'s grid. */
    public void begin(UnifiedHost host, WaitingBitMask mask, long serverTick) {
        context.set(host, mask, serverTick);
    }

    void prepareTurns(boolean competing) {
        context.prepareTurns(job, competing);
    }

    @Override
    public AssemblyTurns assemblyTurns() {
        return context.turns();
    }

    @Override
    public long firstBatch(int index, long available) {
        return draws.firstBatch(index, available);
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
        return fast.bindings().of(patternId, context.grid());
    }

    @Override
    public boolean providerBusy(ProviderBinding binding) {
        return fast.bindings().provider(binding).isBusy();
    }

    /** What the binding's target takes now ({@link FastLane#capacity}). */
    @Override
    public long queryFastCapacity(ProviderBinding binding, FlatPattern pattern, long maxBatch) {
        return fast.capacity(binding, pattern, context.level(), maxBatch);
    }

    /** One whole batch, as the probe bounded it ({@link FastLane#push}). */
    @Override
    public boolean pushFastBatch(ProviderBinding binding, FlatPattern pattern, long batchCount) {
        return fast.push(binding, pattern, context.level(), batchCount);
    }

    long assembled() {
        return context.turns() == null ? 0L : context.turns().accepted();
    }

    @Override
    public boolean fastDemoted() {
        return fast.demoted();
    }

    @Override
    public void bookingDrift(String reason) {
        fast.drift(reason);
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
     * at most what the step's choice of inputs covers and the network's energy pays for. As in AE2, their
     * inputs leave the job's inventory before the provider is called; the copies it took then draw their
     * energy and await their outputs and container items, and the copies it was not handed come back
     * ({@link SlowInputs#finish}). Should the provider throw, the copies it took before are booked all the same
     * ({@link #slowPushedSoFar}), and the copy in flight stays out as stranded inputs ({@link CpuTakes}).
     */
    @Override
    public long pushSlowBatch(ProviderBinding binding, FlatPattern pattern, long max) {
        push.clear();
        IPatternDetails details = PatternIds.details(pattern.patternId());
        BindingEntry entry = fast.bindings().entry(binding.providerId());
        if (entry.couldUpgrade()) {
            fast.bindings().invalidate(pattern.patternId());
        }
        long limit = details == null || entry.provider().isBusy() ? 0L
                : slow.covering(pattern.patternId(), details, context.level(), max);
        if (limit <= 0L) {
            return 0L;
        }
        double perCopy = slow.resolution().power();
        long copies = JobEnergy.affordable(energy(), perCopy, limit);
        if (copies > 0L) {
            try {
                push.push(entry.provider(), details, copies, context.tick());
            } finally {
                slow.finish(push);
                booked(details, push.taken(), perCopy);
            }
        }
        return push.taken();
    }

    @Override
    public long slowPushedSoFar() {
        return push.taken();
    }

    @Override
    public void inventoryShort() {
        Diag.count(Diag.Counter.BATCH_STOCK_ERRORS);
    }

    private void booked(IPatternDetails details, long pushed, double perCopy) {
        if (pushed <= 0L) {
            return;
        }
        JobEnergy.draw(energy(), perCopy, pushed);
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
        return JobEnergy.affordable(energy(), power(pattern), maxBatch);
    }

    @Override
    public boolean consumeEnergy(FlatPattern pattern, long executedCount) {
        return JobEnergy.draw(energy(), power(pattern), executedCount);
    }

    private IEnergyService energy() {
        return context.grid().getEnergyService();
    }

    /** A fast-lane pattern's power: v2's for a processing pattern, else per slot from its exact inputs. */
    private static double power(FlatPattern pattern) {
        com.syaru.ae2craftingoptimizer.runtime.FlatPattern flat = FastLane.v2(pattern);
        IPatternDetails details = PatternIds.details(pattern.patternId());
        if (flat != null || details == null || !pattern.exactInputs()) {
            return flat == null ? 0 : flat.power();
        }
        return JobEnergy.exactPower(details);
    }
}
