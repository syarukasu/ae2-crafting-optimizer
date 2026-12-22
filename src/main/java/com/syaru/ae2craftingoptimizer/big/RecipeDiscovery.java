package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.List;

/**
 * Walks the keys reachable from a root over every pattern of every key (depth first, in slot order, iteratively), each
 * key registered once with all its processes and their slots. A slot that reaches a key still on the walk (grey) closes
 * a cycle: it is a back slot ({@link RecipeEdges}). Returns false past {@link #MAX_NODES} keys or {@link #MAX_EDGES}
 * slots.
 */
final class RecipeDiscovery {
    /** Keys a recipe graph holds at most. */
    static final int MAX_NODES = 65_536;
    /** Slots a recipe graph holds at most. */
    static final int MAX_EDGES = 262_144;
    private static final int GRAY = 1;
    private static final int BLACK = 2;
    private final PlanWorld world;
    private final RecipeNodes nodes = RecipeNodes.empty();
    private final RecipeProcs procs = RecipeProcs.empty();
    private final RecipeEdges edges = RecipeEdges.empty();
    private final IntArrayList colours = new IntArrayList();
    private final IntArrayList postorder = new IntArrayList();

    RecipeDiscovery(PlanWorld world) {
        this.world = world;
    }

    /** Walks the graph below {@code root}; false when it is too large. */
    boolean walk(AEKey root) {
        IntArrayList stack = new IntArrayList();
        IntArrayList cursor = new IntArrayList();
        if (!push(stack, cursor, register(root))) {
            return false;
        }
        while (!stack.isEmpty()) {
            if (!step(stack, cursor)) {
                return false;
            }
        }
        return true;
    }

    /** The next slot of the node on top, or the node finished; false when the graph is too large. */
    private boolean step(IntArrayList stack, IntArrayList cursor) {
        int node = stack.topInt();
        int edge = cursor.popInt();
        if (edge >= edgeEnd(node)) {
            stack.popInt();
            colours.set(node, BLACK);
            postorder.add(node);
            return true;
        }
        cursor.push(edge + 1);
        return follow(stack, cursor, edge);
    }

    private boolean push(IntArrayList stack, IntArrayList cursor, int node) {
        if (node < 0) {
            return false;
        }
        stack.push(node);
        cursor.push(edgeStart(node));
        return true;
    }

    private boolean follow(IntArrayList stack, IntArrayList cursor, int edge) {
        AEKey key = edges.keys().get(edge);
        int id = nodes.id(key);
        if (id < 0) {
            id = register(key);
            edges.targets().set(edge, id);
            return push(stack, cursor, id);
        }
        edges.targets().set(edge, id);
        if (colours.getInt(id) == GRAY) {
            edges.back().set(edge);
        }
        return true;
    }

    private int edgeStart(int node) {
        int first = nodes.procFrom().getInt(node);
        return first < nodes.procTo().getInt(node) ? procs.from(first) : 0;
    }

    private int edgeEnd(int node) {
        int last = nodes.procTo().getInt(node) - 1;
        return last >= nodes.procFrom().getInt(node) ? procs.to(last) : 0;
    }

    /** Registers {@code key} with its processes and slots; -1 past the size bounds. */
    private int register(AEKey key) {
        if (nodes.size() >= MAX_NODES || edges.size() >= MAX_EDGES) {
            return -1;
        }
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
            return RecipeNodes.EMIT;
        }
        return patterns.isEmpty() ? RecipeNodes.LEAF : RecipeNodes.CRAFT;
    }

    private void addProcess(int node, AEKey key, IPatternDetails pattern) {
        int proc = procs.size();
        procs.patterns().add(pattern);
        procs.owners().add(node);
        procs.edgeFrom().add(edges.size());
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            addEdge(input);
        }
        procs.edgeTo().add(edges.size());
        long made = made(pattern, key);
        procs.made().add(made);
        if (made <= 0) {
            procs.excluded().set(proc);
        }
    }

    private void addEdge(IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        if (possible.length > 0 && possible[0].amount() > 0 && input.getMultiplier() > 0) {
            edges.add(crafted(input, possible), input, possible[0].amount());
        }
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

    private static long made(IPatternDetails pattern, AEKey key) {
        long total = 0;
        for (GenericStack output : pattern.getOutputs()) {
            if (key.matches(output)) {
                total = Exact.add(total, output.amount());
            }
        }
        return total;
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
