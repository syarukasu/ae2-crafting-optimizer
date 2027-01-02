package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.api.KeyVariants;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.List;

/**
 * Walks the keys reachable from a root over every pattern of every key (depth first, in slot order, iteratively), each
 * key registered once with all its processes and their slots. A slot that reaches a key still on the walk (grey) closes
 * a cycle: it is a back slot ({@link RecipeGraph.Edges}). However many keys and slots the patterns reach, the walk
 * takes them all; it checks its order's cancel at each key.
 */
final class RecipeDiscovery {
    private static final int GRAY = 1;
    private static final int BLACK = 2;
    private final PlanWorld world;
    private final RecipeGraph.Nodes nodes = RecipeGraph.Nodes.empty();
    private final RecipeGraph.Procs procs = RecipeGraph.Procs.empty();
    private final RecipeGraph.Edges edges = RecipeGraph.Edges.empty();
    private final IntArrayList colours = new IntArrayList();
    private final IntArrayList postorder = new IntArrayList();

    RecipeDiscovery(PlanWorld world) {
        this.world = world;
    }

    /** Walks the graph below {@code root}. */
    void walk(AEKey root) throws PlanCancelled {
        IntArrayList stack = new IntArrayList();
        IntArrayList cursor = new IntArrayList();
        push(stack, cursor, register(root));
        while (!stack.isEmpty()) {
            step(stack, cursor);
        }
    }

    /** The next slot of the node on top, or the node finished. */
    private void step(IntArrayList stack, IntArrayList cursor) throws PlanCancelled {
        int node = stack.topInt();
        int edge = cursor.popInt();
        if (edge >= edgeEnd(node)) {
            stack.popInt();
            colours.set(node, BLACK);
            postorder.add(node);
            return;
        }
        cursor.push(edge + 1);
        follow(stack, cursor, edge);
    }

    private void push(IntArrayList stack, IntArrayList cursor, int node) {
        stack.push(node);
        cursor.push(edgeStart(node));
    }

    private void follow(IntArrayList stack, IntArrayList cursor, int edge) throws PlanCancelled {
        AEKey key = edges.keys().get(edge);
        int id = nodes.id(key);
        if (id < 0) {
            PlanCancelled.check();
            id = register(key);
            edges.targets().set(edge, id);
            push(stack, cursor, id);
            return;
        }
        edges.targets().set(edge, id);
        if (colours.getInt(id) == GRAY) {
            edges.back().set(edge);
        }
    }

    private int edgeStart(int node) {
        int first = nodes.procFrom().getInt(node);
        return first < nodes.procTo().getInt(node) ? procs.from(first) : 0;
    }

    private int edgeEnd(int node) {
        int last = nodes.procTo().getInt(node) - 1;
        return last >= nodes.procFrom().getInt(node) ? procs.to(last) : 0;
    }

    /** Registers {@code key} with its processes and slots. */
    private int register(AEKey key) {
        boolean emits = world.emits(key);
        List<IPatternDetails> patterns = emits ? List.of() : world.patterns(key);
        int id = nodes.add(key, kind(emits, patterns));
        colours.add(GRAY);
        nodes.procFrom().set(id, procs.size());
        for (IPatternDetails pattern : patterns) {
            addProcess(id, key, pattern);
        }
        nodes.procTo().set(id, procs.size());
        return id;
    }

    private static int kind(boolean emits, List<IPatternDetails> patterns) {
        if (emits) {
            return RecipeGraph.Nodes.EMIT;
        }
        return patterns.isEmpty() ? RecipeGraph.Nodes.LEAF : RecipeGraph.Nodes.CRAFT;
    }

    private void addProcess(int node, AEKey key, IPatternDetails pattern) {
        int proc = procs.size();
        procs.patterns().add(pattern);
        procs.owners().add(node);
        procs.edgeFrom().add(edges.size());
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            addEdge(key, input);
        }
        procs.edgeTo().add(edges.size());
        BigInteger made = made(pattern, key);
        procs.yields().add(new RecipeGraph.Procs.Yield(made, null));
        if (made.signum() <= 0) {
            procs.excluded().set(proc);
        }
    }

    private void addEdge(AEKey made, IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        if (possible.length > 0 && possible[0].amount() > 0 && input.getMultiplier() > 0) {
            AEKey key = crafted(input, possible);
            boolean tool = possible[0].amount() == 1 && !key.equals(made);
            long lasts = tool ? world.uses(input, key) : 1;
            edges.add(key, input, possible[0].amount(), lasts > 1 && kept(world.remaining(input, key), made) ? lasts : 1);
        }
    }

    /**
     * Whether the job keeps a tool worn to {@code worn} for the next craft: not where it is the process's own key or the
     * root's, which the job counts as the craft's product (the root's goes to the requester).
     */
    private boolean kept(AEKey worn, AEKey made) {
        return !worn.equals(made) && !worn.equals(nodes.key(0));
    }
    /** {@code findCraftedStack}: the primary input, or a fuzzy craftable substitute when nothing makes or emits it. */
    private AEKey crafted(IPatternDetails.IInput input, GenericStack[] possible) {
        AEKey primary = possible[0].what();
        if (world.emits(primary) || !world.patterns(primary).isEmpty()) {
            return primary;
        }
        for (GenericStack stack : possible) {
            AEKey fuzzy = stack.amount() == possible[0].amount() ? world.fuzzyCraftable(stack.what(), input) : null;
            if (fuzzy != null) {
                return fuzzy;
            }
        }
        return primary;
    }

    /**
     * What one craft makes of {@code key}; of a pattern the service lists for it that makes none, what it makes of its
     * variants, which a tear card in its provider lets stand for the key ({@link KeyVariants}).
     */
    private static BigInteger made(IPatternDetails pattern, AEKey key) {
        BigInteger total = BigInteger.ZERO;
        BigInteger variants = BigInteger.ZERO;
        for (GenericStack output : pattern.getOutputs()) {
            BigInteger amount = BigInteger.valueOf(output.amount());
            total = key.matches(output) ? total.add(amount) : total;
            variants = KeyVariants.rules().variant(key, output.what()) ? variants.add(amount) : variants;
        }
        return total.signum() > 0 ? total : variants;
    }

    /** The graph walked, ordered ({@link RecipeOrder}), with its byproducts; processes that make none of their key net excluded. */
    RecipeGraph graph() {
        RecipeGraph walked = new RecipeGraph(nodes, procs, edges, RecipeByproducts.empty(), null, null);
        RecipeByproducts gifts = RecipeByproducts.of(world, walked);
        int[] order = RecipeOrder.of(new RecipeGraph(nodes, procs, edges, gifts, null, null), postorder);
        RecipeGraph graph = new RecipeGraph(nodes, procs, edges, gifts, order, RecipeOrder.positions(order));
        graph.excludeBarren();
        RecipeSeeds.fill(graph);
        return graph;
    }
}
