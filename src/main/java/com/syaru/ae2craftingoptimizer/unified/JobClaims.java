package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoCrafting;
import com.syaru.ae2craftingoptimizer.runtime.audit.FrontMixins;
import java.util.Set;

/**
 * Which standard crafts belong to an unknown mod's own way of running them, on a CPU logic such a mod hooks ({@link
 * FrontMixins#watched}): one with a pattern the providers of a mod serve that drives the push loop itself ({@link
 * FrontMixins#loopOwners}), whose pushes into its own machines ACO does not know. They stay on the logic, where that mod
 * runs them; every other craft is the v3 engine's, whatever kind of plan it came as. NeoECOAE's providers are known: ACO
 * hands them the batches its own loop would ({@link EcoCrafting}).
 */
final class JobClaims {
    private JobClaims() {
    }

    /** Why the craft with {@code patterns} stays on {@code logic}, or null. */
    static String reason(FrontLogic logic, IGrid grid, Iterable<IPatternDetails> patterns) {
        Set<String> owners = ShownJob.wanted(logic) ? FrontMixins.loopOwners(logic.getClass()) : Set.of();
        if (owners.isEmpty()) {
            return null;
        }
        for (IPatternDetails details : patterns) {
            String owner = server(grid, details, owners);
            if (owner != null) {
                return "a provider of a mod that runs its crafts itself (" + owner + ")";
            }
        }
        return null;
    }

    /** Every provider is asked for, so that AE2's round robin over them ends where it was. */
    private static String server(IGrid grid, IPatternDetails details, Set<String> owners) {
        String found = null;
        for (ICraftingProvider provider : Providers.AE2.of(grid, details)) {
            String name = provider.getClass().getName();
            found = owners.contains(FrontMixins.root(name)) && !EcoCrafting.knows(provider) ? name : found;
        }
        return found;
    }
}
