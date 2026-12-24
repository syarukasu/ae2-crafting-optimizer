package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.BitSet;

/**
 * What each key on a loop gets without the loop ({@link RecipeLoops}): what the pass took of it from the stock, what it
 * emits, and what its producers and the givers of its other byproducts make in as many crafts as what their slots on
 * the loop get so is enough for (the giver itself none), the slots' substitutes from the stock aside. The keys are
 * worked out deepest first, twice, so a key's producers see what the keys below them get.
 */
final class RecipeLoopSupply {
    private final RecipeGraph graph;
    private final RecipePass pass;
    private final int giver;
    private final BitSet loop;
    private final BigInteger[] got;

    RecipeLoopSupply(RecipePass pass, int giver, BitSet loop) {
        this.graph = pass.run().graph();
        this.pass = pass;
        this.giver = giver;
        this.loop = loop;
        this.got = new BigInteger[graph.size()];
        Arrays.fill(got, BigInteger.ZERO);
    }

    /** Per node, what it gets without the loop (zero off the loop). */
    BigInteger[] got() {
        for (int round = 0; round < 2; round++) {
            for (int at = graph.size() - 1; at >= 0; at--) {
                int node = graph.order()[at];
                if (loop.get(node)) {
                    got[node] = own(node);
                }
            }
        }
        return got;
    }

    private BigInteger own(int node) {
        RecipeTable table = pass.table();
        BigInteger total = pass.ledger().took(graph.nodes().key(node));
        if (graph.nodes().kind(node) == RecipeGraph.Nodes.EMIT) {
            total = total.add(table.get(RecipeTable.LACK, node));
        }
        for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
            total = total.add(possible(proc).multiply(graph.procs().made(proc)));
        }
        RecipeByproducts gifts = graph.gifts();
        for (int gift = 0; gift < gifts.targets().size(); gift++) {
            if (gifts.target(gift) == node && !RecipeLoops.loop(graph, gift)) {
                total = total.add(possible(gifts.giver(gift)).multiply(BigInteger.valueOf(gifts.amount(gift))));
            }
        }
        return total;
    }

    /**
     * The crafts of {@code proc} its slots on the loop can be fed for without the loop (none for the giver), its slots of
     * one key together.
     */
    private BigInteger possible(int proc) {
        BigInteger all = pass.table().get(RecipeTable.CRAFTS, proc);
        BigInteger crafts = proc == giver ? BigInteger.ZERO : all;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc) && crafts.signum() > 0; edge++) {
            int node = graph.edges().target(edge);
            BigInteger own = loop.get(node) ? pass.takes().own(graph, proc, node, all) : BigInteger.ZERO;
            if (own.signum() > 0) {
                crafts = crafts.min(got[node].multiply(all).divide(own));
            }
        }
        return crafts;
    }
}
