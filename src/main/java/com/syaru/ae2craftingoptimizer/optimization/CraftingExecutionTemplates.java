package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.google.common.collect.AbstractIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Candidate selection and material extraction for the ordinary crafting CPU. */
public final class CraftingExecutionTemplates {
    private static final boolean COMPILED = Boolean.getBoolean("aco.measure.compiledProcessingExecution");
    private CraftingExecutionTemplates() {}

    /** Present on the KeyCounter of the inspected AE2 version only. */
    public interface NativeFuzzyEntries {
        Collection<Object2LongMap.Entry<AEKey>> aco$findFuzzyEntries(AEKey key);
        List<AEKey> aco$findUnorderedKeys(AEKey key, Collection<Object2LongMap.Entry<AEKey>> entries);

        default List<AEKey> aco$findProvenUnorderedKeys(AEKey key, Collection<Object2LongMap.Entry<AEKey>> entries) {
            return null;
        }

        default List<AEKey> aco$readUnorderedCandidates(AEKey key) { return null; }
    }

    public interface ExactProcessingInputs {
        UnorderedCraftingCandidates.ExactMatch aco$findExactProcessingInput(AEKey key);
    }

    public interface PhysicalTemplates {
        InputTemplate aco$solePhysicalTemplate(GenericStack definition, Collection<?> nativeRows);
    }

    public interface PhysicalRows {
        InputTemplate aco$solePhysicalTemplate(long amount);
    }

    private static UnorderedCraftingCandidates.ExactMatch exactInput(NativeFuzzyEntries entries,
            IPatternDetails.IInput input, AEKey key) {
        if (entries instanceof ExactProcessingInputs lookup && input.getClass() == NativeProcessingInput.TYPE) {
            return lookup.aco$findExactProcessingInput(key);
        }
        return null;
    }

    public static Iterable<InputTemplate> get(ICraftingInventory inventory, IPatternDetails.IInput input, Level level) {
        return get(inventory, input, level, null);
    }

    public static Iterable<InputTemplate> get(ICraftingInventory inventory, IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction) {
        var possible = extraction == null ? input.getPossibleInputs() : extraction.possibleInputs(input);
        return candidates(inventory, input, level, extraction, possible, nativeEntries(inventory));
    }

    /** The private loop immediately consumes these templates and exposes only their key and amount. */
    public static Iterable<InputTemplate> forExecutionLoop(ICraftingInventory inventory, IPatternDetails.IInput input,
            Level level, CraftingInputObservations.Extraction extraction) {
        var possible = extraction == null ? input.getPossibleInputs() : extraction.possibleInputs(input);
        boolean physical = orderedCpu(level) || COMPILED && extraction == null
                && level instanceof ServerLevel server && server.getServer().isSameThread()
                && ProcessingExecutionProgram.ownsFixedInput(input);
        return candidates(inventory, input, level, extraction, possible, nativeEntries(inventory), physical);
    }

    /** Return a selected template or exhaustion, or the original iterable for other input shapes. */
    public static Object selectForCpu(ICraftingInventory inventory, IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction) {
        if (extraction == null && !ACOConfig.enableNativeExecutionQueries()) {
            return CraftingCpuHelper.getValidItemTemplates(inventory, input, level);
        }
        if (extraction != null) {
            var candidates = forExecutionLoop(inventory, input, level, extraction);
            return orderedCpu(level) ? useSingleCandidate(candidates) : candidates;
        }
        if (!orderedCpu(level)) return get(inventory, input, level, null);
        return orderedCandidates(inventory, input, level, input.getPossibleInputs(), nativeEntries(inventory));
    }

    static Object orderedCandidates(ICraftingInventory inventory, IPatternDetails.IInput input, Level level,
            GenericStack[] possible, NativeFuzzyEntries entries) {
        if (possible.length == 1) {
            var definition = possible[0];
            var exact = exactInput(entries, input, definition.what());
            if (exact != null) {
                var key = exact.key();
                if (key == null) return OrderedProcessingSlots.EXHAUSTED;
                long amount = definition.amount();
                if (!input.isValid(key, level)) return OrderedProcessingSlots.EXHAUSTED;
                var template = new InputTemplate(key, amount);
                OrderedProcessingSlots.observeNativeTemplate(template);
                return template;
            }
            return useSingleCandidate(singleDefinitionCandidates(inventory, input, level, null, definition, entries, true));
        }
        return useSingleCandidate(candidates(inventory, input, level, null, possible, entries, true));
    }

