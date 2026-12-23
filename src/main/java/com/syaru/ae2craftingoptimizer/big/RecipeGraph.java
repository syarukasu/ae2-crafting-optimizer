package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.math.BigInteger;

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
    /** The graph below {@code root} as {@code world} answers, however large; cancelled with its order. */
    static RecipeGraph compile(PlanWorld world, AEKey root) throws PlanCancelled {
        RecipeDiscovery discovery = new RecipeDiscovery(world);
        discovery.walk(root);
        return discovery.graph();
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
    BigInteger selfUse(int proc) {
        return procs.made(proc).subtract(net(proc));
    }

    /**
     * What one craft of {@code proc} takes back of its own key. The root's crafts take none: every product of the
     * order's own key leaves the job for the requester (AE2's final output), so a slot of a root pattern that takes it
     * meets it from substitutes in stock or lacks, never from the crafts themselves.
     */
    private BigInteger taken(int proc) {
        int owner = procs.owner(proc);
        BigInteger use = BigInteger.ZERO;
        if (owner == 0) {
            return use;
        }
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            if (edges.target(edge) == owner) {
                use = use.add(BigInteger.valueOf(edges.units(edge)).multiply(BigInteger.valueOf(edges.template(edge))));
            }
        }
        return use;
    }

    /** What one craft of {@code proc} makes of its own key net of what its slots take of it. */
    BigInteger net(int proc) {
        return procs.net(proc);
    }

    /** Keeps every process's net make, and excludes every process that makes none of its key net. */
    void excludeBarren() {
        for (int proc = 0; proc < procs.size(); proc++) {
            BigInteger net = procs.made(proc).subtract(taken(proc));
            procs.yields().set(proc, new RecipeProcs.Yield(procs.made(proc), net));
            if (net.signum() <= 0) {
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
