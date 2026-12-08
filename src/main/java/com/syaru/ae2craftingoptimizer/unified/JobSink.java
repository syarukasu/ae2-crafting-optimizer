package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * The v3 executor's {@link BatchSink} for one job on its CPU's grid. The fast lane inserts whole
 * batches through v2's verified direct sinks; the slow lane is AE2's own push: inputs extracted from
 * the job's inventory by AE2's helper, AE energy checked and drawn, {@code pushPattern}, then the
 * outputs and container items awaited, or the inputs put back.
 */
public final class JobSink implements BatchSink {
    private final UnifiedJob job;
    private final JobInventory inventory;
    private final Bindings bindings;
    private IGrid grid;
    private Level level;
    private WaitingBitMask mask;

    public JobSink(UnifiedJob job) {
        this(job, Providers.AE2);
    }

    public JobSink(UnifiedJob job, Providers providers) {
        this.job = job;
        this.inventory = new JobInventory(job.cpuInventory());
        this.bindings = new Bindings(providers);
    }

    /** Prepares this sink for one tick of the job on {@code grid}. */
    public void begin(IGrid currentGrid, Level currentLevel, WaitingBitMask waitingMask, long serverTick) {
        this.grid = currentGrid;
        this.level = currentLevel;
        this.mask = waitingMask;
        bindings.begin(serverTick);
    }

    @Override
    public List<ProviderBinding> providersFor(int patternId) {
        return bindings.of(patternId, grid);
    }

    @Override
    public long queryFastCapacity(ProviderBinding binding, FlatPattern pattern, long maxBatch) {
        DirectBatchSink sink = bindings.sink(binding);
        com.syaru.ae2craftingoptimizer.runtime.FlatPattern flat = v2(pattern);
        if (sink == null || flat == null || bindings.provider(binding).isBusy()) {
            return 0;
        }
        return sink.probeMaxBatches(flat, maxBatch);
    }

    /** A remainder the probe ruled out joins the provider's send list, as AE2 handles one: pushed. */
    @Override
    public boolean pushFastBatch(ProviderBinding binding, FlatPattern pattern, long batchCount) {
        bindings.sink(binding).insertBatches(v2(pattern), batchCount);
        return true;
    }

    @Override
    public boolean slowInputsReady(FlatPattern pattern) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        return details != null && inventory.ready(details, level);
    }

    @Override
    public boolean pushSlowSingle(ProviderBinding binding, FlatPattern pattern) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        ICraftingProvider provider = bindings.provider(binding);
        if (details == null || provider.isBusy()) {
            return false;
        }
        KeyCounter outputs = new KeyCounter();
        KeyCounter containers = new KeyCounter();
        KeyCounter[] inputs = CraftingCpuHelper.extractPatternInputs(details, inventory, level, outputs, containers);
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
        IEnergyService energy = grid.getEnergyService();
        double power = CraftingCpuHelper.calculatePatternPower(inputs);
        if (energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG) < power - 0.01
                || !provider.pushPattern(details, inputs)) {
            return false;
        }
        energy.extractAEPower(power, Actionable.MODULATE, PowerMultiplier.CONFIG);
        return true;
    }

    private void expect(KeyCounter expected) {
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
        double available = grid.getEnergyService().extractAEPower(power * maxBatch, Actionable.SIMULATE,
                PowerMultiplier.CONFIG);
        return Math.min(maxBatch, (long) Math.floor((available + 0.01) / power));
    }

    @Override
    public void consumeEnergy(FlatPattern pattern, long executedCount) {
        double power = power(pattern);
        if (power > 0) {
            grid.getEnergyService().extractAEPower(power * executedCount, Actionable.MODULATE,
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
