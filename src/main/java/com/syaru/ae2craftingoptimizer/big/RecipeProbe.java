package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * Whether crafts a careful pass considers leave something new missing below them ({@link RecipeChoice}). The probe
 * adds the crafts on overlays of the pass ({@link RecipeOverlayTable}, {@link RecipeLedger#overlay}) and follows only
 * what they change: each node they ask is visited with the demand the pass already holds for it plus theirs, and only
 * the difference goes on (the crafts that demand adds over the pass's own, given to the key's first pattern, and what
 * the leaves lack beyond what the pass's demand would lack). A probe costs the nodes its crafts reach, never a copy or
 * a walk of the pass, and it ends at the first leaf that lacks.
 */
final class RecipeProbe {
    private final RecipePass pass;
    private final RecipeOverlayTable table;
    private final RecipePass copy;
    private final BitSet queue = new BitSet();
    private int queued;

    RecipeProbe(RecipePass pass) {
        this.pass = pass;
        this.table = new RecipeOverlayTable(pass.table(), pass.run().graph().nodes());
        this.copy = new RecipePass(pass.run(), table, pass.ledger().overlay(), RecipePass.GREEDY);
    }

    /** Whether {@code crafts} crafts of {@code proc} toward {@code want} leave something new missing below it. */
    boolean lacks(int proc, BigInteger crafts, RecipeWant want) throws PlanCancelled {
        copy.apply(proc, crafts, want);
        int[] order = pass.run().graph().order();
        for (int at = next(-1); at >= 0 && !table.lacks(); at = next(at)) {
            visit(order[at]);
        }
        return table.lacks();
    }

    /** The first position after {@code after} the probe gave demand to (it only gives demand further down). */
    private int next(int after) {
        IntArrayList fresh = table.fresh();
        for (; queued < fresh.size(); queued++) {
            queue.set(pass.run().graph().position()[fresh.getInt(queued)]);
        }
        return queue.nextSetBit(after + 1);
    }

    /** Visits {@code node} with the pass's demand plus the probe's, and goes on with what the probe's part adds. */
    private void visit(int node) throws PlanCancelled {
        pass.run().step();
        BigInteger base = pass.table().get(RecipeTable.DEMAND, node);
        BigInteger before = pass.open(node, base);
        BigInteger need = base.add(table.get(RecipeTable.DEMAND, node));
        BigInteger pooled = table.fromPool(node, need);
        BigInteger stocked = copy.ledger().take(pass.run().graph().nodes().key(node), need.subtract(pooled));
        BigInteger rest = need.subtract(pooled).subtract(stocked);
        RecipeGraph graph = pass.run().graph();
        if (rest.compareTo(before) <= 0) {
            return;
        }
        if (graph.nodes().kind(node) == RecipeNodes.CRAFT && graph.usable(node) > 0) {
            craft(node, before, new RecipeWant(rest, stocked));
        } else {
            table.add(RecipeTable.LACK, node, rest.subtract(before));
        }
    }

    /**
     * The crafts {@code want} adds over the pass's own {@code before} open items, by the key's first pattern (or as a
     * planner policy splits what it adds): the whole demand's surplus goes to the key's pool, and only the added crafts
     * give and ask.
     */
    private void craft(int node, BigInteger before, RecipeWant want) {
        BigInteger open = RecipePolicies.distribute(copy, node, want.open(want.items().subtract(before)));
        if (open != null) {
            table.add(RecipeTable.LACK, node, open);
            return;
        }
        RecipeGraph graph = pass.run().graph();
        int proc = RecipeChoice.first(pass.run(), node);
        BigInteger had = before.signum() > 0 ? copy.crafts(proc, before) : BigInteger.ZERO;
        BigInteger crafts = copy.crafts(proc, want.items());
        BigInteger made = crafts.multiply(graph.procs().made(proc));
        table.add(RecipeTable.POOL, node, made.subtract(crafts.multiply(graph.net(proc)).min(want.items())));
        if (had.signum() == 0) {
            copy.seed(proc, node, want.held());
        }
        if (crafts.compareTo(had) > 0) {
            RecipeSupply.give(copy, proc, had, crafts);
            RecipeSupply.request(copy, proc, crafts.subtract(had));
        }
    }
}
