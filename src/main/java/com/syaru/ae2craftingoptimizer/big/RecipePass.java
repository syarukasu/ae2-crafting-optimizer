package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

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
    /** A mode bit: the pass ends at the first thing that goes missing (an attempt whose plan is not kept then). */
    static final int QUICK = 2;
    private final RecipeRun run;
    private final RecipeTable table;
    private final RecipeLedger ledger;
    private final int mode;
    private final RecipeReclaims reclaims = new RecipeReclaims();

    RecipePass(RecipeRun run, RecipeLedger ledger, int mode) {
        this(run, new RecipeDenseTable(run.graph()), ledger, mode);
    }

    /** A pass on {@code table} and {@code ledger}: a probe's overlays ({@link RecipeProbe}). */
    RecipePass(RecipeRun run, RecipeTable table, RecipeLedger ledger, int mode) {
        this.run = run;
        this.table = table;
        this.ledger = ledger;
        this.mode = mode;
    }

    /**
     * Plans {@code amount} of the root; whether nothing went missing. A quick careful pass also ends where the bound
     * proves the nodes left cannot be met ({@link RecipeBound}), looked at after 1, 2, 4, ... visits.
     */
    boolean plan(BigInteger amount, RecipeBound bound) throws PlanCancelled {
        table.set(RecipeTable.DEMAND, 0, amount);
        int[] order = run.graph().order();
        Looks looks = new Looks((mode & QUICK) != 0 ? bound : null);
        for (int at = 0; at < order.length && !ended(); at++) {
            if (looks.rules(this, at)) {
                return false;
            }
            if (table.get(RecipeTable.DEMAND, order[at]).signum() > 0) {
                visit(order[at]);
            }
        }
        return !missing();
    }

    /** Whether a quick pass ends: something went missing. */
    private boolean ended() {
        return (mode & QUICK) != 0 && missing();
    }

    /** When a quick pass looks at the bound: after 1, 2, 4, ... visits. */
    private static final class Looks {
        private final RecipeBound bound;
        private int next = 1;

        Looks(RecipeBound bound) {
            this.bound = bound;
        }

        /** Whether the bound, looked at now, proves the nodes from {@code at} on cannot be met. */
        boolean rules(RecipePass pass, int at) {
            if (bound == null || at != next) {
                return false;
            }
            next <<= 1;
            return bound.rules(pass, at);
        }
    }

    private void visit(int node) throws PlanCancelled {
        run.step();
        BigInteger need = table.get(RecipeTable.DEMAND, node);
        BigInteger pooled = table.fromPool(node, need);
        BigInteger stocked = ledger.take(run.graph().nodes().key(node), need.subtract(pooled));
        BigInteger rest = need.subtract(pooled).subtract(stocked);
        if (rest.signum() == 0) {
            return;
        }
        if (run.graph().nodes().kind(node) == RecipeNodes.CRAFT && run.graph().usable(node) > 0) {
            craft(node, new RecipeWant(rest.add(reclaims.reclaim(node, need, ledger)), stocked));
        } else {
            table.add(RecipeTable.LACK, node, rest);
        }
    }

    private void craft(int node, RecipeWant want) throws PlanCancelled {
        BigInteger open = RecipePolicies.distribute(this, node, want);
        if (open != null) {
            table.add(RecipeTable.LACK, node, open);
        } else if ((mode & CAREFUL) == 0 || !run.chooses(node)) {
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
        return Exact.ceilDiv(items, run.graph().net(proc));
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
        BigInteger net = crafts.multiply(graph.net(proc));
        BigInteger made = crafts.multiply(graph.procs().made(proc));
        table.add(RecipeTable.CRAFTS, proc, crafts);
        table.add(RecipeTable.POOL, owner, made.subtract(net.min(want.items())));
        seed(proc, owner, want.held());
        RecipeSupply.give(this, proc, BigInteger.ZERO, crafts);
        RecipeSupply.request(this, proc, crafts);
    }

    /** The first craft's take of its own key beyond what the node holds: from the network's stock, else it lacks. */
    void seed(int proc, int owner, BigInteger held) {
        BigInteger open = run.graph().selfUse(proc).subtract(held);
        if (open.signum() > 0) {
            BigInteger lent = ledger.lend(run.graph().nodes().key(owner), open);
            table.add(RecipeTable.LACK, owner, open.subtract(lent));
            table.add(RecipeTable.POOL, owner, lent);
        }
    }

    /**
     * Whether {@code crafts} crafts of {@code proc} toward {@code want}, added now, leave something new missing below it,
     * by a probe ({@link RecipeProbe}), this pass unchanged; {@code witness}: first a path below that already runs short
     * ({@link RecipeWitness}), which ends the large probes that fail at once (a small one rarely has such a path).
     */
    boolean leavesShort(int proc, BigInteger crafts, RecipeWant want, boolean witness) throws PlanCancelled {
        return witness && new RecipeWitness(this).shortBelow(proc, crafts)
                || new RecipeProbe(this).lacks(proc, crafts, want);
    }

    /** What demand {@code base} of {@code node}, were it visited now, would leave open after its pool and the stock. */
    BigInteger open(int node, BigInteger base) {
        if (base.signum() == 0) {
            return BigInteger.ZERO;
        }
        BigInteger free = base.subtract(table.get(RecipeTable.FLOOR, node)).max(BigInteger.ZERO).min(base);
        BigInteger pooled = table.get(RecipeTable.POOL, node).min(free);
        BigInteger stocked = ledger.left(run.graph().nodes().key(node)).min(base.subtract(pooled));
        return base.subtract(pooled).subtract(stocked);
    }

    boolean missing() {
        return table.lacks();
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

    /** The substitutes its slots took after their node's place ({@link RecipeReclaims}). */
    RecipeReclaims reclaims() {
        return reclaims;
    }
}
