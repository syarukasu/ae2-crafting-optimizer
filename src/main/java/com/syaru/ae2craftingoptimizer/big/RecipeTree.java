package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * How many nodes AE2's crafting tree has for a plan ({@code CraftingTreeNode.getNodeCount}): one per path to a key, not
 * one per key. A node takes its key from the stock and from what the crafts before it left; where that falls short it
 * has every slot of every pattern that makes or takes no key above it ({@code notRecursive}), and the slots of the
 * patterns that craft are asked in turn. Of a key with several patterns AE2 also tries, and gives up, the patterns
 * before the one that crafts: their nodes stay in its tree. The walk asks in AE2's order, with the plan's crafts, in
 * long arithmetic.
 */
final class RecipeTree {
    /** The deepest path walked, well within the stack of a planner thread. */
    private static final int DEEPEST = 256;
    /**
     * The most nodes walked one by one, a fifth of a second at worst (2^22: most of one). The largest orders of a real pack
     * have about 470,000, more than 2^18.
     */
    private static final long MOST = 1L << 20;
    private final Shape shape;
    private final Held held;
    /** Per process, the crafts of the plan not met yet; per slot, the units of them a substitute meets. */
    private final long[] crafts;
    private final long[] replaced;
    private long count = 1;
    /** Whether the walk is in a pattern the plan does not craft here, to see how far AE2 gets with it. */
    private boolean trying;

    private RecipeTree(RecipePass pass) {
        RecipeGraph graph = pass.run().graph();
        this.shape = new Shape(pass.run(), pass.ledger(), new BitSet());
        this.held = new Held(graph.size());
        this.crafts = new long[graph.procs().size()];
        this.replaced = new long[graph.edges().size()];
        for (int node = 1; node < graph.size(); node++) {
            held.give(node, 1L, Exact.clamp(pass.ledger().snapshot(graph.nodes().key(node))));
        }
        for (int proc = 0; proc < crafts.length; proc++) {
            crafts[proc] = Exact.clamp(pass.table().get(RecipeTable.CRAFTS, proc));
        }
        for (int edge = 0; edge < replaced.length; edge++) {
            replaced[edge] = Exact.clamp(pass.takes().replaced(edge));
        }
    }

    /** The nodes of AE2's tree for the plan of {@code amount} by {@code pass}, whose amounts fit a long; null past the bounds. */
    static BigInteger nodes(RecipePass pass, BigInteger amount) {
        RecipeTree tree = new RecipeTree(pass);
        tree.node(0, amount.longValueExact(), 0);
        return tree.over() ? null : BigInteger.valueOf(tree.count);
    }

    /** Whether the walk was given up. */
    private boolean over() {
        return count > MOST;
    }

    /** Asks {@code items} of {@code node}; false where the walk is given up, or a pattern tried falls short here. */
    private boolean node(int node, long items, int depth) {
        long rest = items - held.take(node, items);
        int kind = shape.run().graph().nodes().kind(node);
        if (rest <= 0L || kind != RecipeGraph.Nodes.CRAFT) {
            return rest <= 0L || !trying || kind == RecipeGraph.Nodes.EMIT;
        }
        if (depth >= DEEPEST) {
            count = MOST + 1;
        }
        return !over() && expand(node, rest, depth);
    }

    /** Gives {@code node} the slots of its patterns and crafts {@code rest} of it. */
    private boolean expand(int node, long rest, int depth) {
        IntArrayList open = shape.patterns(node);
        if (open.isEmpty()) {
            return !trying;
        }
        for (int i = 0; i < open.size(); i++) {
            count += shape.slots(open.getInt(i));
        }
        shape.above().set(node);
        boolean met = patterns(node, open, rest, depth);
        shape.above().clear(node);
        return met;
    }

    /** Crafts {@code items} of {@code node} by its {@code open} patterns in turn. */
    private boolean patterns(int node, IntArrayList open, long items, int depth) {
        long rest = items;
        for (int i = 0; i < open.size() && rest > 0L; i++) {
            int proc = open.getInt(i);
            long most = Math.min(trying ? Long.MAX_VALUE : crafts[proc], shape.crafts(proc, rest));
            if (most == 0L) {
                attempt(proc, depth);
            } else {
                allot(proc, most, open.size() > 1, depth);
            }
            rest -= held.take(node, rest);
        }
        return !over() && (rest <= 0L || !trying);
    }

    /** {@code times} crafts of {@code proc}; nothing is taken where a pattern tried falls short. */
    private void allot(int proc, long times, boolean several, int depth) {
        int mark = held.mark();
        if (!trying) {
            crafts[proc] -= times;
        }
        boolean met = craft(proc, times, several || shape.single(proc) ? times - 1 : 0, depth);
        if (!met && trying) {
            held.back(mark);
        }
    }

    /** One craft of a pattern the plan does not craft here: AE2 tried it first and gave it up, its nodes stay. */
    private void attempt(int proc, int depth) {
        long before = count;
        held.keep(true);
        trying = true;
        boolean met = craft(proc, 1L, 0L, depth);
        trying = false;
        held.back(0);
        held.keep(false);
        if (met) {
            count = before;
        }
    }

