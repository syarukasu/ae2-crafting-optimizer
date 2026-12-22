package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * One pass of the recipe VM over the graph in its visit order ({@link RecipeOrder}): each node's demand is whole when
 * it is visited (every path's requests of the key added up), and is met from the key's pool (the products crafts gave
 * it), then the network's stock, then by crafting, or else lacks (missing for a leaf, emitted for an emitter). A
 * process crafts what its node lacks over what one craft makes of the key net of what its slots take of it,
 * {@code ceil(rest / net)}; what the crafts make beyond the demand goes to the key's pool, and so does every other
 * product of a craft ({@link RecipeSupply}). A key with several usable patterns gives all to the first in a greedy
 * pass, while a careful pass gives each pattern in turn the most crafts it can make without anything going missing
 * ({@link RecipeChoice}); a planner policy that controls the key splits it as it says ({@link RecipePolicies}).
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
        BigInteger need = RecipeTable.get(table.demand(), node);
        BigInteger pooled = table.fromPool(node, need);
        BigInteger stocked = ledger.take(run.graph().nodes().key(node), need.subtract(pooled));
        BigInteger rest = need.subtract(pooled).subtract(stocked);
        if (rest.signum() == 0) {
            return;
        }
        if (run.graph().nodes().kind(node) == RecipeNodes.CRAFT && run.graph().usable(node) > 0) {
            craft(node, new RecipeWant(rest, stocked));
        } else {
            RecipeTable.add(table.lack(), node, rest);
        }
    }

    private void craft(int node, RecipeWant want) throws TooComplex {
        BigInteger open = RecipePolicies.distribute(this, node, want);
        if (open != null) {
            RecipeTable.add(table.lack(), node, open);
        } else if (mode == GREEDY || !run.chooses(node)) {
            allot(RecipeChoice.first(run, node), want);
        } else {
            RecipeChoice.split(this, node, want);
        }
    }

    /** Crafts {@code want}'s items by {@code proc}: as many crafts as cover them net. */
    void allot(int proc, RecipeWant want) {
        apply(proc, crafts(proc, want.items()), want);
    }

    /** The crafts of {@code proc} that cover {@code items} of its key net. */
    BigInteger crafts(int proc, BigInteger items) {
        return Exact.ceilDiv(items, BigInteger.valueOf(run.graph().net(proc)));
    }

    /**
     * {@code crafts} crafts of {@code proc} toward {@code want}: what they make beyond the items they deliver goes to the
     * key's pool, their other products are given, their slots requested, and the first craft's own key, where a slot
     * takes it back, comes from what the node holds, else the network's stock, else it lacks.
     */
    void apply(int proc, BigInteger crafts, RecipeWant want) {
        if (crafts.signum() <= 0) {
            return;
        }
        RecipeGraph graph = run.graph();
        int owner = graph.procs().owner(proc);
        BigInteger net = crafts.multiply(BigInteger.valueOf(graph.net(proc)));
        BigInteger made = crafts.multiply(BigInteger.valueOf(graph.procs().made(proc)));
        RecipeTable.add(table.crafts(), proc, crafts);
        RecipeTable.add(table.pool(), owner, made.subtract(net.min(want.items())));
        seed(proc, owner, want.held());
        RecipeSupply.give(this, proc, crafts);
        RecipeSupply.request(this, proc, crafts);
    }

    /** The first craft's take of its own key beyond what the node holds: from the network's stock, else it lacks. */
    private void seed(int proc, int owner, BigInteger held) {
        BigInteger self = BigInteger.valueOf(run.graph().selfUse(proc));
        BigInteger open = self.subtract(held);
        if (open.signum() > 0) {
            BigInteger lent = ledger.lend(run.graph().nodes().key(owner), open);
            RecipeTable.add(table.lack(), owner, open.subtract(lent));
            RecipeTable.add(table.pool(), owner, lent);
        }
    }

    /**
     * What a leaf would lack in total if {@code crafts} crafts of {@code proc} were added now toward {@code want} and the
     * nodes below it visited greedily: a probe on copies, this pass unchanged.
     */
    BigInteger probe(int proc, BigInteger crafts, RecipeWant want) throws TooComplex {
        run.fork();
        RecipePass copy = new RecipePass(run, table.fork(), ledger.fork(), GREEDY);
        copy.apply(proc, crafts, want);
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
