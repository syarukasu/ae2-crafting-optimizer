package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.InsertOutcome;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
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
 * target ({@link SpiBatches}) or inserts them through v2's verified direct sinks, never into a provider whose send list still holds items and never more than its
 * target takes (the probe); the slow lane is AE2's own push: inputs extracted from the job's inventory
 * by AE2's helper, AE energy checked and drawn, {@code pushPattern}, then the outputs and container
 * items awaited, or the inputs put back.
 */
public final class JobSink implements BatchSink {
    private final UnifiedJob job;
    private final JobInventory inventory;
    private final Bindings bindings;
    private final JobDraws draws;
    private final SinkContext context = new SinkContext();

    public JobSink(UnifiedJob job, BigCountTable owed) {
        this(job, owed, Providers.AE2);
    }

    public JobSink(UnifiedJob job, BigCountTable owed, Providers providers) {
        this.job = job;
        this.inventory = new JobInventory(job.cpuInventory());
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
        return entry.provider().isBusy() ? 0
                : SpiBatches.limit(entry, PatternIds.details(pattern.patternId()), context.level(), maxBatch);
    }

    /**
     * The probe bounds the batch by what the target takes. {@link InsertOutcome#REFUSED} is false:
     * nothing inserted, nothing booked. {@link InsertOutcome#COMPLETE} and {@link
     * InsertOutcome#PARTIAL_QUEUED} (a remainder joined the send list on the sink's side) are true: the
     * inputs are committed exactly once.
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

    @Override
    public boolean slowInputsReady(FlatPattern pattern) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        return details != null && inventory.ready(details, context.level());
    }

    @Override
    public boolean pushSlowSingle(ProviderBinding binding, FlatPattern pattern) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        BindingEntry entry = bindings.entry(binding.providerId());
        if (entry.couldUpgrade()) {
            bindings.invalidate(pattern.patternId());
        }
        ICraftingProvider provider = entry.provider();
        if (details == null || provider.isBusy()) {
            return false;
        }
        KeyCounter outputs = new KeyCounter();
        KeyCounter containers = new KeyCounter();
        KeyCounter[] inputs = CraftingCpuHelper.extractPatternInputs(details, inventory, context.level(), outputs,
                containers);
        if (inputs == null) {
            return false;
        }
        if (!push(provider, details, inputs)) {
            CraftingCpuHelper.reinjectPatternInputs(inventory, inputs);
            return false;
        }
        expect(outputs);
        expect(containers);
        return true;
    }

    private boolean push(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs) {
        IEnergyService energy = context.grid().getEnergyService();
        double power = CraftingCpuHelper.calculatePatternPower(inputs);
        if (energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG) < power - 0.01
                || !provider.pushPattern(details, inputs)) {
            return false;
        }
        energy.extractAEPower(power, Actionable.MODULATE, PowerMultiplier.CONFIG);
        return true;
    }

    private void expect(KeyCounter expected) {
        WaitingBitMask mask = context.mask();
        for (Object2LongMap.Entry<AEKey> entry : expected) {
            job.expectOutput(KeyIndex.GLOBAL.id(entry.getKey()), BigInteger.valueOf(entry.getLongValue()), mask);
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
