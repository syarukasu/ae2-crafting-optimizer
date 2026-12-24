package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvProviderProbe;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.compat.machines.SingleCraftPower;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderProbe;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;

/**
 * What a push of one of a job's patterns would meet now, asked step by step and with nothing taken or pushed. It reads a
 * copy of the job's stock made once: a chooser of inputs is the one watcher of the table it reads, so one over the job's
 * own table would take the place of the job's chooser, which then no longer hears what arrives. For diagnostics alone; no
 * push asks here. Server thread only.
 */
public final class JobProbe {
    /** {@link #lacking}: the inputs of one craft are there. */
    public static final int NOTHING = -1;
    private final JobPlace place;
    private final BigCountTable stock = new BigCountTable();
    private final SlowInputs inputs = new SlowInputs(stock);

    /** {@code owed}: what the job has yet to draw from the network, counted as far as the network has it. */
    public JobProbe(UnifiedJob job, BigCountTable owed, JobPlace place) {
        this.place = place;
        BigCountTable held = job.cpuInventory();
        held.forEachNonZero(id -> stock.setExact(id, held.getBig(id)));
        MEStorage network = place.aco$grid().getStorageService().getInventory();
        owed.forEachNonZero(id -> draw(network, id, owed.getLongClamped(id)));
    }

    private void draw(MEStorage network, int id, long amount) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        long there = key == null ? 0L : network.extract(key, amount, Actionable.SIMULATE, place.aco$src());
        if (there > 0L) {
            stock.addBig(id, BigInteger.valueOf(there));
        }
    }

    /**
     * The key one craft of {@code flat} lacks, or {@link #NOTHING}: the inputs are then chosen, for {@link #powered} and
     * {@link #ask}.
     */
    public int lacking(FlatPattern flat, IPatternDetails details) {
        try (TearCards.Scope ignored = TearCards.asking(place.aco$grid().getCraftingService(), details)) {
            if (inputs.cover(flat.patternId(), details, place.aco$level(), 1L) > 0L) {
                return NOTHING;
            }
        }
        for (int i = 0; i < flat.inputCount(); i++) {
            if (!stock.hasAtLeastLong(flat.inputKeyId(i), flat.inputPerExec(i))) {
                return flat.inputKeyId(i);
            }
        }
        return flat.inputKeyId(0);
    }

    /** Whether the network has the power for the craft whose inputs were chosen last. */
    public boolean powered(IPatternDetails details) {
        double power = inputs.resolution().power() / SingleCraftPower.crafts(details);
        return JobEnergy.affordable(place.aco$grid().getEnergyService(), power, 1L) > 0L;
    }

    /** The providers of {@code details} on the grid; read to the end, so that AE2's own cycle over them stays where it is. */
    public List<ICraftingProvider> providers(IPatternDetails details) {
        ObjectArrayList<ICraftingProvider> found = new ObjectArrayList<>();
        JobSink.Providers.AE2.of(place.aco$grid(), details).forEach(found::add);
        return found;
    }

    /** What {@code provider} says to the craft whose inputs were chosen last. */
    public ProviderProbe.Answer ask(ICraftingProvider provider, IPatternDetails details) {
        if (AddOns.registry().findBatchTarget(provider, details, null).isPresent()) {
            return adapter(provider, details);
        }
        if (provider instanceof AdvDirectionalPort port) {
            return AdvProviderProbe.ask(port, details, inputs.resolution().merged());
        }
        if (provider instanceof PatternProviderLogic logic) {
            return ProviderProbe.ask(logic, details, inputs.resolution().merged());
        }
        return provider.isBusy() ? ProviderProbe.Answer.BUSY : ProviderProbe.Answer.UNKNOWN;
    }

    private ProviderProbe.Answer adapter(ICraftingProvider provider, IPatternDetails details) {
        if (provider.isBusy()) {
            return ProviderProbe.Answer.BUSY;
        }
        long limit = SpiBatches.limit(new BindingEntry(provider, details), details, place.aco$level(), 1L);
        return limit > 0L ? ProviderProbe.Answer.TAKES : ProviderProbe.Answer.FULL;
    }
}