    private static Object useSingleCandidate(Iterable<InputTemplate> candidates) {
        InputTemplate template;
        if (candidates instanceof SingleCandidate single) {
            template = single.select();
        } else if (candidates instanceof GroupedCandidates grouped && grouped.groups().size() == 1
                && grouped.groups().get(0).keys().size() == 1) {
            var group = grouped.groups().get(0);
            AEKey key = group.keys().get(0);
            boolean valid = grouped.extraction() == null
                    ? grouped.input().isValid(key, grouped.level()) : grouped.extraction().valid(grouped.input(), key);
            template = valid ? new InputTemplate(key, group.amount()) : null;
        } else {
            return candidates;
        }
        if (template == null) return OrderedProcessingSlots.EXHAUSTED;
        OrderedProcessingSlots.observeNativeTemplate(template);
        return template;
    }

    private static boolean orderedCpu(Level level) {
        return OrderedExecutionFeatures.crafting() && level instanceof ServerLevel server
                && server.getServer().isSameThread();
    }

    private static Iterable<InputTemplate> candidates(ICraftingInventory inventory, IPatternDetails.IInput input,
            Level level, CraftingInputObservations.Extraction extraction, GenericStack[] possible,
            NativeFuzzyEntries nativeEntries) {
        return candidates(inventory, input, level, extraction, possible, nativeEntries, false);
    }

    private static Iterable<InputTemplate> candidates(ICraftingInventory inventory, IPatternDetails.IInput input,
            Level level, CraftingInputObservations.Extraction extraction, GenericStack[] possible,
            NativeFuzzyEntries nativeEntries, boolean preparePhysicalRow) {
        if (possible.length == 1) {
            var definition = possible[0];
            var exact = extraction == null ? exactInput(nativeEntries, input, definition.what()) : null;
            if (exact != null) {
                return exact.key() == null ? List.of()
                        : new SingleCandidate(input, level, exact.key(), definition.amount(), null);
            }
            return singleDefinitionCandidates(inventory, input, level, extraction, definition, nativeEntries, preparePhysicalRow);
        }
        List<Group> groups = null;
        for (var definition : possible) {
            var keys = readUnorderedCandidates(preparePhysicalRow, nativeEntries, definition.what());
            if (keys == null) {
                var entries = nativeEntries == null ? null : nativeEntries.aco$findFuzzyEntries(definition.what());
                keys = provenKeys(preparePhysicalRow, nativeEntries, definition.what(), entries);
                if (keys == null) {
                    keys = snapshot(find(inventory, entries, definition.what()), nativeEntries, definition.what(), entries);
                }
            }
            if (keys.isEmpty()) continue;
            if (groups == null) groups = new ArrayList<>(1);
            groups.add(new Group(keys, definition.amount()));
        }
        return groups == null ? List.of() : new GroupedCandidates(input, level, groups, extraction);
    }

    private static Iterable<InputTemplate> singleDefinitionCandidates(ICraftingInventory inventory, IPatternDetails.IInput input,
            Level level, CraftingInputObservations.Extraction extraction, GenericStack definition,
            NativeFuzzyEntries nativeEntries, boolean preparePhysicalRow) {
        var entries = nativeEntries == null ? null : nativeEntries.aco$findFuzzyEntries(definition.what());
        // The native fuzzy query selects the view. A complete single-row native view can
        // expose its own representative without building a map iterator on every CPU visit.
        if (preparePhysicalRow && nativeEntries instanceof PhysicalTemplates physical && entries != null
                && UnorderedCraftingCandidates.isUnorderedEntrySet(entries) && entries.size() == 1) {
            var prepared = physical.aco$solePhysicalTemplate(definition, entries);
            if (prepared != null)
                return new SingleCandidate(input, level, prepared.key(), prepared.amount(), extraction, prepared);
        }
        var physicalKeys = provenKeys(preparePhysicalRow, nativeEntries, definition.what(), entries);
        if (physicalKeys != null) return candidatesFromKeys(input, level, extraction, definition, physicalKeys);
        var candidates = find(inventory, entries, definition.what());
        if (!candidates.hasNext()) return List.of();
        AEKey firstKey = nextKey(candidates, entries != null);
        if (!candidates.hasNext()) {
            return new SingleCandidate(input, level, firstKey, definition.amount(), extraction);
        }
        return multipleCandidates(input, level, extraction, definition, nativeEntries, entries, candidates, firstKey);
    }

