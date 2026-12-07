package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixins;

/** Copies eligible native primary groups at their original positions in a filtered listing. */
public final class FilteredStockMerge {
    public static boolean nativeOwners() { return Owners.CONFIRMED; }

    /** The same live ordering without the native transform and concatenation iterators. */
    public static Iterator<Object2LongMap.Entry<AEKey>> orderedEntries(KeyCounter counter) {
        if (counter.getClass() == KeyCounter.class && OrderedExecutionFeatures.storage() && nativeOwners()) {
            return NativeStockCounterAccess.storedEntries(counter);
        }
        return counter.iterator();
    }

    private static final class Owners {
        private static final boolean CONFIRMED = confirm();

        private static boolean confirm() {
            try {
                return only("appeng.me.storage.MEInventoryHandler",
                        Set.of("FilteredStorageGroupMergeMixin", "StorageBusPublicationMixin", "InfinityBusDeltaMixin"))
                        && only("appeng.parts.storagebus.StorageBusPart$StorageBusInventory", Set.of())
                        && only("appeng.api.stacks.KeyCounter", Set.of("KeyCounterExecutionIndexMixin",
                                "KeyCounterCalculationIndexMixin", "ProcessingInputLookupMixin", "NativeKeyCounterStockMixin",
                                "KeyCounterEntryIterationMixin", "KeyCounterBigIntegerSidecarLifecycleMixin"))
                        && only("appeng.api.stacks.VariantCounter", Set.of("NativeVariantCounterStockMixin"))
                        && only("appeng.api.stacks.VariantCounter$UnorderedVariantMap", Set.of("SparseProviderRecordCopyMixin"))
                        && only("appeng.api.stacks.AEKey2LongMap$OpenHashMap", Set.of("UnorderedCraftingCandidatesMixin"))
                        && only("appeng.api.stacks.AEItemKey", Set.of("ThunderboltReturnItemKeyInvoker"))
                        && only("appeng.api.stacks.AEFluidKey", Set.of())
                        && only("it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap", Set.of())
                        && only("it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap", Set.of())
                        && only("appeng.util.prioritylist.IPartitionList", Set.of())
                        && only("appeng.util.prioritylist.DefaultPriorityList", Set.of());
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }

        private static boolean only(String target, Set<String> allowed) {
            return Mixins.getMixinsForClass(target).stream().allMatch(mixin -> {
                var name = mixin.getClassName();
                return mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                        && allowed.contains(name.substring(name.lastIndexOf('.') + 1));
            });
        }
    }
    public interface Counter {
        Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> aco$storageGroups();
    }
    public interface ExecutionIndex {}
    public interface Group {
        Records aco$plainListingRecords();
    }
    public interface Records {
        int aco$addSoleListedKey(Object primary, Records destination, int hint);
        boolean aco$addIntoExistingPrimary(AEKey key, long amount);

        default int aco$planExistingPrimaryAdd(AEKey key) { return -1; }
        default void aco$commitExistingPrimaryAdd(int slot, AEKey key, long amount) {
            throw new UnsupportedOperationException();
        }

        default boolean aco$projectResidentRow(AEKey key, int mixedHash, long amount, boolean wide) { return false; }
    }

    // A hint never constitutes proof: a freshly collected counter can contain different keys.
    private int[] slots = new int[64];

    public boolean merge(KeyCounter listed, KeyCounter target, BooleanSupplier allPass, Predicate<AEKey> canExtract) {
        if (listed == target || listed.getClass() != KeyCounter.class || target.getClass() != KeyCounter.class
                || !((Object) target instanceof ExecutionIndex) || !((Object) listed instanceof Counter source)
                || !((Object) target instanceof Counter sink)) return false;
        var input = source.aco$storageGroups();
        var output = sink.aco$storageGroups();
        if (input.getClass() != Reference2ObjectOpenHashMap.class || output.getClass() != Reference2ObjectOpenHashMap.class
                || input.size() < 32) return false;
        mergeGroups(input, output, allPass, canExtract, target::add);
        return true;
    }

    public void mergeGroups(Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> input,
            Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> output,
            BooleanSupplier allPass, Predicate<AEKey> canExtract, ObjLongConsumer<AEKey> add) {
        int count = input.size();
        if (slots.length < count) slots = Arrays.copyOf(slots, count);
        // The native fast key/value entry iterator shares the values iterator's MapIterator order.
        var groups = Reference2ObjectMaps.fastIterator(input);
        int index = 0;
        while (groups.hasNext()) {
            var group = groups.next();
            var rows = group.getValue();
            Object primary = group.getKey();
            if (allPass.getAsBoolean() && index < slots.length && rows instanceof Group source
                    && output.get(primary) instanceof Group dest) {
                Records from = source.aco$plainListingRecords();
                Records to = dest.aco$plainListingRecords();
                if (isNativeRecord(from) && isNativeRecord(to)) {
                    int slot = from.aco$addSoleListedKey(primary, to, slots[index]);
                    if (slot >= 0) {
                        slots[index++] = slot;
                        continue;
                    }
                }
            }
            index++;
            for (var row : rows) {
                if (canExtract.test(row.getKey())) add.accept(row.getKey(), row.getLongValue());
            }
        }
    }

    static boolean isNativeRecord(Records records) {
        return records != null && records.getClass().getSuperclass() == Object2LongOpenHashMap.class
                && records.getClass().getClassLoader() == KeyCounter.class.getClassLoader()
                && records.getClass().getName().equals("appeng.api.stacks.AEKey2LongMap$OpenHashMap");
    }
}
