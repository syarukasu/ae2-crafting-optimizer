package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.BitSet;

/**
 * The input slots of a recipe graph's processes: the node the slot requests (its primary input, or the fuzzy craftable
 * substitute AE2's {@code findCraftedStack} picks), how many templates one craft requests (the slot's multiplier) and
 * the primary template's amount. A slot that closes a cycle (it takes a key on the walk above it, or the process's own
 * key) is a back slot: that key's crafts are already decided when the slot asks, so it takes what the key's pool holds
 * (the surplus and products of its crafts), then the network's stock, and lacks the rest; it never crafts the key
 * again, so a cycle never loops.
 */
record RecipeEdges(ObjectArrayList<AEKey> keys, IntArrayList targets, LongArrayList units, LongArrayList templates,
        ObjectArrayList<IPatternDetails.IInput> inputs, BitSet back) {
    static RecipeEdges empty() {
        return new RecipeEdges(new ObjectArrayList<>(), new IntArrayList(), new LongArrayList(), new LongArrayList(),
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

    long template(int edge) {
        return templates.getLong(edge);
    }

    IPatternDetails.IInput input(int edge) {
        return inputs.get(edge);
    }

    boolean forward(int edge) {
        return !back.get(edge);
    }

    void add(AEKey key, IPatternDetails.IInput input, long template) {
        keys.add(key);
        targets.add(-1);
        units.add(input.getMultiplier());
        templates.add(template);
        inputs.add(input);
    }
}
