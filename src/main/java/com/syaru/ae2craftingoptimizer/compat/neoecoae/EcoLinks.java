package com.syaru.ae2craftingoptimizer.compat.neoecoae;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import cn.dancingsnow.neoecoae.api.me.ECOFastPathFacade;
import cn.dancingsnow.neoecoae.api.me.provider.ECOJobAwareCraftingProvider;
import cn.dancingsnow.neoecoae.api.me.provider.ECOParallelCraftingProvider;
import cn.dancingsnow.neoecoae.api.me.provider.ECOParallelCraftingProviders;
import cn.dancingsnow.neoecoae.grid.crafting.execution.external.ECOExternalCpuJob;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** {@link EcoCrafting}'s calls into NeoECOAE, linked only where it is there. */
final class EcoLinks {
    private EcoLinks() {
    }

    static boolean batches(ICraftingProvider provider) {
        return ECOFastPathFacade.supportsNativeProvider(provider) || ECOParallelCraftingProviders.find(provider) != null;
    }

    static ICraftingProvider forJob(ICraftingProvider provider, UUID jobId) {
        return provider instanceof ECOJobAwareCraftingProvider aware ? new Told(aware, jobId) : provider;
    }

    /** As NeoECOAE's hook on the push loop prepares one: a batch of one craft is left to the provider's own push. */
    static EcoBatch prepare(ICraftingProvider provider, EcoCrafting.Copy copy, ListCraftingInventory held, long most,
            EcoCrafting.Place place) {
        ECOParallelCraftingProvider parallel = ECOParallelCraftingProviders.find(provider);
        ECOFastPathFacade.PreparedBatch batch = parallel != null
                ? ECOFastPathFacade.prepareParallel(parallel, copy.details(), copy.inputs(), copy.outputs(), copy.containers(),
                        held, most, copy.power(), place.energy(), place.level(), place.jobId())
                : ECOFastPathFacade.prepare(provider, copy.details(), copy.inputs(), copy.outputs(), copy.containers(),
                        held, most, copy.power(), place.energy(), place.level(), place.jobId());
        return batch == null || batch.craftCount() <= 1L ? null : new EcoBatch(batch);
    }

    static boolean paused(Object held) {
        return held instanceof ECOExternalCpuJob job && job.neoecoae$suspended();
    }

    static boolean pause(Object held) {
        if (held instanceof ECOExternalCpuJob job) {
            job.neoecoae$suspended(true);
            return true;
        }
        return false;
    }

    /** A provider that is told whose craft each push is. */
    private record Told(ECOJobAwareCraftingProvider provider, UUID jobId) implements ICraftingProvider {
        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return provider.getAvailablePatterns();
        }

        @Override
        public int getPatternPriority() {
            return provider.getPatternPriority();
        }

        @Override
        public Set<AEKey> getEmitableItems() {
            return provider.getEmitableItems();
        }

        @Override
        public boolean isBusy() {
            return provider.isBusy();
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            return provider.pushPattern(details, inputs, jobId);
        }
    }
}
