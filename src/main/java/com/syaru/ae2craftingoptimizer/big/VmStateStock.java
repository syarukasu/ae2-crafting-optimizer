package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.math.BigInteger;
import net.minecraft.world.level.Level;

/**
 * A simulation state as a subtree's VM pass reads it, through the same lookups AE2's stock step makes
 * (fuzzy templates of every possible input, a simulated extraction of the node's key): they touch the
 * caches of exactly the keys the tree would touch and change no amount.
 */
final class VmStateStock implements VmStock {
    private final BigSimState inv;
    private final DagNodes nodes;
    private final Level level;

    VmStateStock(BigSimState inv, DagNodes nodes, Level level) {
        this.inv = inv;
        this.nodes = nodes;
        this.level = level;
    }

    @Override
    public BigInteger available(int node) {
        return inv.extract(nodes.keys()[node], null, false);
    }

    @Override
    public boolean alternate(int node, int edge, IPatternDetails.IInput input) {
        AEKey own = nodes.keys()[node];
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey key : inv.findFuzzyTemplates(stack.what())) {
                if (!key.equals(own) && input.isValid(key, level)) {
                    return true;
                }
            }
        }
        return false;
    }
}
