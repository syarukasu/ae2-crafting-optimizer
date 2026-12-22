package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;

/**
 * The pattern step of a node whose output a planner policy controls (contract 4): the policy names
 * how much of the demand each pattern makes, and each pattern then crafts its share all at once, as a
 * single-pattern node does ({@link Branches#single}). What the shares leave uncovered, or a pattern
 * could not make, stays the node's remainder, missing or failing as AE2 would. Exact: shares are
 * BigInteger output amounts, never rounded to a long.
 */
final class Distributions {
    private Distributions() {
    }

    /** The demand left after the policy's split, or null when no policy controls the node's output. */
    static BigInteger craft(BigSimState inv, BigNode node, List<BigProcess> processes, BigInteger total)
            throws BranchFailure, TooComplex {
        AEKey what = node.what();
        AcoDistributionPlan plan = node.calc().policies().distribution(what, total, candidates(processes),
                key -> key instanceof AEKey stock ? inv.extract(stock, null, false) : BigInteger.ZERO);
        if (plan == null) {
            return null;
        }
        BigInteger left = total;
        for (int i = 0; i < processes.size() && left.signum() > 0; i++) {
            BigProcess process = processes.get(i);
            BigInteger share = plan.patternAllocations().get(process.details);
            if (share != null) {
                BigInteger want = share.min(left);
                left = left.subtract(want).add(Branches.single(inv, process, what, want));
            }
        }
        return left;
    }

    private static List<Object> candidates(List<BigProcess> processes) {
        ObjectArrayList<Object> candidates = new ObjectArrayList<>(processes.size());
        for (BigProcess process : processes) {
            candidates.add(process.details);
        }
        return candidates;
    }
}
