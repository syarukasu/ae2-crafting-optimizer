package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * The keys of a recipe graph ({@link RecipeGraph}), each once: its kind (a level emitter, a key with patterns, or a
 * leaf) and the range of its processes, one per pattern of the key ({@link RecipeProcs}). Node 0 is the root.
 */
record RecipeNodes(ObjectArrayList<AEKey> keys, IntArrayList kinds, IntArrayList procFrom, IntArrayList procTo,
        Object2IntOpenHashMap<AEKey> index) {
    /** A leaf: no pattern makes the key. */
    static final int LEAF = 0;
    /** The network emits the key (a level emitter): its patterns are never expanded. */
    static final int EMIT = 1;
    /** At least one pattern makes the key. */
    static final int CRAFT = 2;

    static RecipeNodes empty() {
        Object2IntOpenHashMap<AEKey> index = new Object2IntOpenHashMap<>();
        index.defaultReturnValue(-1);
        return new RecipeNodes(new ObjectArrayList<>(), new IntArrayList(), new IntArrayList(), new IntArrayList(),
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
