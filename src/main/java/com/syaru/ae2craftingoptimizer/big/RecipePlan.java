package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import java.math.BigInteger;

/**
 * A recipe pass as a {@link BigPlan}: what it took from the network, emitted and (in a simulation) lacked, the crafts
 * per pattern with every key after the keys its crafts take (the reverse of the visit order), the root's needs, and
 * the bytes of the crafting storage (8 per item and amount per byte, one per craft, 8 per requested key, a key counted
 * once however many paths ask it; saturated at the largest long as AE2's count). Long-safe when every amount and the
 * bytes fit a long.
 */
final class RecipePlan {
    private static final BigInteger EIGHT = BigInteger.valueOf(8);

    private RecipePlan() {
    }

    static BigPlan build(RecipePass pass, BigInteger amount, boolean simulate) {
        RecipeGraph graph = pass.run().graph();
        BigPlan.Items items = new BigPlan.Items(pass.ledger().used(), lacks(pass, true),
                simulate ? lacks(pass, false) : new BigCounter(), crafts(pass), rootNeeds(pass),
                pass.takes().slots(graph, pass.table()));
        BigInteger bytes = bytes(pass).exact();
        PlannerStats.PLANS.increment();
        long saturated = Exact.outside(bytes) ? Long.MAX_VALUE : bytes.longValue();
        return new BigPlan(graph.nodes().key(0), amount, bytes, saturated, flags(pass, items, bytes, simulate), items);
    }

    private static int flags(RecipePass pass, BigPlan.Items items, BigInteger bytes, boolean simulate) {
        boolean safe = !Exact.outside(bytes) && narrow(pass, items);
        return (simulate ? BigPlan.SIMULATION : 0) | (safe ? BigPlan.LONG_SAFE : 0)
                | (branched(pass) ? BigPlan.MULTIPLE_PATHS : 0);
    }

    /** What emitters emitted ({@code emitted}) or leaves lacked. */
    private static BigCounter lacks(RecipePass pass, boolean emitted) {
        BigCounter lacks = new BigCounter();
        RecipeGraph.Nodes nodes = pass.run().graph().nodes();
        for (int node = 0; node < nodes.size(); node++) {
            BigInteger lack = pass.table().get(RecipeTable.LACK, node);
            if (lack.signum() > 0 && (nodes.kind(node) == RecipeGraph.Nodes.EMIT) == emitted) {
                lacks.add(nodes.key(node), lack);
            }
        }
        return lacks;
    }

    private static Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> crafts(RecipePass pass) {
        Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> crafts = new Object2ObjectLinkedOpenHashMap<>();
        RecipeGraph graph = pass.run().graph();
        for (int position = graph.size() - 1; position >= 0; position--) {
            int node = graph.order()[position];
            for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
                BigInteger count = pass.table().get(RecipeTable.CRAFTS, proc);
                if (count.signum() > 0) {
                    crafts.merge(graph.procs().pattern(proc), count, BigInteger::add);
                }
            }
        }
        return crafts;
    }

    /** What the root's crafts take from the level below, in request units per slot key. */
    private static BigCounter rootNeeds(RecipePass pass) {
        BigCounter needs = new BigCounter();
        RecipeGraph graph = pass.run().graph();
        for (int proc = graph.nodes().procFrom().getInt(0); proc < graph.nodes().procTo().getInt(0); proc++) {
            BigInteger count = pass.table().get(RecipeTable.CRAFTS, proc);
            for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc) && count.signum() > 0; edge++) {
                needs.add(graph.nodes().key(graph.edges().target(edge)),
                        count.multiply(BigInteger.valueOf(graph.edges().units(edge))));
            }
        }
        return needs;
    }

    private static BigBytes bytes(RecipePass pass) {
        BigBytes bytes = new BigBytes();
        RecipeGraph.Nodes nodes = pass.run().graph().nodes();
        long requested = 0;
        for (int node = 0; node < nodes.size(); node++) {
            BigInteger demand = pass.table().get(RecipeTable.DEMAND, node);
            if (demand.signum() > 0) {
                bytes.addNumerator(nodes.key(node).getType().getAmountPerByte(), demand.multiply(EIGHT));
                requested++;
            }
        }
        bytes.addExactPlain(totalCrafts(pass).add(BigInteger.valueOf(requested).shiftLeft(3)));
        return bytes;
    }

    private static BigInteger totalCrafts(RecipePass pass) {
        BigInteger total = BigInteger.ZERO;
        for (int proc = 0; proc < pass.run().graph().procs().size(); proc++) {
            total = total.add(pass.table().get(RecipeTable.CRAFTS, proc));
        }
        return total;
    }

    /** Whether every amount of the plan and every demand of the pass fits a long. */
    private static boolean narrow(RecipePass pass, BigPlan.Items items) {
        boolean narrow = !items.used().wide() && !items.emitted().wide() && !items.missing().wide();
        for (BigInteger count : items.crafts().values()) {
            narrow &= !Exact.outside(count);
        }
        for (int node = 0; node < pass.run().graph().size(); node++) {
            narrow &= !Exact.outside(pass.table().get(RecipeTable.DEMAND, node));
        }
        return narrow;
    }

    /** Whether a requested key had two usable patterns or more (AE2's multiple paths). */
    private static boolean branched(RecipePass pass) {
        RecipeGraph graph = pass.run().graph();
        for (int node = 0; node < graph.size(); node++) {
            if (pass.table().get(RecipeTable.DEMAND, node).signum() > 0 && graph.usable(node) > 1) {
                return true;
            }
        }
        return false;
    }
}
