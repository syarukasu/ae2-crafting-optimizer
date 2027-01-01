package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.compat.machines.SingleCraftPower;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoCrafting;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.PassFold;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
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
 * choice covers in one call ({@link PushStep}). In both lanes a push's inputs leave the job's inventory
 * before the provider or target is called and what it was not handed comes back, as in AE2.
 */
public final class JobSink implements BatchSink {
    private final UnifiedJob job;
    private final SlowInputs slow;
    private final FastLane fast;
    private final JobDraws draws;
    private final SinkContext context = new SinkContext();
    private final PushStep push;

    public JobSink(UnifiedJob job, BigCountTable owed) {
        this(job, owed, Providers.AE2);
    }

    public JobSink(UnifiedJob job, BigCountTable owed, Providers providers) {
        this.job = job;
        this.slow = new SlowInputs(job.cpuInventory(), new TakeRules(job, new ReservedTakes(new JobNeeds(job))));
        this.push = new PushStep(slow);
        this.fast = new FastLane(new Bindings(providers), job);
        this.draws = new JobDraws(owed, job);
    }

    /** Prepares this sink for one tick of the job on {@code host}'s grid. */
    public void begin(JobPlace host, WaitingBitMask mask, long serverTick) {
        context.set(host, mask, serverTick);
        if (TearCards.ACTIVE) {
            fast.bindings().readCards(job, context.grid());
        }
    }

    /** The standard craft the job is, or null. */
    public void craft(SinkContext.Craft front) {
        context.front(front);
    }

    /** Whether another mod asked for the job's end in the middle of a push, and how: it then pushes nothing more. */
    public int asked() {
        return push.receipt().asked();
    }

    public void prepareTurns(boolean competing) {
        draws.planner().prepare(competing);
    }

    @Override
    public PassFold passFold() {
        return draws.planner().fold();
    }

    @Override
    public long firstBatch(int index, long available) {
        return draws.planner().firstBatch(index, available);
    }