    private static List<AEKey> readUnorderedCandidates(boolean execution, NativeFuzzyEntries nativeEntries, AEKey filter) {
        return execution && nativeEntries != null ? nativeEntries.aco$readUnorderedCandidates(filter) : null;
    }

    private static Iterable<InputTemplate> candidatesFromKeys(IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction, GenericStack definition, List<AEKey> keys) {
        if (keys.isEmpty()) return List.of();
        if (keys.size() == 1) return new SingleCandidate(input, level, keys.get(0), definition.amount(), extraction);
        return multipleCandidates(input, level, extraction, definition, keys);
    }

    private static List<AEKey> provenKeys(boolean execution, NativeFuzzyEntries nativeEntries, AEKey filter,
            Collection<Object2LongMap.Entry<AEKey>> entries) {
        if (!execution || nativeEntries == null || entries == null
                || !UnorderedCraftingCandidates.isUnorderedEntrySet(entries)) return null;
        return nativeEntries.aco$findProvenUnorderedKeys(filter, entries);
    }

    private static Iterable<InputTemplate> multipleCandidates(IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction, GenericStack definition, NativeFuzzyEntries nativeEntries,
            Collection<Object2LongMap.Entry<AEKey>> entries, Iterator<?> candidates, AEKey firstKey) {
        return multipleCandidates(input, level, extraction, definition,
                snapshotMultiple(firstKey, candidates, nativeEntries, definition.what(), entries));
    }

