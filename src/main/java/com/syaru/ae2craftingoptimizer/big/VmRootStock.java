package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import java.math.BigInteger;
import net.minecraft.world.level.Level;

/**
 * The network snapshot as a whole plan's VM passes read it: the stock of every node (none for the root,
 * which AE2's planner ignores) and of every output, and per edge whether a substitute is in stock,
 * looked up once per plan.
 */
final class VmRootStock implements VmStock {
    private static final byte UNKNOWN = 0;
    private static final byte CLEAN = 1;
    private static final byte ACTIVE = 2;

    private final CompiledDag dag;
    private final BigStock network;
    private final Level level;
    private final BigInteger[] have;
    private final BigInteger[] outputStock;
    private final byte[] alternates;

    VmRootStock(CompiledDag dag, BigStock network, Level level) {
        this.dag = dag;
        this.network = network;
        this.level = level;
        this.have = new BigInteger[dag.size()];
        for (int node = 0; node < have.length; node++) {
            have[node] = node == 0 ? BigInteger.ZERO : network.amount(dag.nodes().keys()[node]);
        }
        this.outputStock = new BigInteger[dag.outputs().keys().length];
        for (int entry = 0; entry < outputStock.length; entry++) {
            outputStock[entry] = network.amount(dag.outputs().keys()[entry]);
        }
        this.alternates = new byte[dag.edges().size()];
    }

    @Override
    public BigInteger available(int node) {
        return have[node];
    }

    /** The node's stock as a long, or -1 beyond a long. */
    long longAvailable(int node) {
        return Exact.wide(have[node]) ? -1 : have[node].longValue();
    }

    BigInteger outputStock(int entry) {
        return outputStock[entry];
    }

    long longOutputStock(int entry) {
        return Exact.wide(outputStock[entry]) ? Long.MAX_VALUE : outputStock[entry].longValue();
    }

    @Override
    public boolean alternate(int node, int edge, IPatternDetails.IInput input) {
        return edge < 0 ? network.alternate(dag.nodes().keys()[node], input, level) : alternate(edge);
    }

    boolean alternate(int edge) {
        if (alternates[edge] == UNKNOWN) {
            int node = dag.edges().target()[edge];
            boolean active = network.alternate(dag.nodes().keys()[node], dag.edges().input()[edge], level);
            alternates[edge] = active ? ACTIVE : CLEAN;
        }
        return alternates[edge] == ACTIVE;
    }

    BigStock network() {
        return network;
    }
}
