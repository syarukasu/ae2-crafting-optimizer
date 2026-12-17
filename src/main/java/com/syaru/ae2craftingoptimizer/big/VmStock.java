package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import java.math.BigInteger;

/** What a VM pass reads of the stock: the network snapshot for a whole plan, a simulation state for a subtree. */
interface VmStock {
    /** The amount of the node's key the stock step can take from now (0 for an ignored root). */
    BigInteger available(int node);

    /**
     * Whether the stock holds a key other than the node's own that {@code input} accepts (a substitute or
     * a fuzzy variant AE2's stock step would meet): such a request is left to the tree planner. {@code edge}
     * is the DAG edge of the slot, or -1 for the slot above a subtree's root.
     */
    boolean alternate(int node, int edge, IPatternDetails.IInput input);
}
