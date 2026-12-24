package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;

/**
 * The craft step of a node whose output a planner policy controls (contract 4): the policy names how much of the
 * demand each usable pattern makes ({@code distributeDemand}, reading the stock the pass has left), and each pattern
 * crafts its share as a key with that one pattern would. What the shares leave uncovered stays the node's own: it
 * lacks. Exact: shares are BigInteger output amounts, never rounded to a long.
 */
final class RecipePolicies {
    private RecipePolicies() {
    }

    /** What the policy's split leaves of {@code want}, or null when no policy controls the node's output. */
    static BigInteger distribute(RecipePass pass, int node, RecipePass.Want want) {
        PolicySessions policies = pass.run().policies();
        AEKey what = pass.run().graph().nodes().key(node);
        if (!policies.any() || !policies.controls(what)) {
            return null;
        }
        List<Integer> procs = usable(pass.run().graph(), node);
        AcoDistributionPlan plan = policies.distribution(what, want.items(), patterns(pass.run().graph(), procs),
                key -> key instanceof AEKey stock ? pass.ledger().left(stock) : BigInteger.ZERO);
        return plan == null ? null : shares(pass, procs, plan, want);
    }

    private static BigInteger shares(RecipePass pass, List<Integer> procs, AcoDistributionPlan plan,
            RecipePass.Want want) {
        BigInteger left = want.items();
        for (int i = 0; i < procs.size() && left.signum() > 0; i++) {
            int proc = procs.get(i);
            BigInteger share = plan.patternAllocations().get(pass.run().graph().procs().pattern(proc));
            if (share != null && share.signum() > 0) {
                BigInteger made = share.min(left);
                pass.allot(proc, want.open(made));
                left = left.subtract(made);
            }
        }
        return left;
    }

    private static List<Integer> usable(RecipeGraph graph, int node) {
        ObjectArrayList<Integer> procs = new ObjectArrayList<>();
        for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
            if (graph.procs().usable(proc)) {
                procs.add(proc);
            }
        }
        return procs;
    }

    private static List<Object> patterns(RecipeGraph graph, List<Integer> procs) {
        ObjectArrayList<Object> patterns = new ObjectArrayList<>(procs.size());
        for (int proc : procs) {
            patterns.add(graph.procs().pattern(proc));
        }
        return patterns;
    }
}
