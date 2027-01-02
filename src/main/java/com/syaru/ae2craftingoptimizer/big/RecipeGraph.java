package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * A compiled recipe graph: every key reachable from the root over every pattern ({@link RecipeDiscovery}), with its
 * processes (one per pattern), slots and products, and the order a pass visits the nodes in ({@link RecipeOrder}). It
 * holds whatever the patterns hold: keys with several patterns, cycles, byproducts, containers and catalysts,
 * substitutes, templates that do not divide a craft or that differ per consumer, emitters. The recipe VM
 * ({@link RecipeVm}) plans them all on whole-key pools. Immutable once compiled, so plans of the same key share it
 * ({@link RecipeCache}).
 */
record RecipeGraph(Nodes nodes, Procs procs, Edges edges, RecipeByproducts gifts, int[] order,
        int[] position) {
    /** The graph below {@code root} as {@code world} answers, however large; cancelled with its order. */
    static RecipeGraph compile(PlanWorld world, AEKey root) throws PlanCancelled {
        RecipeDiscovery discovery = new RecipeDiscovery(world);
        discovery.walk(root);
        return discovery.graph();
    }

    /**
     * This graph with {@code back} for its back slots ({@link RecipeCuts}): the same keys and processes, visited in an order
     * near {@code rank}.
     */
    RecipeGraph cut(PlanWorld world, BitSet back, int[] rank) {
        Edges cut = new Edges(edges.keys(), edges.targets(), edges.units(), edges.templates(), edges.inputs(), back);
        RecipeByproducts given = RecipeByproducts.of(world, new RecipeGraph(nodes, procs, cut, gifts, null, null));
        int[] visits = RecipeOrder.of(new RecipeGraph(nodes, procs, cut, given, null, null), rank);
        RecipeGraph graph = new RecipeGraph(nodes, procs, cut, given, visits, RecipeOrder.positions(visits));
        RecipeSeeds.fill(graph);
        return graph;
    }

    int size() {
        return nodes.size();
    }

    /** The first slot of {@code node}'s processes, which come one after the other. */
    int firstSlot(int node) {
        int first = nodes.procFrom().getInt(node);
        return first < nodes.procTo().getInt(node) ? procs.from(first) : 0;
    }

    /** The slot after the last of {@code node}'s processes. */
    int lastSlot(int node) {
        int last = nodes.procTo().getInt(node) - 1;
        return last >= nodes.procFrom().getInt(node) ? procs.to(last) : 0;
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
                use = use.add(edges.items(edge, BigInteger.valueOf(edges.units(edge))));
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
            procs.keepNet(proc, net);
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

    /**
     * The keys of a recipe graph ({@link RecipeGraph}), each once: its kind (a level emitter, a key with patterns, or a
     * leaf) and the range of its processes, one per pattern of the key ({@link Procs}). Node 0 is the root.
     */
    record Nodes(ObjectArrayList<AEKey> keys, IntArrayList kinds, IntArrayList procFrom, IntArrayList procTo,
            Object2IntOpenHashMap<AEKey> index) {
        /** A leaf: no pattern makes the key. */
        static final int LEAF = 0;
        /** The network emits the key (a level emitter): its patterns are never expanded. */
        static final int EMIT = 1;
        /** At least one pattern makes the key. */
        static final int CRAFT = 2;

        static Nodes empty() {
            Object2IntOpenHashMap<AEKey> index = new Object2IntOpenHashMap<>();
            index.defaultReturnValue(-1);
            return new Nodes(new ObjectArrayList<>(), new IntArrayList(), new IntArrayList(), new IntArrayList(),
                    index);
        }

        int size() {
            return keys.size();
        }

        AEKey key(int node) {
            return keys.get(node);
        }

        int kind(int node) {
            return kinds.getInt(node);
        }

        int id(AEKey key) {
            return index.getInt(key);
        }

        int add(AEKey key, int kind) {
            int id = keys.size();
            keys.add(key);
            kinds.add(kind);
            procFrom.add(0);
            procTo.add(0);
            index.put(key, id);
            return id;
        }
    }

    /**
     * The processes of a recipe graph: one per pattern of a key, in the service's order (the order AE2 tries them in):
     * the node it makes, how many of the node's key one craft makes, and its range of input edges ({@link Edges}).
     * A process is excluded where it makes none of its key net: no output of the key, or slots that take back at least
     * as much of the key as a craft makes ({@link RecipeGraph#net}, kept per process once the graph is compiled).
     */
    record Procs(ObjectArrayList<IPatternDetails> patterns, IntArrayList owners, IntArrayList edgeFrom,
            IntArrayList edgeTo, ObjectArrayList<Yield> yields, BitSet excluded) {
        static Procs empty() {
            return new Procs(new ObjectArrayList<>(), new IntArrayList(), new IntArrayList(), new IntArrayList(),
                    new ObjectArrayList<>(), new BitSet());
        }

        /**
         * What one craft makes of the process's key, and that net of what its slots take of it (null until compiled).
         */
        record Yield(BigInteger made, BigInteger net) {
        }

        int size() {
            return patterns.size();
        }

        IPatternDetails pattern(int proc) {
            return patterns.get(proc);
        }

        int owner(int proc) {
            return owners.getInt(proc);
        }

        int from(int proc) {
            return edgeFrom.getInt(proc);
        }

        int to(int proc) {
            return edgeTo.getInt(proc);
        }

        /** The process of slot {@code edge}. */
        int of(int edge) {
            int low = 0;
            int high = size() - 1;
            while (low < high) {
                int middle = (low + high + 1) >>> 1;
                boolean after = from(middle) > edge;
                low = after ? low : middle;
                high = after ? middle - 1 : high;
            }
            return low;
        }

        BigInteger made(int proc) {
            return yields.get(proc).made();
        }
        /** What one craft makes of the key net ({@link RecipeGraph#net}). */
        BigInteger net(int proc) {
            return yields.get(proc).net();
        }

        /** Keeps what one craft makes of the key net, once the graph is compiled. */
        void keepNet(int proc, BigInteger net) {
            yields.set(proc, new Yield(made(proc), net));
        }

        boolean usable(int proc) {
            return !excluded.get(proc);
        }
    }

    /**
     * The input slots of a recipe graph's processes: the node the slot requests (its primary input, or the fuzzy
     * craftable substitute AE2's {@code findCraftedStack} picks), how many templates one craft requests (the slot's
     * multiplier) and the primary template's amount, or how many of them one tool lasts ({@link RecipeTemplates}). A slot that closes a cycle (it takes a key on the walk above it,
     * or the process's own key) is a back slot: that key's crafts are already decided when the slot asks, so it takes
     * what the key's pool holds (the surplus and products of its crafts), then the network's stock, and lacks the rest;
     * it never crafts the key again, so a cycle never loops.
     */
    record Edges(ObjectArrayList<AEKey> keys, IntArrayList targets, LongArrayList units, RecipeTemplates templates,
            ObjectArrayList<IPatternDetails.IInput> inputs, BitSet back) {
        static Edges empty() {
            return new Edges(new ObjectArrayList<>(), new IntArrayList(), new LongArrayList(), RecipeTemplates.empty(),
                    new ObjectArrayList<>(), new BitSet());
        }

        int size() {
            return keys.size();
        }

        int target(int edge) {
            return targets.getInt(edge);
        }

        long units(int edge) {
            return units.getLong(edge);
        }

        /** The items slot {@code edge} takes of its key for {@code asked} units. */
        BigInteger items(int edge, BigInteger asked) {
            return templates.items(edge, asked);
        }

        /** The units {@code held} items of its key meet in slot {@code edge}. */
        BigInteger met(int edge, BigInteger held) {
            return templates.units(edge, held);
        }

        /** The units one item of its key lasts in slot {@code edge}: more than one of a tool that is left worn. */
        long lasts(int edge) {
            return templates.uses().getLong(edge);
        }
        /** The items of its key one craft takes by slot {@code edge}, in floating point. */
        double use(int edge) {
            return units(edge) * templates.each(edge);
        }

        IPatternDetails.IInput input(int edge) {
            return inputs.get(edge);
        }

        boolean forward(int edge) {
            return !back.get(edge);
        }

        void add(AEKey key, IPatternDetails.IInput input, long template, long lasts) {
            keys.add(key);
            targets.add(-1);
            units.add(input.getMultiplier());
            templates.add(template, lasts, input.getMultiplier());
            inputs.add(input);
        }
    }
}
