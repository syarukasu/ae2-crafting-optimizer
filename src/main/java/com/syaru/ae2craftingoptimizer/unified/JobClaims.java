package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.CraftingPlan;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.runtime.FrontMixins;
import java.util.Set;

/**
 * Which standard crafts belong to another mod's own way of running them, on a CPU logic such a mod hooks ({@link
 * FrontMixins#watched}): one submitted with a plan of the mod's own kind (it carries what only that mod's hooks read, as
 * a craft forced to start with items missing) and one with a pattern the providers of a mod serve that drives the push
 * loop itself ({@link FrontMixins#loopOwners}; it batches into its own machines). So does one a provider with an NBT
 * tear card serves ({@link TearCards}). They stay on the logic, where that mod
 * runs them; every other craft is the v3 engine's.
 */
final class JobClaims {
    private JobClaims() {
    }

    /** Why the craft of {@code plan} (null where it is not known) with {@code patterns} stays on {@code logic}, or null. */
    static String reason(FrontLogic logic, IGrid grid, ICraftingPlan plan, Iterable<IPatternDetails> patterns) {
        if (!ShownJob.wanted(logic)) {
            return null;
        }
        if (plan != null && !(plan instanceof CraftingPlan)) {
            return "a plan of another mod's own kind (" + plan.getClass().getName() + ")";
        }
        return served(grid, patterns, FrontMixins.loopOwners(logic.getClass()));
    }

    private static String served(IGrid grid, Iterable<IPatternDetails> patterns, Set<String> owners) {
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
            found = owners.contains(FrontMixins.root(name)) || TearCards.holds(provider) ? name : found;
        }
        return found;
    }
}
