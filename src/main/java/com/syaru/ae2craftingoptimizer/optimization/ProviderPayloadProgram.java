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
import java.util.IdentityHashMap;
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
    private final KeyCounter original;

    private ProviderPayloadProgram(GenericStack[] slots, GenericStack[] inputs, KeyCounter original) {
        this.slots = slots;
        this.inputs = inputs;
        this.original = original;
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
        if (payload.length == 0 || !Owners.VERIFIED
                || !ACOConfig.enableCountedProcessingTransfers()) return null;
        var totals = new IdentityHashMap<AEKey, Long>();
        for (var slot : sparse) {
            if (slot == null) continue;
            var key = slot.what();
            if (!(key instanceof AEItemKey) && !(key instanceof AEFluidKey fluid && !fluid.hasTag())) return null;
            long previous = totals.getOrDefault(key, 0L);
            if (slot.amount() <= 0 || slot.amount() > Long.MAX_VALUE - previous) return null;
            totals.put(key, previous + slot.amount());
        }
        if (totals.size() != payload.length) return null;
        var bindings = new GenericStack[payload.length];
        for (int i = 0; i < payload.length; ++i) {
            if (!((Object) payload[i] instanceof FilteredStockMerge.ExecutionIndex)
                    || !((Object) payload[i] instanceof FilteredStockMerge.Counter access)) return null;
            var groups = access.aco$storageGroups();
            if (groups.size() != 1) return null;
            var records = UnorderedCraftingCandidates.unorderedRecords(groups.values().iterator().next());
            if (!(records instanceof Object2LongMap<?> map) || map.size() != 1) return null;
            var entry = map.object2LongEntrySet().iterator().next();
            if (!(entry.getKey() instanceof AEKey key)) return null;
            var required = totals.remove(key);
            if (required == null || entry.getLongValue() != required.longValue()
                    || !groups.containsKey(key.getPrimaryKey())) return null;
            bindings[i] = new GenericStack(key, required);
        }
        // A native snapshot preserves per-primary storage, representatives and all signed quantities
        // for the exception/reentry continuation without retaining anyone's live payload counters.
        var original = new KeyCounter();
        for (var source : payload) original.addAll(source);
        return new ProviderPayloadProgram(sparse.clone(), bindings, original);
    }

    public static ProviderPayloadProgram physicalSingle(GenericStack[] rows, KeyCounter[] payload) {
        if ((!Owners.VERIFIED && !PhysicalOwners.VERIFIED) || !ACOConfig.enableCountedProcessingTransfers() || rows == null || payload == null || payload.length != 1) {
            return null;
        }
        KeyCounter source = payload[0];
        if (source == null || !((Object) source instanceof FilteredStockMerge.ExecutionIndex) || !((Object) source instanceof FilteredStockMerge.Counter groupsView)) {
            return null;
        }
        java.util.Map<?, ?> groups = groupsView.aco$storageGroups();
        if (groups == null || groups.size() != 1) {
            return null;
        }
        Object groupValue = groups.values().iterator().next();
        Object records = UnorderedCraftingCandidates.unorderedRecords(groupValue);
        if (!(records instanceof ProviderPayloadProgram.Singleton) || !(records instanceof Object2LongMap<?> map) || map.size() != 1) {
            return null;
        }
        GenericStack declared = null;
        for (GenericStack row : rows) {
            if (row != null) {
                if (declared != null) {
                    return null;
                }
                declared = row;
            }
        }
        if (declared == null || declared.amount() <= 0L || !(declared.what() instanceof AEItemKey declaredKey)) {
            return null;
        }
        Object2LongMap.Entry<?> entry = map.object2LongEntrySet().iterator().next();
        if (!(entry.getKey() instanceof AEItemKey actual)) {
            return null;
        }
        long amount = entry.getLongValue();
        if (amount != declared.amount() || !declaredKey.equals(actual) || !groups.containsKey(actual.getPrimaryKey())) {
            return null;
        }
        GenericStack[] bindings = new GenericStack[]{new GenericStack(actual, amount)};
        KeyCounter pristine = new KeyCounter();
        pristine.addAll(source);
        return new ProviderPayloadProgram(rows.clone(), bindings, pristine);
    }

    public boolean matches(KeyCounter[] payload) {
        if (inputs.length != payload.length || !ACOConfig.enableCountedProcessingTransfers()) return false;
        for (int i = 0; i < inputs.length; ++i) {
            var expected = inputs[i];
            if (!((Object) payload[i] instanceof FilteredStockMerge.Counter access)) return false;
            var groups = access.aco$storageGroups();
            if (groups.size() != 1) return false;
            var group = groups.get(expected.what().getPrimaryKey());
            if (group == null || !(UnorderedCraftingCandidates.unorderedRecords(group) instanceof Singleton row)
                    || !row.aco$isOnlyPayloadEntry(expected.what(), expected.amount())) return false;
        }
        return true;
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

    public void emit(GenericStack[] sparse, IPatternDetails.PatternInputSink sink) {
        if (TRACE) record(applied);
        for (int i = 0; i < sparse.length; ++i) {
            var row = sparse[i];
            if (row != slots[i]) {
                resume(sparse, i, false, sink);
                return;
            }
            if (row == null) continue;
            sink.pushInput(row.what(), row.amount());
            // A sink can reload configuration, change the sparse slots or reenter another provider.
            // The native counter consults its execution index after, not before, the sink.
            if (!ACOConfig.enableCountedProcessingTransfers()) {
                resume(sparse, i, true, sink);
                return;
            }
        }
    }

    private void resume(GenericStack[] sparse, int at, boolean sentCurrent, IPatternDetails.PatternInputSink sink) {
        if (TRACE) record(continuation);
        var remaining = new KeyCounter();
        remaining.addAll(original);
        // Prefix debits already occurred with the native execution index active. Reconstruct
        // them directly in the private unordered groups without repeating getFuzzySearchMaxValue.
        var groups = ((FilteredStockMerge.Counter) (Object) remaining).aco$storageGroups();
        for (int i = 0; i < at; ++i) {
            var prior = slots[i];
            if (prior == null) continue;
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
            if (live == null) continue;
            long available = remaining.get(live.what());
            if (available < live.amount()) throw new RuntimeException(
                    "Expected at least %d of %s when pushing pattern, but only %d available"
                            .formatted(live.amount(), live.what(), available));
            sink.pushInput(live.what(), live.amount());
            remaining.remove(live.what(), live.amount());
        }
    }
}
