package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;

/**
 * The crafting storage of a plan as AE2's calculation counts it: 8 bytes per byte of storage of the output, of every
 * item a slot of a craft asks and of every container the crafts leave ({@code addStackBytes}), one per craft, and 8 per
 * node of the crafting tree ({@link RecipeTree}).
 */
final class RecipeBytes {
    private static final BigInteger EIGHT = BigInteger.valueOf(8);
    private final RecipePass pass;
    private final RecipeGraph graph;
    private final BigBytes bytes = new BigBytes();

    private RecipeBytes(RecipePass pass) {
        this.pass = pass;
        this.graph = pass.run().graph();
    }

    /** The bytes of the plan of {@code amount} by {@code pass}; {@code narrow} where its amounts fit a long. */
    static BigBytes of(RecipePass pass, BigInteger amount, boolean narrow) {
        RecipeBytes count = new RecipeBytes(pass);
        count.stack(count.graph.nodes().key(0), amount);
        for (int proc = 0; proc < count.graph.procs().size(); proc++) {
            BigInteger crafts = pass.table().get(RecipeTable.CRAFTS, proc);
            if (crafts.signum() > 0) {
                count.process(proc, crafts);
            }
        }
        BigInteger nodes = narrow ? RecipeTree.nodes(pass, amount) : null;
        count.bytes.addExactPlain(EIGHT.multiply(nodes == null ? count.keys() : nodes));
        return count.bytes;
    }

    private void stack(AEKey key, BigInteger amount) {
        bytes.addNumerator(key.getType().getAmountPerByte(), amount.multiply(EIGHT));
    }

    private void process(int proc, BigInteger crafts) {
        RecipeGraph.Edges edges = graph.edges();
        boolean leaves = leaves(proc);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            BigInteger units = crafts.multiply(BigInteger.valueOf(edges.units(edge)));
            stack(graph.nodes().key(edges.target(edge)), units.multiply(BigInteger.valueOf(edges.templates().items().getLong(edge))));
            if (leaves) {
                containers(edge, units);
            }
        }
        bytes.addExactPlain(crafts);
    }

    /** Whether AE2 counts what the slots of {@code proc} leave: where the first input of one of them leaves something. */
    private boolean leaves(int proc) {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            IPatternDetails.IInput input = graph.edges().input(edge);
            if (pass.ledger().remaining(input, input.getPossibleInputs()[0].what()) != null) {
                return true;
            }
        }
        return false;
    }

    private void containers(int edge, BigInteger units) {
        container(edge, graph.nodes().key(graph.edges().target(edge)), units.subtract(pass.takes().replaced(edge)));
        for (Map.Entry<AEKey, BigInteger> other : pass.takes().replacedBy(edge).entrySet()) {
            container(edge, other.getKey(), other.getValue());
        }
    }

    private void container(int edge, AEKey used, BigInteger units) {
        AEKey left = units.signum() > 0 ? pass.ledger().remaining(graph.edges().input(edge), used) : null;
        if (left != null) {
            stack(left, units);
        }
    }

    /** The keys the plan asks, each once. */
    private BigInteger keys() {
        int asked = 0;
        for (int node = 0; node < graph.size(); node++) {
            asked += pass.table().get(RecipeTable.DEMAND, node).signum() > 0 ? 1 : 0;
        }
        return BigInteger.valueOf(asked);
    }
}