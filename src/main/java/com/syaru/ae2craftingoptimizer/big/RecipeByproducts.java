package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.KeyVariants;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * What a process gives besides its own key, per craft, to another node of the graph: a secondary output, or the
 * container a slot leaves ({@code getRemainingKey}, one per template; a catalyst leaves its own key; a worn tool counts in
 * its slot, {@link RecipeTemplates}). A gift to a node
 * the process itself needs below it (a catalyst, a bucket that goes round) has a seed ({@link RecipeSeeds}): what one
 * craft needs of that node, which the first craft cannot take from what later crafts give back.
 */
record RecipeByproducts(IntArrayList from, IntArrayList to, IntArrayList targets, LongArrayList amounts,
        ObjectArrayList<BigInteger> seeds, IntArrayList givers) {
    static RecipeByproducts empty() {
        return new RecipeByproducts(new IntArrayList(), new IntArrayList(), new IntArrayList(), new LongArrayList(),
                new ObjectArrayList<>(), new IntArrayList());
    }

    /** The byproducts of every process of {@code graph} (its own gifts not read), asked of {@code world}. */
    static RecipeByproducts of(PlanWorld world, RecipeGraph graph) {
        RecipeByproducts gifts = empty();
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            gifts.from.add(gifts.targets.size());
            gifts.outputs(graph.nodes(), graph.procs(), proc);
            gifts.containers(world, graph, proc);
            while (gifts.givers.size() < gifts.targets.size()) {
                gifts.givers.add(proc);
            }
            gifts.to.add(gifts.targets.size());
        }
        return gifts;
    }

    private void outputs(RecipeGraph.Nodes nodes, RecipeGraph.Procs procs, int proc) {
        AEKey own = nodes.key(procs.owner(proc));
        boolean exact = makes(procs.pattern(proc), own);
        for (GenericStack output : procs.pattern(proc).getOutputs()) {
            boolean counted = own.matches(output) || !exact && KeyVariants.rules().variant(own, output.what());
            int target = counted ? -1 : nodes.id(output.what());
            if (target >= 0 && output.amount() > 0) {
                add(target, output.amount());
            }
        }
    }

    private static boolean makes(IPatternDetails pattern, AEKey key) {
        for (GenericStack output : pattern.getOutputs()) {
            if (key.matches(output)) {
                return true;
            }
        }
        return false;
    }

    private void containers(PlanWorld world, RecipeGraph graph, int proc) {
        RecipeGraph.Edges edges = graph.edges();
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            AEKey left = world.remaining(edges.input(edge), edges.keys().get(edge));
            int target = left == null || edges.lasts(edge) > 1 ? -1 : graph.nodes().id(left);
            if (target >= 0) {
                add(target, edges.units(edge));
            }
        }
    }

    private void add(int target, long amount) {
        targets.add(target);
        amounts.add(amount);
        seeds.add(BigInteger.ZERO);
    }

    int from(int proc) {
        return from.getInt(proc);
    }

    int to(int proc) {
        return to.getInt(proc);
    }

    int target(int gift) {
        return targets.getInt(gift);
    }

    long amount(int gift) {
        return amounts.getLong(gift);
    }

    /** What one craft of the giving process needs of the gift's node below it (0 when it needs none). */
    BigInteger seed(int gift) {
        return seeds.get(gift);
    }

    /** The process that gives {@code gift}. */
    int giver(int gift) {
        return givers.getInt(gift);
    }
}