    private static Iterable<InputTemplate> multipleCandidates(IPatternDetails.IInput input, Level level,
            CraftingInputObservations.Extraction extraction, GenericStack definition, List<AEKey> keys) {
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

    public static boolean supportsMaterialFlow(ICraftingInventory inventory) {
        return inventory instanceof NativeCraftingExtractionAccess && nativeEntries(inventory) != null;
    }

    /** Select the one valid row of a fixed processing input without enumerating its fuzzy group. */
    public static Iterable<InputTemplate> fixedQuantumTemplates(ICraftingInventory inventory,
            IPatternDetails.IInput input, Level level, boolean includeDeclared) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || input.getClass() != NativeProcessingInput.TYPE
                || !(nativeEntries(inventory) instanceof ExactProcessingInputs exact)
                || inventory instanceof ExactCraftingInventoryAccess exactStock
                        && exactStock.aco$hasExactCounts()
                || !CraftingMaterialFlowOwnership.orderedItemSlotConfirmed()
                || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()
                || !QuantumInputOwner.VERIFIED) return null;
        var options = input.getPossibleInputs();
        if (options.length != 1 || options[0] == null || options[0].amount() <= 0
                || !OrderedItemExtraction.supportsFixedKey(options[0].what())) return null;
        var definition = options[0];
        var match = exact.aco$findExactProcessingInput(definition.what());
        if (match == null) return null;
        if (includeDeclared) {
            // Quantum eagerly collects the live row first, then adds the declaration
            // only if it was absent. The pinned input has one fixed key and a pure matcher.
            var resident = match.key();
            boolean residentValid = resident != null && input.isValid(resident, level);
            boolean declaredValid = input.isValid(definition.what(), level);
            if (residentValid) {
                if (declaredValid && !resident.equals(definition.what())) return null;
                return List.of(new InputTemplate(resident, definition.amount()));
            }
            return declaredValid ? List.of(new InputTemplate(definition.what(), definition.amount())) : List.of();
        }
        return match.key() == null ? List.of() : new SingleCandidate(
                input, level, match.key(), definition.amount(), null);
    }

    private static final class QuantumInputOwner {
        private static final boolean VERIFIED =
                ScopedTransformOwners.matchesPhysical(
                        "appeng.crafting.pattern.AEProcessingPattern$Input", Set.of(), Set.of());
    }

    /** Runs the ordinary CPU material phase with the native candidate and callback order. */
    public static KeyCounter[] extractNativePattern(IPatternDetails pattern, ICraftingInventory inventory,
            Level level, KeyCounter expected, KeyCounter containers) {
        var inputs = pattern.getInputs();
        var program = COMPILED && ProcessingExecutionProgram.supportsPattern(pattern)
                && pattern instanceof ProcessingExecutionProgram.Owner owner
                ? owner.aco$processingProgram(inputs) : null;
        return extractNativePattern(pattern, inventory, level, expected, containers, inputs, program);
    }

    public record OrderedExtraction(KeyCounter[] payload) {}

    /** A null result declines before inventory callbacks. A null payload is a real failed attempt. */
    public static OrderedExtraction extractOrderedPattern(IPatternDetails pattern, ICraftingInventory inventory,
            Level level, KeyCounter expected, KeyCounter containers) {
        if (!(pattern instanceof ProcessingExecutionProgram.Owner owner)) return null;
        var inputs = pattern.getInputs();
        var program = owner.aco$processingProgram(inputs);
        if (program == null || !program.covers(inputs)) return null;
        // Check each declaration at its native slot boundary. A listener on an
        // earlier debit can replace a later input after any upfront scan.
        return new OrderedExtraction(extractNativePattern(pattern, inventory, level, expected, containers, inputs, program));
    }

    private static KeyCounter[] extractNativePattern(IPatternDetails pattern, ICraftingInventory inventory,
            Level level, KeyCounter expected, KeyCounter containers, IPatternDetails.IInput[] inputs,
            ProcessingExecutionProgram program) {
        var payload = new KeyCounter[inputs.length];
        var inventoryEntries = nativeEntries(inventory);
        var extraction = inventory instanceof NativeCraftingExtractionAccess access ? access : null;
        boolean fuseFixedDebit = COMPILED || OrderedExecutionFeatures.crafting();
        if (MaterialExecutionTrace.ENABLED) {
            MaterialExecutionTrace.record(program != null ? "program ready" : "no slot program", pattern, inventory);
        }
        for (int slot = 0; slot < inputs.length; slot++) {
            var extracted = new KeyCounter();
            payload[slot] = extracted;
            var fixed = program == null ? null : program.liveSlot(slot, inputs[slot]);
            GenericStack missed = null; // fixed template whose pure exact lookup returned null
            if (fixed != null && extraction != null && inventoryEntries instanceof ExactProcessingInputs lookup) {
                var definition = fixed.template();
                long unit = definition.amount();
                // The fixed-input program can combine the representative lookup and quantity read
                // independently of provider routing. The inventory still owns the write and notification.
                var taken = fuseFixedDebit ? extraction.aco$takeFixedProcessingInput(fixed, level) : null;
                var exact = taken == null ? lookup.aco$findExactProcessingInput(definition.what()) : null;
                if (taken != null || exact != null) {
                    if (MaterialExecutionTrace.ENABLED) MaterialExecutionTrace.record(
                            taken == null ? "compiled slot" : "fused compiled slot", pattern, inventory);
                    var key = taken == null ? exact.key() : taken.key();
                    long count = taken == null ? 0 : taken.copies();
                    if (key != null && (taken != null || inputs[slot].isValid(key, level))) {
                        if (taken == null) {
                            count = extraction.aco$extractWholeTemplates(key, unit, fixed.copies());
                            if (count == NativeCraftingExtractionAccess.NOT_HANDLED) {
                                count = CraftingCpuHelper.extractTemplates(inventory, new InputTemplate(key, unit),
                                        fixed.copies());
                            }
                        }
                        extracted.add(key, count * unit);
                        // The inventory listener can replace the input before this observation.
                        var liveInput = inputs[slot];
                        // Once the physical declaration is still present, its constant-null
                        // remainder is independent of the stock map's debit implementation.
                        if (liveInput != fixed.input() || taken == null && !ProcessingExecutionProgram.ownsFixedInput(liveInput)) {
                            var remainder = liveInput.getRemainingKey(key);
                            if (remainder != null) containers.add(remainder, count);
                        }
                    }
                    if (count == fixed.copies()) continue;
                    CraftingCpuHelper.reinjectPatternInputs(inventory, payload);
                    return null;
                }
                // taken == null (declined before any write) and the exact lookup missed.
                missed = definition;
            }
            long remaining = inputs[slot].getMultiplier();
            var input = inputs[slot];
            var possible = input.getPossibleInputs();
            Iterable<InputTemplate> choices;
            InputTemplate sole;
            var definition = possible.length == 1 ? possible[0] : null;
            // Reuse the miss only for the identical fixed template; no write or callback intervened.
            var exact = possible.length == 1 && (missed == null || definition != missed)
                    ? exactInput(inventoryEntries, input, definition.what()) : null;
            if (exact != null) {
                // Preserve 90fe99a's live representative and validation at this slot.
                if (exact.key() != null && input.isValid(exact.key(), level)) {
                    remaining -= extractCandidate(inventory, extraction, inputs, slot, extracted, containers,
                            exact.key(), definition.amount(), remaining);
                }
                choices = null;
            } else if (possible.length == 1) {
                var entries = inventoryEntries.aco$findFuzzyEntries(definition.what());
                if (entries == null) {
                    choices = candidates(inventory, input, level, null, possible, null);
                } else if ((sole = soleNativeRow(inventoryEntries, definition, entries)) != null) {
                    // Same single representative the iterator would yield; no cursor is built.
                    // Validation, debit, remainder and accounting stay in the shared path.
                    if (input.isValid(sole.key(), level)) {
                        remaining -= extractCandidate(inventory, extraction, inputs, slot, extracted, containers,
                                sole.key(), definition.amount(), remaining);
                    }
                    choices = null;
                } else {
                    var cursor = entries.iterator();
                    if (!cursor.hasNext()) {
                        choices = null;
                    } else {
                        var first = cursor.next().getKey();
                        if (cursor.hasNext()) {
                            choices = multipleCandidates(input, level, null, definition, inventoryEntries, entries, cursor, first);
                        } else {
                            if (input.isValid(first, level)) {
                                remaining -= extractCandidate(inventory, extraction, inputs, slot, extracted, containers,
                                        first, definition.amount(), remaining);
                            }
                            choices = null;
                        }
                    }
                }
            } else {
                choices = candidates(inventory, input, level, null, possible, inventoryEntries);
            }
            if (choices != null) {
                for (var template : choices) {
                    remaining -= extractCandidate(inventory, extraction, inputs, slot, extracted, containers,
                            template.key(), template.amount(), remaining);
                    if (remaining == 0) break;
                }
            }
            if (remaining > 0) {
                CraftingCpuHelper.reinjectPatternInputs(inventory, payload);
                return null;
            }
        }
        for (var output : pattern.getOutputs()) expected.add(output.what(), output.amount());
        return payload;
    }

    private static long extractCandidate(ICraftingInventory inventory, NativeCraftingExtractionAccess extraction,
            IPatternDetails.IInput[] inputs, int slot, KeyCounter extracted, KeyCounter containers,
            AEKey key, long unit, long remaining) {
        long count = extraction == null ? NativeCraftingExtractionAccess.NOT_HANDLED
                : extraction.aco$extractWholeTemplates(key, unit, remaining);
        if (count == NativeCraftingExtractionAccess.NOT_HANDLED) {
            count = CraftingCpuHelper.extractTemplates(inventory, new InputTemplate(key, unit), remaining);
        }
        extracted.add(key, count * unit);
        // An extraction listener can replace the input slot. Read it where AE2 reads it.
        var liveInput = inputs[slot];
        if (!(COMPILED || OrderedExecutionFeatures.crafting()) || !ProcessingExecutionProgram.ownsFixedInput(liveInput)) {
            var remainder = liveInput.getRemainingKey(key);
            if (remainder != null) containers.add(remainder, count);
        }
        return count;
    }

    /** One-row unordered native view only; null keeps the iterator path. */
    private static InputTemplate soleNativeRow(NativeFuzzyEntries nativeEntries, GenericStack definition,
            Collection<Object2LongMap.Entry<AEKey>> entries) {
        if (!(nativeEntries instanceof PhysicalTemplates physical)
                || !UnorderedCraftingCandidates.isUnorderedEntrySet(entries) || entries.size() != 1) return null;
        var prepared = physical.aco$solePhysicalTemplate(definition, entries);
        return prepared == null || prepared.key() == null ? null : prepared;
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
            CraftingInputObservations.Extraction extraction, InputTemplate prepared)
            implements Iterable<InputTemplate> {
        SingleCandidate(IPatternDetails.IInput input, Level level, AEKey key, long amount,
                CraftingInputObservations.Extraction extraction) {
            this(input, level, key, amount, extraction, null);
        }

        InputTemplate select() {
            boolean valid = extraction == null ? input.isValid(key, level) : extraction.valid(input, key);
            return !valid ? null : prepared != null ? prepared : new InputTemplate(key, amount);
        }

        @Override public Iterator<InputTemplate> iterator() {
            return new AbstractIterator<>() {
                private boolean pending = true;

                @Override protected InputTemplate computeNext() {
                    if (pending) {
                        pending = false;
                        var template = select();
                        if (template != null) return template;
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