    @Override
    public long leaveSeeds(int index, long available) {
        return draws.planner().leaveSeeds(index, available);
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
    public void joinCycle(TaskState task, List<ProviderBinding> providers) {
        fast.bindings().joinCycle(task, providers.size());
    }

    @Override
    public void leaveCycle(TaskState task, List<ProviderBinding> providers) {
        fast.bindings().leaveCycle(task, providers.size());
    }

    @Override
    public boolean providerBusy(ProviderBinding binding) {
        return stops() || fast.bindings().provider(binding).isBusy();
    }

    /** Whether the job pushes nothing more in this tick: its end was asked for, or a provider broke off. */
    private boolean stops() {
        return asked() != PushScope.NONE || context.halted();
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

    public long assembled() {
        return draws.planner().assembled();
    }

    @Override
    public boolean fastDemoted(ProviderBinding binding) {
        return fast.demoted(binding);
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
        if (details == null) {
            return 0L;
        }
        try (TearCards.Scope ignored = context.asking(details)) {
            return slow.cover(pattern.patternId(), details, context.level(), max);
        }
    }

    private long covering(FlatPattern pattern, IPatternDetails details, long max) {
        try (TearCards.Scope ignored = context.asking(details)) {
            return slow.covering(pattern.patternId(), details, context.level(), max);
        }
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

    /** Told by what the last push of the pattern found, where its inputs are always the same ({@link PushStep#stillFull}). */
    @Override
    public boolean stillFull(ProviderBinding binding, FlatPattern pattern) {
        IPatternDetails details = pattern.exactInputs() ? PatternIds.details(pattern.patternId()) : null;
        if (details == null || stops()) {
            return false;
        }
        BindingEntry entry = fast.bindings().entry(binding.providerId());
        boolean full = PushStep.stillFull(entry.provider(), details, context.tick(), entry.full());
        return full;
    }

    /**
     * Pushes up to {@code max} copies of a slow-lane {@code pattern} into one provider ({@link PushStep}),
     * at most what the step's choice of inputs covers and the network's energy pays for. As in AE2, their
     * inputs leave the job's inventory before the provider is called; the copies it took then draw their
     * energy and await their outputs and container items, and the copies it was not handed come back
     * ({@link SlowInputs#finish}). Should the provider throw, the copies it took before are booked all the same
     * ({@link #slowPushedSoFar}), and the copy in flight stays out as stranded inputs ({@link CpuTakes}).
     */
    @Override
    public long pushSlowBatch(ProviderBinding binding, FlatPattern pattern, long max) {
        push.receipt().reset();
        IPatternDetails details = PatternIds.details(pattern.patternId());
        BindingEntry entry = fast.bindings().entry(binding.providerId());
        if (entry.couldUpgrade()) {
            fast.bindings().invalidate(pattern.patternId());
        }
        context.starved(false);
        long limit = details == null || stops() || entry.provider().isBusy() ? 0L
                : covering(pattern, details, max);
        if (limit <= 0L) {
            return 0L;
        }
        double perCopy = slow.resolution().power() / SingleCraftPower.crafts(details);
        long copies = JobEnergy.affordable(energy(), perCopy, limit);
        context.starved(copies <= 0L);
        if (copies > 0L) {
            PushScope scope = PushScope.enter(job, pattern.patternId(), push.receipt());
            try {
                push.push(EcoCrafting.forJob(entry.provider(), context.craftId()), details, copies, context.tick());
            } finally {
                push.receipt().asked(PushScope.leave(scope));
                slow.finish(push.receipt());
                booked(details, push.receipt().taken(), perCopy);
            }
            if (push.receipt().taken() < copies) {
                push.full(entry.provider(), details, context.tick(), entry.full());
            }
        }
        return push.receipt().taken();
    }

    /** A batch NeoECOAE's providers take as one operation ({@link WholeBatch}). */
    @Override
    public long pushWhole(ProviderBinding binding, FlatPattern pattern, long most, long left) {
        IPatternDetails details = PatternIds.details(pattern.patternId());
        ICraftingProvider provider = fast.bindings().entry(binding.providerId()).provider();
        long covered = details == null || stops() || provider.isBusy() ? 0L
                : covering(pattern, details, most);
        return covered <= 0L ? 0L : new WholeBatch(job, slow, context).push(provider, details, covered, left);
    }

    @Override
    public long slowPushedSoFar() {
        return push.receipt().taken();
    }

    @Override
    public boolean refusedMore() {
        return push.refused() && slow.covers();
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
        int id = KeyIndex.GLOBAL.idOf(key);
        long amount = AmountMath.exactOrNegative(perCopy, copies);
        if (amount >= 0L) {
            job.expectOutputLong(id, amount, context.mask());
        } else {
            job.expectOutput(id, BigInteger.valueOf(perCopy).multiply(BigInteger.valueOf(copies)), context.mask());
        }
    }

    /** Whether the last push stopped for energy alone: the slow lane's provider free, inputs there; the fast lane's. */
    @Override
    public boolean starved(FlatPattern pattern, boolean fastLane) {
        return fastLane ? boundByEnergy(pattern, 1L) <= 0L : context.starved();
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

    /** A fast-lane pattern's power: a direct pattern's own, else per slot from its exact inputs. */
    private static double power(FlatPattern pattern) {
        if (pattern.direct()) {
            return pattern.power();
        }
        IPatternDetails details = PatternIds.details(pattern.patternId());
        return details == null || !pattern.exactInputs() ? 0 : JobEnergy.exactPower(details);
    }

    /** Where a v3 job finds the providers of a pattern on its CPU's grid. */
    @FunctionalInterface
    public interface Providers {
        /**
         * AE2's provider list of the grid's crafting service, in AE2's order; a crafting service that is a
         * {@code Providers} itself lists its own.
         */
        Providers AE2 = (grid, details) -> {
            Object service = grid.getCraftingService();
            if (service instanceof CraftingService crafting) {
                return crafting.getProviders(details);
            }
            return service instanceof Providers own ? own.of(grid, details) : List.of();
        };

        Iterable<ICraftingProvider> of(IGrid grid, IPatternDetails details);
    }
}