    /**
     * {@code times} crafts of {@code proc}: its slots asked, then its products held; the byproducts of the first
     * {@code before} crafts are there for the later ones, where AE2 crafts one at a time.
     */
    private boolean craft(int proc, long times, long before, int depth) {
        RecipeGraph.Edges edges = shape.run().graph().edges();
        byproducts(proc, before);
        for (int edge = shape.run().graph().procs().from(proc); edge < shape.run().graph().procs().to(proc); edge++) {
            long units = Exact.times(times, edges.units(edge));
            long items = Exact.times(units - replaced(edge, units), edges.template(edge));
            if (items > 0L && !node(edges.target(edge), items, depth + 1)) {
                return false;
            }
        }
        byproducts(proc, times - before);
        held.give(shape.run().graph().procs().owner(proc), Exact.clamp(shape.run().graph().procs().made(proc)), times);
        return true;
    }

    /** What of {@code units} of slot {@code edge} substitutes meet: as the plan met them, or in a try from the stock. */
    private long replaced(int edge, long units) {
        if (trying) {
            return shape.run().plain(edge, shape.ledger()) ? 0L : substitutes(edge, units);
        }
        long other = Math.min(units, replaced[edge]);
        replaced[edge] -= other;
        return other;
    }

    private long substitutes(int edge, long units) {
        RecipeGraph graph = shape.run().graph();
        IPatternDetails.IInput input = graph.edges().input(edge);
        long open = units;
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey key : shape.ledger().family(stack.what())) {
                int node = graph.nodes().id(key);
                if (node != graph.edges().target(edge) && shape.ledger().valid(input, key)) {
                    long whole = Math.min(open, held.stock(node, key, shape.ledger()) / stack.amount());
                    held.take(node, whole * stack.amount());
                    open -= whole;
                }
            }
        }
        return units - open;
    }

    private void byproducts(int proc, long times) {
        RecipeByproducts gifts = shape.run().graph().gifts();
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            held.give(gifts.target(gift), gifts.amount(gift), times);
        }
    }

    /** What the tree's shape comes from: the recipe graph, and the nodes above the one the walk is at. */
    private record Shape(RecipeRun run, RecipeLedger ledger, BitSet above) {
        private RecipeGraph graph() {
            return run.graph();
        }

        int slots(int proc) {
            return graph().procs().to(proc) - graph().procs().from(proc);
        }

        /** The patterns AE2 gives {@code node} below the nodes above it, in the service's order. */
        IntArrayList patterns(int node) {
            IntArrayList open = new IntArrayList();
            for (int proc = graph().nodes().procFrom().getInt(node); proc < graph().nodes().procTo().getInt(node); proc++) {
                if (!recursive(graph().procs().pattern(proc))) {
                    open.add(proc);
                }
            }
            return open;
        }

        private boolean recursive(IPatternDetails pattern) {
            for (GenericStack output : pattern.getOutputs()) {
                if (isAbove(output)) {
                    return true;
                }
            }
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                if (isAbove(input.getPossibleInputs()[0])) {
                    return true;
                }
            }
            return false;
        }

        private boolean isAbove(GenericStack stack) {
            int node = above.isEmpty() ? -1 : graph().nodes().id(stack.what());
            return node >= 0 && above.get(node);
        }

        /** The crafts of {@code proc} that make {@code items}, at least one. */
        long crafts(int proc, long items) {
            BigInteger net = graph().net(proc).max(BigInteger.ONE);
            return Exact.clamp(Exact.ceilDiv(BigInteger.valueOf(items), net));
        }

        /** Whether AE2 crafts {@code proc} one at a time: a slot's first input is a product too, or leaves a container. */
        boolean single(int proc) {
            IPatternDetails pattern = graph().procs().pattern(proc);
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                GenericStack first = input.getPossibleInputs()[0];
                if (makes(pattern, first) || ledger.remaining(input, first.what()) != null) {
                    return true;
                }
            }
            return false;
        }

        private static boolean makes(IPatternDetails pattern, GenericStack stack) {
            for (GenericStack output : pattern.getOutputs()) {
                if (output.what().matches(stack)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** What the walk holds of each node's key, and in a try the amounts before each change, to go back to. */
    private static final class Held {
        private final long[] amounts;
        private final IntArrayList nodes = new IntArrayList();
        private final LongArrayList before = new LongArrayList();
        private boolean keeps;

        Held(int size) {
            amounts = new long[size];
        }

        /** What is left of {@code key}: held where it is a {@code node}'s, else all the network holds of it. */
        long stock(int node, AEKey key, RecipeLedger ledger) {
            return node < 0 ? Exact.clamp(ledger.snapshot(key)) : amounts[node];
        }

        /** Takes up to {@code items} of {@code node}'s key; what it took. */
        long take(int node, long items) {
            long taken = node < 0 ? 0L : Math.min(amounts[node], items);
            set(node, -taken);
            return taken;
        }

        void give(int node, long each, long times) {
            set(node, Exact.times(each, times));
        }

        private void set(int node, long change) {
            if (change == 0L) {
                return;
            }
            if (keeps) {
                nodes.add(node);
                before.add(amounts[node]);
            }
            long sum = amounts[node] + change;
            amounts[node] = sum < 0L ? Long.MAX_VALUE : sum;
        }

        /** Keeps the amounts from now on, or forgets those kept. */
        void keep(boolean kept) {
            keeps = kept;
            nodes.clear();
            before.clear();
        }

        int mark() {
            return nodes.size();
        }

        /** Undoes every change since {@code mark}. */
        void back(int mark) {
            while (nodes.size() > mark) {
                amounts[nodes.popInt()] = before.popLong();
            }
        }
    }
}