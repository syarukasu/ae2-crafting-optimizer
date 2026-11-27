package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AEProcessingPattern;
import com.google.common.collect.AbstractIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.level.Level;

/** One extraction's key snapshot, not a candidate, validation or stock cache. */
public final class CraftingExecutionTemplates {
    private CraftingExecutionTemplates() {}

    /** Present on the KeyCounter of the inspected AE2 version only. */
    public interface NativeFuzzyEntries {
        Collection<Object2LongMap.Entry<AEKey>> aco$findFuzzyEntries(AEKey key);
        List<AEKey> aco$findUnorderedKeys(AEKey key, Collection<Object2LongMap.Entry<AEKey>> entries);
    }

    public interface ExactProcessingInputs {
        UnorderedCraftingCandidates.ExactMatch aco$findExactProcessingInput(AEKey key);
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
            if (extraction == null && input.getClass() == NativeProcessingInput.TYPE
                    && nativeEntries instanceof ExactProcessingInputs lookup) {
                var exact = lookup.aco$findExactProcessingInput(definition.what());
                if (exact != null) {
                    return exact.key() == null ? List.of()
                            : new SingleCandidate(input, level, exact.key(), definition.amount(), null);
                }
            }
            var entries = nativeEntries == null ? null : nativeEntries.aco$findFuzzyEntries(definition.what());
            var candidates = find(inventory, entries, definition.what());
            if (!candidates.hasNext()) return List.of();
            AEKey firstKey = nextKey(candidates, entries != null);
            if (!candidates.hasNext()) {
                return new SingleCandidate(input, level, firstKey, definition.amount(), extraction);
            }
            var keys = snapshotMultiple(firstKey, candidates, nativeEntries, definition.what(), entries);
            if (extraction == null && keys instanceof UnorderedCraftingCandidates indexed
                    && input.getClass() == NativeProcessingInput.TYPE) {
                var exact = indexed.exactMatch(definition.what());
                if (exact != null) {
                    return exact.key() == null ? List.of()
                            : new SingleCandidate(input, level, exact.key(), definition.amount(), null);
                }
            }
            return new Candidates(input, level, keys, definition.amount(), extraction);
        }
        List<Group> groups = null;
        for (var definition : possible) {
            var entries = nativeEntries == null ? null : nativeEntries.aco$findFuzzyEntries(definition.what());
            var keys = snapshot(find(inventory, entries, definition.what()), nativeEntries, definition.what(), entries);
            if (keys.isEmpty()) continue;
            if (groups == null) groups = new ArrayList<>(1);
            groups.add(new Group(keys, definition.amount()));
        }
        return groups == null ? List.of() : new GroupedCandidates(input, level, groups, extraction);
    }

    private static final class NativeProcessingInput {
        private static final Class<?> TYPE = find();

        private static Class<?> find() {
            try {
                var type = Class.forName(AEProcessingPattern.class.getName() + "$Input", false,
                        AEProcessingPattern.class.getClassLoader());
                return type.getNestHost() == AEProcessingPattern.class ? type : null;
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static NativeFuzzyEntries nativeEntries(ICraftingInventory inventory) {
        if (inventory instanceof ListCraftingInventory list && list.getClass() == ListCraftingInventory.class
                && (Object) list.list instanceof NativeFuzzyEntries nativeEntries) return nativeEntries;
        return null;
    }

    private static Iterator<?> find(ICraftingInventory inventory,
            Collection<Object2LongMap.Entry<AEKey>> entries, AEKey key) {
        return entries == null ? inventory.findFuzzyTemplates(key).iterator() : entries.iterator();
    }

    private static AEKey nextKey(Iterator<?> candidates, boolean nativeEntries) {
        Object next = candidates.next();
        return nativeEntries ? (AEKey) ((Object2LongMap.Entry<?>) next).getKey() : (AEKey) next;
    }

    private static List<AEKey> snapshot(Iterator<?> iterator, NativeFuzzyEntries nativeEntries, AEKey filter,
            Collection<Object2LongMap.Entry<AEKey>> entries) {
        // Complete enumeration before isValid, even if no candidate is accepted later.
        if (!iterator.hasNext()) return List.of();
        AEKey first = nextKey(iterator, entries != null);
        if (!iterator.hasNext()) return Collections.singletonList(first);
        return snapshotMultiple(first, iterator, nativeEntries, filter, entries);
    }

    private static List<AEKey> snapshotMultiple(AEKey first, Iterator<?> iterator, NativeFuzzyEntries nativeEntries,
            AEKey filter, Collection<Object2LongMap.Entry<AEKey>> entries) {
        if (entries != null) {
            var reused = nativeEntries.aco$findUnorderedKeys(filter, entries);
            if (reused != null && reused.size() > 1 && reused.get(0) == first) return reused;
        }
        var keys = new ArrayList<AEKey>();
        keys.add(first);
        do {
            keys.add(nextKey(iterator, entries != null));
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

