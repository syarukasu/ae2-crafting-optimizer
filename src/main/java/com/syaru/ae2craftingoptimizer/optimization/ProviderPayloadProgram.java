package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AppliedMixinOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/** Emission order and the one-recipe quantities that fund each sparse native slot. */
public final class ProviderPayloadProgram {
    public static final boolean ENABLED = Boolean.getBoolean("aco.measure.providerPayloadProgram");
    public static final boolean TRACE = Boolean.getBoolean("aco.measure.materialGateTrace");
    private static final LongAdder offers = new LongAdder();
    private static final LongAdder applied = new LongAdder();
    private static final LongAdder dense = new LongAdder();
    private static final LongAdder continuation = new LongAdder();
    private final GenericStack[] slots;
    private final GenericStack[] inputs;
    private final BitSet chemicalRows;
    private final BitSet chemicalInputs;
    private final KeyCounter fixedOriginal;

    private ProviderPayloadProgram(GenericStack[] slots, GenericStack[] inputs, BitSet chemicalRows,
            BitSet chemicalInputs, KeyCounter fixedOriginal) {
        this.slots = slots;
        this.inputs = inputs;
        this.chemicalRows = chemicalRows;
        this.chemicalInputs = chemicalInputs;
        this.fixedOriginal = fixedOriginal;
    }

    public static void offered() { if (TRACE) record(offers); }

    private static void record(LongAdder counter) {
        counter.increment();
        long count = counter.sum();
        if ((count & (count - 1)) == 0)
            System.getLogger("ACO.ProviderPayload").log(System.Logger.Level.INFO, "ACO provider payload " + counts());
    }

    public static String counts() {
        return "sparseOffers=" + offers.sum() + " acceptedPrograms=" + applied.sum()
                + " denseEmissions=" + dense.sum() + " liveContinuations=" + continuation.sum();
    }

    public static boolean emitDense(KeyCounter[] payload, IPatternDetails.PatternInputSink sink) {
        if (!Owners.VERIFIED || !ACOConfig.enableKeyCounterEntryIteration()) return false;
        if (TRACE) record(dense);
        // A sink may replace a later counter or change this counter during its native iteration.
        for (var slot : payload) {
            var cursor = KeyCounterEntryIterator.forCrafting(slot);
            while (cursor.hasNext()) {
                var entry = cursor.next();
                sink.pushInput(entry.getKey(), entry.getLongValue());
            }
        }
        return true;
    }

    public static ProviderPayloadProgram compile(GenericStack[] sparse, KeyCounter[] payload) {
        if (payload == null || sparse == null || payload.length == 0 || (!Owners.VERIFIED && !PhysicalOwners.VERIFIED)
                || !ACOConfig.enableCountedProcessingTransfers()) return null;
        var totals = new HashMap<AEKey, Long>();
        BitSet chemicalRows = null;
        for (int i = 0; i < sparse.length; i++) {
            var slot = sparse[i];
            if (slot == null) continue;
            var key = slot.what();
            if (!fixedKey(key)) {
                if (!VerifiedChemicalKey.matchesPayload(key)) return null;
                if (chemicalRows == null) chemicalRows = new BitSet(sparse.length);
                chemicalRows.set(i);
            }
            long previous = totals.getOrDefault(key, 0L);
            if (slot.amount() <= 0 || slot.amount() > Long.MAX_VALUE - previous) return null;
            totals.put(key, previous + slot.amount());
        }
        if (totals.size() != payload.length) return null;
        var bindings = new GenericStack[payload.length];
        var chemicalInputs = chemicalRows == null ? null : new BitSet(payload.length);
        boolean certified = NativeEmptyGroup.certified();
        for (int i = 0; i < payload.length; ++i) {
            if (payload[i] == null || payload[i].getClass() != KeyCounter.class
                    || !((Object) payload[i] instanceof FilteredStockMerge.ExecutionIndex)
                    || !((Object) payload[i] instanceof FilteredStockMerge.Counter access)) return null;
            var groups = access.aco$storageGroups();
            if (groups.size() != 1) return null;
            Object group = groups.values().iterator().next();
            var records = UnorderedCraftingCandidates.unorderedRecords(group);
            if (!(records instanceof Singleton)
                    || records.getClass().getSuperclass() != it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap.class
                    || !(records instanceof Object2LongMap<?> map) || map.size() != 1) return null;
            var entry = map.object2LongEntrySet().iterator().next();
            if (!(entry.getKey() instanceof AEKey key)) return null;
            if (!fixedKey(key)) {
                if (chemicalInputs == null || !VerifiedChemicalKey.matchesPayload(key)) return null;
                chemicalInputs.set(i);
            } else if (certified && !NativeEmptyGroup.matches(group, records)) certified = false;
            var required = totals.remove(key);
            if (required == null || entry.getLongValue() != required.longValue()
                    || !groups.containsKey(key.getPrimaryKey())) return null;
            bindings[i] = new GenericStack(key, required);
        }
        if (chemicalInputs != null && chemicalInputs.cardinality() == payload.length) return null;
        // Only the immutable rows can use this prepared starting balance. Chemical keys expose a
        // mutable stack, so their starting balance must be copied from each actual payload.
        // Certified groups are filled from bindings before any push; any failure keeps the copy.
        KeyCounter original = certified ? NativeEmptyGroup.snapshot(bindings, chemicalInputs) : null;
        if (original == null) {
            original = new KeyCounter();
            for (int i = 0; i < payload.length; i++) {
                if (chemicalInputs == null || !chemicalInputs.get(i)) original.addAll(payload[i]);
            }
        }
        return new ProviderPayloadProgram(sparse.clone(), bindings, chemicalRows, chemicalInputs, original);
    }

