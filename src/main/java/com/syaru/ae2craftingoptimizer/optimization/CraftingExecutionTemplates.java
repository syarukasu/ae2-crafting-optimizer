package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import com.google.common.collect.AbstractIterator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.level.Level;

/** One extraction's key snapshot, not a candidate, validation or stock cache. */
public final class CraftingExecutionTemplates {
    private CraftingExecutionTemplates() {}

    public static Iterable<InputTemplate> get(ICraftingInventory inventory, IPatternDetails.IInput input, Level level) {
        return get(inventory, input, level, null);
    }

    public static Iterable<InputTemplate> get(ICraftingInventory inventory, IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction) {
        var possible = extraction == null ? input.getPossibleInputs() : extraction.possibleInputs(input);
        if (possible.length == 1) {
            var definition = possible[0];
            var candidates = inventory.findFuzzyTemplates(definition.what()).iterator();
            if (!candidates.hasNext()) return List.of();
            AEKey firstKey = candidates.next();
            if (!candidates.hasNext()) {
                return new SingleCandidate(input, level, firstKey, definition.amount(), extraction);
            }
            return new Candidates(input, level, snapshot(firstKey, candidates), definition.amount(), extraction);
        }
        List<Group> groups = null;
        for (var definition : possible) {
            var keys = snapshot(inventory.findFuzzyTemplates(definition.what()));
            if (keys.isEmpty()) continue;
            if (groups == null) groups = new ArrayList<>(1);
            groups.add(new Group(keys, definition.amount()));
        }
        return groups == null ? List.of() : new GroupedCandidates(input, level, groups, extraction);
    }

    private static List<AEKey> snapshot(Iterable<AEKey> candidates) {
        // Complete enumeration before isValid, even if no candidate is accepted later.
        var iterator = candidates.iterator();
        if (!iterator.hasNext()) return List.of();
        AEKey first = iterator.next();
        if (!iterator.hasNext()) return Collections.singletonList(first);
        return snapshot(first, iterator);
    }

    private static List<AEKey> snapshot(AEKey first, Iterator<AEKey> iterator) {
        var keys = new ArrayList<AEKey>();
        keys.add(first);
        do {
            keys.add(iterator.next());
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
            var candidates = keys.iterator();
            return new AbstractIterator<>() {
                @Override protected InputTemplate computeNext() {
                    while (candidates.hasNext()) {
                        AEKey key = candidates.next();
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

