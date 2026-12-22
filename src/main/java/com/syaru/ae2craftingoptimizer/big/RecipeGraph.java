package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;

/**
 * A compiled recipe graph: every key reachable from the root over every pattern ({@link RecipeDiscovery}), with its
 * processes, slots and byproducts, and the order a pass visits the nodes in ({@link RecipeOrder}). Unlike a
 * {@link CompiledDag} it holds keys with several patterns, cycles, slots whose template does not divide a craft or
 * that differ per consumer, byproducts the graph consumes and containers: the recipe VM ({@link RecipeVm}) plans
 * them all on whole-key pools.
 */
record RecipeGraph(RecipeNodes nodes, RecipeProcs procs, RecipeEdges edges, RecipeByproducts gifts, int[] order,
        int[] position) {
    /** The graph below {@code root} as {@code world} answers, or null when it is too large to compile. */
    static RecipeGraph compile(PlanWorld world, AEKey root) {
        RecipeDiscovery discovery = new RecipeDiscovery(world);
        return discovery.walk(root) ? discovery.graph() : null;
    }

    int size() {
        return nodes.size();
    }

    /** Whether a key of the graph has two usable processes or more (a pass then chooses between them). */
    boolean branches() {
        for (int node = 0; node < nodes.size(); node++) {
            if (usable(node) > 1) {
                return true;
            }
        }
        return false;
    }

    /** How many usable processes {@code node} has. */
    int usable(int node) {
        int count = 0;
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            count += procs.usable(proc) ? 1 : 0;
        }
        return count;
    }
}
