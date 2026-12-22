package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * What a node asks of its crafts when it is visited: the items its pool and the network's stock left open, and what
 * it took from the network's stock ({@code held}), which seeds the first craft of a process that takes its own key back
 * (its pool may come from crafts that need that very seed, so it seeds nothing).
 */
record RecipeWant(BigInteger items, BigInteger held) {
    /** The same holding with {@code open} items left. */
    RecipeWant open(BigInteger open) {
        return new RecipeWant(open, held);
    }
}