    private static boolean fixedKey(AEKey key) {
        return key instanceof AEItemKey || key instanceof AEFluidKey fluid && !fluid.hasTag();
    }

    public static ProviderPayloadProgram physicalSingle(GenericStack[] rows, KeyCounter[] payload) {
        return compile(rows, payload);
    }

    public boolean matches(KeyCounter[] payload) {
        if (inputs.length != payload.length || !ACOConfig.enableCountedProcessingTransfers()) return false;
        for (int i = 0; i < inputs.length; ++i) {
            var expected = inputs[i];
            boolean chemical = chemicalInputs != null && chemicalInputs.get(i);
            if (chemical && !VerifiedChemicalKey.matchesPayload(expected.what())) return false;
            if (payload[i] == null || payload[i].getClass() != KeyCounter.class
                    || !((Object) payload[i] instanceof FilteredStockMerge.Counter access)) return false;
            var groups = access.aco$storageGroups();
            if (groups.size() != 1) return false;
            var group = groups.get(expected.what().getPrimaryKey());
            var records = group == null ? null : UnorderedCraftingCandidates.unorderedRecords(group);
            if (!(records instanceof Singleton row) || !OrderedItemExtraction.stockClass(records)) return false;
            if (!row.aco$isOnlyPayloadEntry(expected.what(), expected.amount())
                    && (!chemical || !matchesChemicalRow((Object2LongOpenHashMap<?>) records, expected))) return false;
        }
        return true;
    }

    private static boolean matchesChemicalRow(Object2LongOpenHashMap<?> records, GenericStack expected) {
        if (records.size() != 1) return false;
        var entry = records.object2LongEntrySet().fastIterator().next();
        return entry.getLongValue() == expected.amount() && entry.getKey() instanceof AEKey live
                && VerifiedChemicalKey.matchesPayload(live) && live.getPrimaryKey() == expected.what().getPrimaryKey();
    }

    public interface Singleton {
        boolean aco$isOnlyPayloadEntry(AEKey key, long count);
    }

    private static final class PhysicalOwners {
        static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                return NativeStockCounterAccess.hasPinnedOpenHashTable()
                        && com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners.matchesPhysical("appeng.crafting.pattern.AEProcessingPattern",
                                Set.of("ae2_crafting_optimizer.mixins.json:SparseProviderInputCopyMixin"),
                                Set.of("ae2_crafting_optimizer.mixins.json:NativeProcessingPatternCountedMemoMixin",
                                        "ae2_crafting_optimizer.mixins.json:SparseProviderInputCopyMixin",
                                        "extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin"))
                        && only("appeng.api.crafting.IPatternDetails", Set.of())
                        && only("appeng.api.stacks.GenericStack", Set.of())
                        && only("appeng.api.stacks.KeyCounter", Set.of("NativeKeyCounterStockMixin",
                                "KeyCounterExecutionIndexMixin", "KeyCounterEntryIterationMixin", "ProcessingInputLookupMixin",
                                "KeyCounterBigIntegerSidecarLifecycleMixin", "KeyCounterCalculationIndexMixin"))
                        && only("appeng.api.stacks.VariantCounter", Set.of("NativeVariantCounterStockMixin"))
                        && only("appeng.api.stacks.VariantCounter$UnorderedVariantMap", Set.of("SparseProviderRecordCopyMixin"))
                        && only("appeng.api.stacks.AEKey2LongMap$OpenHashMap", Set.of("UnorderedCraftingCandidatesMixin"))
                        && only("appeng.api.stacks.AEItemKey", Set.of("ThunderboltReturnItemKeyInvoker"))
                        && only("appeng.api.stacks.AEFluidKey", Set.of())
                        && only("it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap", Set.of())
                        && only("it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap", Set.of());
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }

        private static boolean only(String target, Set<String> allowed) {
            var ids = new java.util.HashSet<String>();
            for (var name : allowed) ids.add("ae2_crafting_optimizer.mixins.json:" + name);
            return com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners.matchesPhysical(target, Set.of(), ids);
        }
    }

    private static final class Owners {
        static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                return NativeStockCounterAccess.hasPinnedOpenHashTable()
                        && AppliedMixinOwners.matches("appeng.crafting.pattern.AEProcessingPattern",
                                Set.of("ae2_crafting_optimizer.mixins.json:SparseProviderInputCopyMixin"),
                                Set.of("ae2_crafting_optimizer.mixins.json:NativeProcessingPatternCountedMemoMixin",
                                        "ae2_crafting_optimizer.mixins.json:SparseProviderInputCopyMixin",
                                        "extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin"))
                        && only("appeng.api.crafting.IPatternDetails", Set.of())
                        && only("appeng.api.stacks.GenericStack", Set.of())
                        && only("appeng.api.stacks.KeyCounter", Set.of("NativeKeyCounterStockMixin",
                                "KeyCounterExecutionIndexMixin", "KeyCounterEntryIterationMixin", "ProcessingInputLookupMixin",
                                "KeyCounterBigIntegerSidecarLifecycleMixin", "KeyCounterCalculationIndexMixin"))
                        && only("appeng.api.stacks.VariantCounter", Set.of("NativeVariantCounterStockMixin"))
                        && only("appeng.api.stacks.VariantCounter$UnorderedVariantMap", Set.of("SparseProviderRecordCopyMixin"))
                        && only("appeng.api.stacks.AEKey2LongMap$OpenHashMap", Set.of("UnorderedCraftingCandidatesMixin"))
                        && only("appeng.api.stacks.AEItemKey", Set.of("ThunderboltReturnItemKeyInvoker"))
                        && only("appeng.api.stacks.AEFluidKey", Set.of())
                        && only("it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap", Set.of())
                        && only("it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap", Set.of());
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }

        private static boolean only(String target, Set<String> allowed) {
            var ids = new java.util.HashSet<String>();
            for (var name : allowed) ids.add("ae2_crafting_optimizer.mixins.json:" + name);
            return AppliedMixinOwners.matches(target, Set.of(), ids);
        }
    }

    public void emit(GenericStack[] sparse, KeyCounter[] payload, IPatternDetails.PatternInputSink sink) {
        if (TRACE) record(applied);
        KeyCounter chemicalStock = null;
        if (chemicalInputs != null) {
            chemicalStock = new KeyCounter();
            for (int i = chemicalInputs.nextSetBit(0); i >= 0; i = chemicalInputs.nextSetBit(i + 1)) {
                chemicalStock.addAll(payload[i]);
            }
        }
        for (int i = 0; i < sparse.length; ++i) {
            var row = sparse[i];
            if (row != slots[i]) {
                resume(sparse, i, false, chemicalStock, sink);
                return;
            }
            if (row == null) continue;
            boolean chemical = chemicalRows != null && chemicalRows.get(i);
            if (chemical) emitNativeRow(chemicalStock, row, sink);
            else sink.pushInput(row.what(), row.amount());
            // A sink can reload configuration, change the sparse slots or reenter another provider.
            // The native counter consults its execution index after, not before, the sink.
            if (!ACOConfig.enableCountedProcessingTransfers()) {
                // A chemical row has already been debited by the native operation.
                resume(sparse, chemical ? i + 1 : i, !chemical, chemicalStock, sink);
                return;
            }
        }
    }

    // Created and checked in compile only, before any push; continuations never reflect.
    private static final class NativeEmptyGroup {
        private static final Class<?> GROUP;
        private static final Class<?> RECORDS;
        private static final java.lang.invoke.MethodHandle NEW;

        static {
            Class<?> group = null, records = null;
            java.lang.invoke.MethodHandle created = null;
            try {
                var type = Class.forName("appeng.api.stacks.VariantCounter$UnorderedVariantMap", false,
                        KeyCounter.class.getClassLoader());
                var constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                var handle = java.lang.invoke.MethodHandles.lookup().unreflectConstructor(constructor)
                        .asType(java.lang.invoke.MethodType.methodType(Object.class));
                Object probe = handle.invoke();
                var map = UnorderedCraftingCandidates.unorderedRecords(probe);
                if (probe.getClass() == type && map instanceof Singleton && map instanceof Object2LongMap<?> m
                        && m.isEmpty() && map.getClass().getSuperclass() == Object2LongOpenHashMap.class) {
                    group = type;
                    records = map.getClass();
                    created = handle;
                }
            } catch (VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable unavailable) { /* keep the prepared copy */ }
            GROUP = group;
            RECORDS = records;
            NEW = created;
        }

        static boolean certified() { return NEW != null; }

        static boolean matches(Object group, Object records) {
            return NEW != null && group.getClass() == GROUP && records.getClass() == RECORDS;
        }

        // Former fixedOriginal in payload order; null means use the former copy.
        @SuppressWarnings("unchecked")
        static KeyCounter snapshot(GenericStack[] bindings, BitSet chemicalInputs) {
            var counter = new KeyCounter();
            var groups = (java.util.Map<Object, Object>) (java.util.Map<?, ?>)
                    ((FilteredStockMerge.Counter) (Object) counter).aco$storageGroups();
            try {
                for (int i = 0; i < bindings.length; ++i) {
                    if (chemicalInputs != null && chemicalInputs.get(i)) continue;
                    var key = bindings[i].what();
                    Object primary = key.getPrimaryKey();
                    Object group = groups.get(primary);
                    if (group == null) {
                        group = NEW.invoke();
                        var fresh = UnorderedCraftingCandidates.unorderedRecords(group);
                        if (group.getClass() != GROUP || fresh == null || fresh.getClass() != RECORDS
                                || !(fresh instanceof Object2LongMap<?> empty) || !empty.isEmpty()) return null;
                        groups.put(primary, group);
                    }
                    var records = (Object2LongMap<AEKey>) UnorderedCraftingCandidates.unorderedRecords(group);
                    long amount = bindings[i].amount();
                    if (records.defaultReturnValue() == 0 && (key instanceof AEItemKey item && !item.hasTag()
                            || key instanceof AEFluidKey fluid && !fluid.hasTag())) {
                        // Only positive rows enter this private snapshot, so zero denotes an absent binding.
                        if (records.putIfAbsent(key, amount) != 0) return null;
                    } else {
                        if (records.containsKey(key)) return null;
                        records.put(key, amount);
                    }
                }
            } catch (VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable unavailable) { return null; }
            return counter;
        }
    }

    private void resume(GenericStack[] sparse, int at, boolean sentCurrent, KeyCounter chemicalStock,
            IPatternDetails.PatternInputSink sink) {
        if (TRACE) record(continuation);
        var remaining = chemicalStock == null ? new KeyCounter() : chemicalStock;
        remaining.addAll(fixedOriginal);
        // Prefix debits already occurred with the native execution index active. Reconstruct
        // them directly in the private unordered groups without repeating getFuzzySearchMaxValue.
        var groups = ((FilteredStockMerge.Counter) (Object) remaining).aco$storageGroups();
        for (int i = 0; i < at; ++i) {
            var prior = slots[i];
            if (prior == null || chemicalRows != null && chemicalRows.get(i)) continue;
            @SuppressWarnings("unchecked")
            var map = (Object2LongMap<AEKey>) UnorderedCraftingCandidates.unorderedRecords(
                    groups.get(prior.what().getPrimaryKey()));
            map.put(prior.what(), map.getLong(prior.what()) - prior.amount());
        }
        if (sentCurrent) {
            var sent = slots[at++];
            remaining.remove(sent.what(), sent.amount());
        }
        for (int i = at; i < sparse.length; ++i) {
            var live = sparse[i];
            if (live != null) emitNativeRow(remaining, live, sink);
        }
    }

    private static void emitNativeRow(KeyCounter remaining, GenericStack row, IPatternDetails.PatternInputSink sink) {
        var key = row.what();
        long amount = row.amount();
        long available = remaining.get(key);
        if (available < amount) throw new RuntimeException("Expected at least %d of %s when pushing pattern, but only %d available"
                .formatted(amount, key, available));
        sink.pushInput(key, amount);
        remaining.remove(key, amount);
    }
}
