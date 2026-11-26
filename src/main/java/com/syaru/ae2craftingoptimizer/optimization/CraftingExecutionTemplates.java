package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import com.google.common.collect.AbstractIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.level.Level;

/** One extraction's key snapshot, not a candidate, validation or stock cache. */
public final class CraftingExecutionTemplates {
    private CraftingExecutionTemplates() {}

    /** Present on the KeyCounter of the inspected AE2 version only. */
    public interface NativeFuzzyEntries {
        Iterator<Object2LongMap.Entry<AEKey>> aco$findFuzzyEntries(AEKey key);
        List<AEKey> aco$findUnorderedKeys(AEKey key);
    }

    public static Iterable<InputTemplate> get(ICraftingInventory inventory, IPatternDetails.IInput input, Level level) {
        return get(inventory, input, level, null);
    }

    public static Iterable<InputTemplate> get(ICraftingInventory inventory, IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction) {
        var possible = extraction == null ? input.getPossibleInputs() : extraction.possibleInputs(input);
        var nativeEntries = nativeEntries(inventory);
        if (possible.length == 1) {
            var definition = possible[0];
            var ordered = nativeEntries == null ? null : nativeEntries.aco$findUnorderedKeys(definition.what());
            if (ordered != null) {
                if (ordered.isEmpty()) return List.of();
                if (ordered.size() == 1) {
                    return new SingleCandidate(input, level, ordered.get(0), definition.amount(), extraction);
                }
                return new Candidates(input, level, ordered, definition.amount(), extraction);
            }
            var candidates = find(inventory, nativeEntries, definition.what());
            if (!candidates.hasNext()) return List.of();
            AEKey firstKey = nextKey(candidates, nativeEntries != null);
            if (!candidates.hasNext()) {
                return new SingleCandidate(input, level, firstKey, definition.amount(), extraction);
            }
            return new Candidates(input, level, snapshot(firstKey, candidates, nativeEntries != null),
                    definition.amount(), extraction);
        }
        List<Group> groups = null;
        for (var definition : possible) {
            var keys = nativeEntries == null ? null : nativeEntries.aco$findUnorderedKeys(definition.what());
            if (keys == null) {
                keys = snapshot(find(inventory, nativeEntries, definition.what()), nativeEntries != null);
            }
            if (keys.isEmpty()) continue;
            if (groups == null) groups = new ArrayList<>(1);
            groups.add(new Group(keys, definition.amount()));
        }
        return groups == null ? List.of() : new GroupedCandidates(input, level, groups, extraction);
    }

    private static NativeFuzzyEntries nativeEntries(ICraftingInventory inventory) {
        if (inventory instanceof ListCraftingInventory list && list.getClass() == ListCraftingInventory.class
                && (Object) list.list instanceof NativeFuzzyEntries nativeEntries) return nativeEntries;
        return null;
    }

    private static Iterator<?> find(ICraftingInventory inventory, NativeFuzzyEntries nativeEntries, AEKey key) {
        return nativeEntries == null ? inventory.findFuzzyTemplates(key).iterator() : nativeEntries.aco$findFuzzyEntries(key);
    }

    private static AEKey nextKey(Iterator<?> candidates, boolean nativeEntries) {
        Object next = candidates.next();
        return nativeEntries ? (AEKey) ((Object2LongMap.Entry<?>) next).getKey() : (AEKey) next;
    }

    private static List<AEKey> snapshot(Iterator<?> iterator, boolean nativeEntries) {
        // Complete enumeration before isValid, even if no candidate is accepted later.
        if (!iterator.hasNext()) return List.of();
        AEKey first = nextKey(iterator, nativeEntries);
        if (!iterator.hasNext()) return Collections.singletonList(first);
        return snapshot(first, iterator, nativeEntries);
    }

    private static List<AEKey> snapshot(AEKey first, Iterator<?> iterator, boolean nativeEntries) {
        var keys = new ArrayList<AEKey>();
        keys.add(first);
        do {
            keys.add(nextKey(iterator, nativeEntries));
        } while (iterator.hasNext());
        return keys;
    }

    private record Group(List<AEKey> keys, long amount) {}

    private record GroupedCandidates(IPatternDetails.IInput input, Level level, List<Group> groups,
            CraftingInputObservations.Extraction extraction)
            implements Iterable<InputTemplate> {
        @Override public Iterator<InputTemplate> iterator() {
            return new AbstractIterator<>() {
                private int groupIndex;
                private int keyIndex;

                @Override protected InputTemplate computeNext() {
                    // Issue #249: keep definition order and duplicates; validation remains live.
                    while (groupIndex < groups.size()) {
                        Group group = groups.get(groupIndex);
                        while (keyIndex < group.keys().size()) {
                            AEKey key = group.keys().get(keyIndex++);
                            if (extraction == null ? input.isValid(key, level) : extraction.valid(input, key)) {
                                return new InputTemplate(key, group.amount());
                            }
                        }
                        groupIndex++;
                        keyIndex = 0;
                    }
                    return endOfData();
                }
            };
        }
    }

    private record SingleCandidate(IPatternDetails.IInput input, Level level, AEKey key, long amount,
            CraftingInputObservations.Extraction extraction)
            implements Iterable<InputTemplate> {
        @Override public Iterator<InputTemplate> iterator() {
            return new AbstractIterator<>() {
                private boolean pending = true;

                @Override protected InputTemplate computeNext() {
                    if (pending) {
                        pending = false;
                        if (extraction == null ? input.isValid(key, level) : extraction.valid(input, key)) {
                            return new InputTemplate(key, amount);
                        }
                    }
                    return endOfData();
                }
            };
        }
    }

    private record Candidates(IPatternDetails.IInput input, Level level, List<AEKey> keys, long amount,
            CraftingInputObservations.Extraction extraction)
            implements Iterable<InputTemplate> {
        @Override public Iterator<InputTemplate> iterator() {
            return new AbstractIterator<>() {
                private int keyIndex;

                @Override protected InputTemplate computeNext() {
                    while (keyIndex < keys.size()) {
                        AEKey key = keys.get(keyIndex++);
                        if (extraction == null ? input.isValid(key, level) : extraction.valid(input, key)) {
                            return new InputTemplate(key, amount);
                        }
                    }
                    return endOfData();
                }
            };
        }
    }
}

