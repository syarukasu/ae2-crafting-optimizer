package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * What crafts of a process need of the nodes below them, at most ({@link #need}): each key below asked of every
 * usable process of it as if that one made all of it (whichever a pass chooses), and of every process below that
 * gives it as a byproduct as if that one gave all of it, no stock counted, in exact amounts. The seed of a byproduct
 * ({@link RecipeByproducts}) is what one craft of the giving process needs of the gift's node so, 0 when no choice
 * below needs it: a pass gives a gift that goes round only what the loop can take back ({@link RecipeSupply}), so a
 * catalyst, or a container that goes round, is in stock or crafted before the crafts that give it back, whichever
 * patterns a pass picks below. A walk follows only the nodes the crafts reach, in the visit order, up to the node asked
 * about (no node after it adds to its need), and the last walk is kept, so asking again for the same crafts costs
 * nothing.
 */
final class RecipeSeeds {
    private final RecipeGraph graph;
    private final BigInteger[] need;
    private final IntArrayList[] givers;
    private final BitSet reached = new BitSet();
    private final IntArrayList touched = new IntArrayList();
    private Walk walk = new Walk(-1, BigInteger.ZERO);

    RecipeSeeds(RecipeGraph graph) {
        this.graph = graph;
        this.need = new BigInteger[graph.size()];
        this.givers = givers(graph);
    }

    /** The gifts that reach each node. */
    private static IntArrayList[] givers(RecipeGraph graph) {
        IntArrayList[] givers = new IntArrayList[graph.size()];
        RecipeByproducts gifts = graph.gifts();
        for (int gift = 0; gift < gifts.targets().size(); gift++) {
            int target = gifts.target(gift);
            if (givers[target] == null) {
                givers[target] = new IntArrayList();
            }
            givers[target].add(gift);
        }
        return givers;
    }

    /** Sets the seed of every gift of {@code graph}: one walk per giving process. */
    static void fill(RecipeGraph graph) {
        RecipeSeeds seeds = new RecipeSeeds(graph);
        RecipeByproducts gifts = graph.gifts();
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
                gifts.seeds().set(gift, seeds.need(proc, gifts.target(gift), BigInteger.ONE));
            }
        }
    }

    /** Whether a craft gives {@code node} a product (its pool may grow from crafts). */
    boolean gifted(int node) {
        return givers[node] != null;
    }

    /** What {@code crafts} crafts of {@code proc} need of {@code target} below them. */
    BigInteger need(int proc, int target, BigInteger crafts) {
        if (proc != walk.proc() || !crafts.equals(walk.crafts())) {
            restart(proc, crafts);
        }
        int last = graph.position()[target];
        for (int at = reached.nextSetBit(0); at >= 0 && at <= last; at = reached.nextSetBit(at)) {
            reached.clear(at);
            expand(graph.order()[at]);
        }
        return RecipeTable.get(need, target);
    }

    /** Starts a walk of {@code crafts} crafts of {@code proc}, the last walk's needs cleared. */
    private void restart(int proc, BigInteger crafts) {
        for (int i = 0; i < touched.size(); i++) {
            need[touched.getInt(i)] = null;
        }
        touched.clear();
        reached.clear();
        walk = new Walk(proc, crafts);
        request(proc, crafts);
    }

    /**
     * Requests what each usable process of {@code node} would take to make all of its need alone, and what each process
     * below that gives {@code node} as a byproduct would take to give it all.
     */
    private void expand(int node) {
        given(node);
        if (graph.nodes().kind(node) != RecipeGraph.Nodes.CRAFT) {
            return;
        }
        RecipeGraph.Nodes nodes = graph.nodes();
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            if (graph.procs().usable(proc)) {
                request(proc, Exact.ceilDiv(need[node], graph.net(proc)));
            }
        }
    }

    private void given(int node) {
        IntArrayList gifts = givers[node];
        for (int i = 0; gifts != null && i < gifts.size(); i++) {
            int giver = graph.gifts().giver(gifts.getInt(i));
            long amount = graph.gifts().amount(gifts.getInt(i));
            if (below(giver) && amount > 0) {
                request(giver, Exact.ceilDiv(need[node], BigInteger.valueOf(amount)));
            }
        }
    }

    /** Whether {@code giver} is another process than the walk's, below it. */
    private boolean below(int giver) {
        RecipeGraph.Procs procs = graph.procs();
        return giver != walk.proc() && graph.position()[procs.owner(giver)] > graph.position()[procs.owner(walk.proc())];
    }

    private void request(int proc, BigInteger crafts) {
        RecipeGraph.Edges edges = graph.edges();
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (edges.forward(edge)) {
                BigInteger items = crafts.multiply(BigInteger.valueOf(edges.units(edge)))
                        .multiply(BigInteger.valueOf(edges.template(edge)));
                add(edges.target(edge), items);
            }
        }
    }

    private void add(int node, BigInteger items) {
        if (items.signum() > 0) {
            if (need[node] == null) {
                reached.set(graph.position()[node]);
                touched.add(node);
            }
            RecipeTable.add(need, node, items);
        }
    }

    /** The crafts the needs are walked for. */
    private record Walk(int proc, BigInteger crafts) {
    }
}
