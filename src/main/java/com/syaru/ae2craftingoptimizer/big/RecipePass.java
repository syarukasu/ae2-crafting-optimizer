package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * One pass of the recipe VM over the graph in its visit order ({@link RecipeOrder}): each node's demand is whole when
 * it is visited, and is met from the byproducts given to it, then the network's stock, then by emitting, crafting or
 * as missing. A key's requests share one pool (stock, byproducts and the surplus of its crafts), so a template that
 * does not divide a craft, or that differs per consumer, crafts what the pool lacks and no more. A key with several
 * usable patterns gives all to the first in a greedy pass (and in a simulation, as AE2's tree does), while a careful pass
 * gives each pattern in turn the most crafts it can make without anything going missing ({@link RecipeChoice}).
 */
final class RecipePass {
    static final int GREEDY = 0;
    static final int CAREFUL = 1;
    private final RecipeRun run;
    private final RecipeTable table;
    private final RecipeLedger ledger;
    private final int mode;

    RecipePass(RecipeRun run, RecipeLedger ledger, int mode) {
        this(run, RecipeTable.of(run.graph()), ledger, mode);
    }

    private RecipePass(RecipeRun run, RecipeTable table, RecipeLedger ledger, int mode) {
        this.run = run;
        this.table = table;
        this.ledger = ledger;
        this.mode = mode;
    }

    /** Plans {@code amount} of the root; whether nothing went missing. */
    boolean plan(BigInteger amount) throws TooComplex {
        table.demand()[0] = amount;
        visitFrom(0, null);
        return !missing();
    }

    /** Visits the nodes from position {@code first} on (only those in {@code within}, when given). */
    private void visitFrom(int first, BitSet within) throws TooComplex {
        int[] order = run.graph().order();
        for (int position = first; position < order.length; position++) {
            int node = order[position];
            if ((within == null || within.get(node)) && RecipeTable.get(table.demand(), node).signum() > 0) {
                visit(node);
            }
        }
    }

    private void visit(int node) throws TooComplex {
        run.step();
        RecipeNodes nodes = run.graph().nodes();
        BigInteger need = RecipeTable.get(table.demand(), node);
        need = need.subtract(table.useCredit(node, need));
        need = need.subtract(ledger.take(nodes.key(node), need));
        if (need.signum() == 0) {
            return;
        }
        int usable = run.graph().usable(node);
        if (nodes.kind(node) == RecipeNodes.CRAFT && usable > 0) {
            craft(node, need, usable);
        } else {
            RecipeTable.add(table.lack(), node, need);
        }
    }

    private void craft(int node, BigInteger need, int usable) throws TooComplex {
        if (usable == 1 || mode == GREEDY) {
            allot(RecipeChoice.first(run.graph(), node), need);
        } else {
            RecipeChoice.split(this, node, need);
        }
    }

    /** Crafts {@code items} of its key by {@code proc}: as many crafts as cover them. */
    void allot(int proc, BigInteger items) {
        BigInteger made = BigInteger.valueOf(run.graph().procs().made(proc));
        apply(proc, VmTable.ceilDiv(items, made));
    }

    /** {@code crafts} crafts of {@code proc}: their slots requested, their byproducts given. */
    void apply(int proc, BigInteger crafts) {
        if (crafts.signum() <= 0) {
            return;
        }
        RecipeProcs procs = run.graph().procs();
        RecipeTable.add(table.crafts(), proc, crafts);
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            request(edge, crafts);
        }
        RecipeByproducts gifts = run.graph().gifts();
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            give(proc, gift, crafts);
        }
    }

    private void request(int edge, BigInteger crafts) {
        RecipeEdges edges = run.graph().edges();
        int target = edges.target(edge);
        BigInteger units = crafts.multiply(BigInteger.valueOf(edges.units(edge)));
        units = ledger.substitutes(edges.input(edge), run.graph().nodes().key(target), units, edges.template(edge));
        BigInteger items = units.multiply(BigInteger.valueOf(edges.template(edge)));
        if (edges.forward(edge)) {
            RecipeTable.add(table.demand(), target, items);
        } else {
            BigInteger got = ledger.take(run.graph().nodes().key(target), items);
            RecipeTable.add(table.lack(), target, items.subtract(got));
        }
    }

    /**
     * A byproduct reaches only a node not visited yet; the gifts of one process to one node count as one (an output and
     * a container of the same key), and one that goes round gives only what its loop can take back.
     */
    private void give(int proc, int gift, BigInteger crafts) {
        RecipeGraph graph = run.graph();
        int target = graph.gifts().target(gift);
        if (graph.position()[target] <= graph.position()[graph.procs().owner(proc)] || !firstTo(proc, gift)) {
            return;
        }
        long amount = together(proc, gift);
        long seed = graph.gifts().seed(gift);
        BigInteger given = seed > 0 ? loop(proc, gift, crafts, amount) : crafts.multiply(BigInteger.valueOf(amount));
        RecipeTable.add(table.credit(), target, given);
        if (seed > 0) {
            RecipeTable.add(table.floor(), target, BigInteger.valueOf(seed));
        }
    }

    /** Whether no earlier gift of {@code proc} goes to the same node as {@code gift}. */
    private boolean firstTo(int proc, int gift) {
        RecipeByproducts gifts = run.graph().gifts();
        for (int other = gifts.from(proc); other < gift; other++) {
            if (gifts.target(other) == gifts.target(gift)) {
                return false;
            }
        }
        return true;
    }

    /** What every gift of {@code proc} to the node of {@code gift} gives per craft. */
    private long together(int proc, int gift) {
        RecipeByproducts gifts = run.graph().gifts();
        long total = 0;
        for (int other = gift; other < gifts.to(proc); other++) {
            total = gifts.target(other) == gifts.target(gift) ? Exact.add(total, gifts.amount(other)) : total;
        }
        return total < 0 ? Long.MAX_VALUE : total;
    }

    /**
     * What a gift that goes round may give: its node is needed below the process, one craft needing {@code seed} of it
     * and every craft at most that much, so the crafts run in turn need the seed, then each at most
     * {@code seed - amount} more than the one before gave back, from elsewhere; of what the crafts need in all
     * ({@link RecipeSeeds#need}) only the rest may come back, at most what the crafts after the first give of their
     * own need, and nothing for crafts beyond a long. The seed itself stays the node's floor: never met by byproducts.
     */
    private BigInteger loop(int proc, int gift, BigInteger crafts, long amount) {
        if (Guard.outside(crafts)) {
            return BigInteger.ZERO;
        }
        RecipeByproducts gifts = run.graph().gifts();
        long seed = gifts.seed(gift);
        BigInteger need = BigInteger.valueOf(run.seeds().need(proc, gifts.target(gift), crafts.longValue()));
        BigInteger outside = BigInteger.valueOf(seed).add(crafts.subtract(BigInteger.ONE)
                .multiply(BigInteger.valueOf(Math.max(seed - amount, 0L))));
        BigInteger back = crafts.subtract(BigInteger.ONE).multiply(BigInteger.valueOf(Math.min(seed, amount)));
        return need.subtract(outside).max(BigInteger.ZERO).min(back);
    }

    /**
     * What a leaf would lack in total if {@code crafts} crafts of {@code proc} were added now and the nodes below it
     * visited greedily: a probe on copies, this pass unchanged.
     */
    BigInteger probe(int proc, BigInteger crafts) throws TooComplex {
        RecipePass copy = new RecipePass(run, table.fork(), ledger.fork(), GREEDY);
        copy.apply(proc, crafts);
        int owner = run.graph().procs().owner(proc);
        copy.visitFrom(run.graph().position()[owner] + 1, run.below(proc));
        return copy.lacking();
    }

    /** What the leaves lack in total (emitters are not counted: they emit it). */
    BigInteger lacking() {
        BigInteger total = BigInteger.ZERO;
        RecipeNodes nodes = run.graph().nodes();
        for (int node = 0; node < nodes.size(); node++) {
            if (nodes.kind(node) != RecipeNodes.EMIT) {
                total = total.add(RecipeTable.get(table.lack(), node));
            }
        }
        return total;
    }

    boolean missing() {
        return lacking().signum() > 0;
    }

    RecipeRun run() {
        return run;
    }

    RecipeTable table() {
        return table;
    }

    RecipeLedger ledger() {
        return ledger;
    }
}
