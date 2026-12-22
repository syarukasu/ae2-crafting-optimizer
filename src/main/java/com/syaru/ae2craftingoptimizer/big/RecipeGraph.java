package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;

/**
 * A compiled recipe graph: every key reachable from the root over every pattern ({@link RecipeDiscovery}), with its
 * processes (one per pattern), slots and products, and the order a pass visits the nodes in ({@link RecipeOrder}). It
 * holds whatever the patterns hold: keys with several patterns, cycles, byproducts, containers and catalysts,
 * substitutes, templates that do not divide a craft or that differ per consumer, emitters. The recipe VM
 * ({@link RecipeVm}) plans them all on whole-key pools. Immutable once compiled, so plans of the same key share it
 * ({@link RecipeCache}).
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

    /**
     * What one craft of {@code proc} may take of its own key in its slots (a seed that multiplies, a catalyst of its own
     * key, a slot whose craftable input is its own key): the first craft takes it from elsewhere, the later ones from
     * what the crafts before them made.
     */
    long selfUse(int proc) {
        int owner = procs.owner(proc);
        long use = 0;
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            if (edges.target(edge) == owner) {
                use = Exact.add(use, Exact.mul(edges.units(edge), edges.template(edge)));
            }
        }
        return use < 0 ? Long.MAX_VALUE : use;
    }

    /** What one craft of {@code proc} makes of its own key net of what its slots take of it. */
    long net(int proc) {
        return procs.made(proc) - selfUse(proc);
    }

    /** Excludes every process that makes none of its key net. */
    void excludeBarren() {
        for (int proc = 0; proc < procs.size(); proc++) {
            if (net(proc) <= 0) {
                procs.excluded().set(proc);
            }
        }
    }

    /** The keys whose families a plan of this graph reads from the network's stock: its nodes and every slot's inputs. */
    AEKey[] snapshot() {
        ObjectLinkedOpenHashSet<AEKey> keys = new ObjectLinkedOpenHashSet<>(nodes.keys());
        for (int edge = 0; edge < edges.size(); edge++) {
            for (GenericStack stack : edges.input(edge).getPossibleInputs()) {
                keys.add(stack.what());
            }
        }
        return keys.toArray(new AEKey[0]);
    }
}
