package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;

/**
 * The first compile step: an iterative depth-first walk over the keys reachable from the root (and only
 * those), in slot order, with three colours to find cycles. Each key is looked up once: emitted keys are
 * terminal, a key with one pattern is followed, a key with several patterns stops the compile.
 */
final class DagDiscovery {
    static final int MAX_NODES = 65_536;
    static final int MAX_EDGES = 262_144;
    private static final IPatternDetails.IInput[] NO_INPUTS = new IPatternDetails.IInput[0];
    /** Marks a key with several patterns. */
    private static final IPatternDetails MANY = new ManyPatterns();
    /** Marks a key the network emits. */
    private static final IPatternDetails EMITTED = new ManyPatterns();
    private static final int GRAY = 16;
    private static final int BLACK = 32;

    private final DagSource source;
    private final Object2IntOpenHashMap<AEKey> index = new Object2IntOpenHashMap<>();
    private final ObjectArrayList<AEKey> keys = new ObjectArrayList<>();
    private final ObjectArrayList<IPatternDetails> patterns = new ObjectArrayList<>();
    private final IntArrayList state = new IntArrayList();
    private final IntArrayList postorder = new IntArrayList();

    DagDiscovery(DagSource source) {
        this.source = source;
        index.defaultReturnValue(-1);
    }

    /** Walks the DAG below {@code root} (made by {@code rootPattern} when given); false if it does not qualify. */
    boolean run(AEKey root, IPatternDetails rootPattern) {
        IntArrayList stack = new IntArrayList();
        IntArrayList slots = new IntArrayList();
        if (!push(stack, slots, add(root, rootPattern))) {
            return false;
        }
        int edges = 0;
        while (!stack.isEmpty()) {
            IPatternDetails.IInput[] inputs = inputs(stack.topInt());
            int slot = slots.popInt();
            if (slot == inputs.length) {
                finish(stack.popInt());
                continue;
            }
            slots.push(slot + 1);
            edges++;
            if (edges > MAX_EDGES || !follow(stack, slots, inputs[slot])) {
                return false;
            }
        }
        return true;
    }

    private boolean follow(IntArrayList stack, IntArrayList slots, IPatternDetails.IInput input) {
        if (!DagChecks.edge(source, input)) {
            return false;
        }
        AEKey child = input.getPossibleInputs()[0].what();
        int id = index.getInt(child);
        if (id < 0) {
            return push(stack, slots, add(child, null));
        }
        return (state.getInt(id) & BLACK) != 0;
    }

    private static boolean push(IntArrayList stack, IntArrayList slots, int id) {
        if (id < 0) {
            return false;
        }
        stack.push(id);
        slots.push(0);
        return true;
    }

    private void finish(int id) {
        state.set(id, state.getInt(id) | BLACK);
        postorder.add(id);
    }

    /** Registers {@code key}: emitted, made by one pattern (or {@code forced}), or a leaf; -1 if it fails. */
    private int add(AEKey key, IPatternDetails forced) {
        IPatternDetails pattern = forced != null ? forced : pattern(key);
        if (keys.size() >= MAX_NODES || !qualifies(pattern, key) || knownFailing(key, forced)) {
            return -1;
        }
        int id = keys.size();
        index.put(key, id);
        keys.add(key);
        patterns.add(pattern == EMITTED ? null : pattern);
        state.add(kind(pattern) | GRAY);
        return id;
    }

    /** A key below the root whose own DAG is known to fail fails this DAG as well. */
    private boolean knownFailing(AEKey key, IPatternDetails forced) {
        return forced == null && !keys.isEmpty() && source.failed(key);
    }

    private static boolean qualifies(IPatternDetails pattern, AEKey key) {
        if (pattern == MANY) {
            return false;
        }
        return pattern == null || pattern == EMITTED || DagChecks.pattern(pattern, key) > 0;
    }

    private static int kind(IPatternDetails pattern) {
        if (pattern == EMITTED) {
            return DagNodes.EMIT;
        }
        return pattern == null ? 0 : DagNodes.CRAFT;
    }

    /** The single pattern of {@code key}: null for a leaf, {@link #EMITTED}, or {@link #MANY} for several. */
    private IPatternDetails pattern(AEKey key) {
        if (source.service().canEmitFor(key)) {
            return EMITTED;
        }
        Collection<IPatternDetails> found = source.service().getCraftingFor(key);
        if (found.size() > 1) {
            return MANY;
        }
        return found.isEmpty() ? null : found.iterator().next();
    }

    IPatternDetails.IInput[] inputs(int id) {
        IPatternDetails pattern = patterns.get(id);
        return pattern == null ? NO_INPUTS : pattern.getInputs();
    }

    DagSource source() {
        return source;
    }

    int count() {
        return keys.size();
    }

    /** The discovery id of the node at topological position {@code position} (reverse postorder). */
    int atPosition(int position) {
        return postorder.getInt(postorder.size() - 1 - position);
    }

    int id(AEKey key) {
        return index.getInt(key);
    }

    AEKey key(int id) {
        return keys.get(id);
    }

    IPatternDetails pattern(int id) {
        return patterns.get(id);
    }

    /** The kind flags of a node ({@link DagNodes#EMIT}, {@link DagNodes#CRAFT}). */
    int kind(int id) {
        return state.getInt(id) & (DagNodes.EMIT | DagNodes.CRAFT);
    }
}
