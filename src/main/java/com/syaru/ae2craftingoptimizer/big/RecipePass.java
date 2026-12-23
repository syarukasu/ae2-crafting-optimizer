package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * One pass of the recipe VM over the graph in its visit order ({@link RecipeOrder}): each node's demand is whole when
 * it is visited (every path's requests of the key added up), and is met from the key's pool (the products crafts gave
 * it), then the network's stock, then what loops give back (only where the stock is short, as AE2 never counts on a
 * craft's later products: a loop the job may not close as planned is left out, {@link RecipeLoops}; a plan made again
 * counts the loops before the stock, {@link RecipeTrials}), then by crafting, or else lacks (missing for a leaf,
 * emitted for an emitter). The root's demand never comes from the stock (AE2 ignores the output's stock). A
 * process crafts what its node lacks over what one craft makes of the key net of what its slots take of it,
 * {@code ceil(rest / net)}; what the crafts make beyond the demand goes to the key's pool, and so does every other
 * product of a craft ({@link RecipeSupply}). A key with several patterns that can run gives all to the first, or, in a
 * pass with shares ({@link RecipeShares}), shares it between them as the shares say ({@link RecipeChoice}); a planner
 * policy that controls the key splits it as it says ({@link RecipePolicies}).
 */
final class RecipePass {
    /** The pass ends at the first thing that goes missing (an attempt whose plan is not kept then). */
    static final boolean QUICK = true;
    private final RecipeRun run;
    private final RecipeTable table;
    private final RecipeLedger ledger;
    private final RecipeShares shares;
    private final boolean quick;
    private final RecipeTakes takes = new RecipeTakes();

    /** A pass that shares keys' demand by {@code shares} (null: each key's first pattern). */
    RecipePass(RecipeRun run, RecipeLedger ledger, RecipeShares shares, boolean quick) {
        this.run = run;
        this.table = new RecipeDenseTable(run.graph());
        this.ledger = ledger;
        this.shares = shares;
        this.quick = quick;
    }

    /** Plans {@code amount} of the root; whether nothing went missing. */
    boolean plan(BigInteger amount) throws PlanCancelled {
        table.set(RecipeTable.DEMAND, 0, amount);
        int[] order = run.graph().order();
        for (int at = 0; at < order.length && !(quick && missing()); at++) {
            if (table.get(RecipeTable.DEMAND, order[at]).signum() > 0) {
                visit(order[at]);
            }
        }
        repay();
        return !missing();
    }

    /**
     * The order's own key that slots took from the stock: the job hands every craft of that key to the requester and
     * ends once the order is in, so the order's crafts make up for it only where they make at least that much more than
     * the order, and less than one more craft's worth (else the job ends before the craft that makes up for it). Else
     * the stock's key goes back and lacks, as in AE2's simulation, which reads none of the order's stock.
     */
    private void repay() {
        BigInteger taken = ledger.took(ledger.root());
        BigInteger surplus = table.get(RecipeTable.POOL, 0);
        if (taken.signum() > 0 && (taken.compareTo(surplus) > 0 || surplus.compareTo(smallestCraft()) >= 0)) {
            ledger.giveBack(ledger.root(), taken);
            table.add(RecipeTable.LACK, 0, taken);
        }
    }

    /** The least one crafted process of the root makes. */
    private BigInteger smallestCraft() {
        RecipeGraph graph = run.graph();
        BigInteger least = BigInteger.ZERO;
        for (int proc = graph.nodes().procFrom().getInt(0); proc < graph.nodes().procTo().getInt(0); proc++) {
            BigInteger made = graph.procs().made(proc);
            if (table.get(RecipeTable.CRAFTS, proc).signum() > 0 && (least.signum() == 0 || made.compareTo(least) < 0)) {
                least = made;
            }
        }
        return least;
    }

    private void visit(int node) throws PlanCancelled {
        run.step();
        BigInteger need = table.get(RecipeTable.DEMAND, node);
        BigInteger early = loops(node, need, BigInteger.ZERO, true);
        BigInteger pooled = table.take(node, need.subtract(early));
        BigInteger stocked = stock(node, need.subtract(early).subtract(pooled));
        BigInteger looped = early.add(loops(node, need, pooled.add(stocked), false));
        BigInteger rest = need.subtract(pooled).subtract(stocked).subtract(looped);
        if (rest.signum() == 0) {
            return;
        }
        if (run.graph().nodes().kind(node) == RecipeNodes.CRAFT && run.graph().usable(node) > 0) {
            craft(node, new RecipeWant(rest.add(takes.reclaim(node, need, ledger)), stocked));
        } else {
            table.add(RecipeTable.LACK, node, rest);
        }
    }

    /** What loops give back toward {@code need} beyond {@code met}, where the pass counts them {@code first} or not. */
    private BigInteger loops(int node, BigInteger need, BigInteger met, boolean first) {
        return run.trials().loopFirst() == first ? table.fromLoop(node, need, met) : BigInteger.ZERO;
    }

    /** Up to {@code max} of the node's key from the stock (none for the root). */
    private BigInteger stock(int node, BigInteger max) {
        return node == 0 ? BigInteger.ZERO : ledger.take(run.graph().nodes().key(node), max);
    }

    private void craft(int node, RecipeWant want) throws PlanCancelled {
        BigInteger open = RecipePolicies.distribute(this, node, want);
        if (open != null) {
            table.add(RecipeTable.LACK, node, open);
        } else if (shares == null || !run.chooses(node)) {
            allot(RecipeChoice.first(run, node), want);
        } else {
            RecipeChoice.split(this, node, want, shares);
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

    /** What its slots took ({@link RecipeTakes}), and the substitutes they took after their node's place. */
    RecipeTakes takes() {
        return takes;
    }
}
