package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Map;
import java.util.Set;

/** Checks the registered, applied and transformed owners before bypassing a native quantity operation. */
final class ResidentStockOwners {
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    private static final String CELL = "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory";
    private static final Set<String> COUNTER = Set.of(ACO + "KeyCounterExecutionIndexMixin",
            ACO + "KeyCounterEntryIterationMixin", ACO + "KeyCounterBigIntegerSidecarLifecycleMixin",
            ACO + "KeyCounterCalculationIndexMixin", ACO + "NativeKeyCounterStockMixin", ACO + "ProcessingInputLookupMixin");
    private static final Set<String> CELL_OWNERS = Set.of(ACO + "ExtendedAePlusBigIntegerCellListingMixin",
            ACO + "ExtendedAePlusBigIntegerCellConsistencyMixin", ACO + "ExtendedAePlusBigIntegerCellInventoryAccessor");
    static final boolean PINNED = StorageWatcherSparseProof.matches(KeyCounter.class.getClassLoader(), Map.of(
            "appeng.api.stacks.KeyCounter", "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66",
            "appeng.api.stacks.VariantCounter", "b4284a2f46dd3f88ca2ed97ef6da1ccd14562c014aea3188733ddfa80ad99dbe",
            "appeng.api.stacks.VariantCounter$UnorderedVariantMap", "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e",
            "appeng.api.stacks.AEKey2LongMap$OpenHashMap", "84f4990858340b8bb4e93ad656e075cbf09e23b7a853c7effd07187078c0644a",
            CELL, "95f71c0423eeb2d721a1560fb0276068f74114c765e3e69bd4469b2a505d10d4",
            "it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap", "7c27b2384364ef62063bdedf3f3848def52f871e8001485c719a87898af0ed12"));
    private static final ClassValue<Boolean> KEY = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> key) {
            if (key == AEItemKey.class) {
                return StorageWatcherSparseProof.matches(key.getClassLoader(), Map.of(key.getName(),
                        "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1"))
                        && physical(key.getName(), Set.of(), Set.of(ACO + "ThunderboltReturnItemKeyInvoker"));
            }
            return key == AEFluidKey.class && StorageWatcherSparseProof.matches(key.getClassLoader(), Map.of(key.getName(),
                    "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b"))
                    && physical(key.getName(), Set.of(), Set.of());
        }
    };
    private static volatile boolean confirmed;

    static boolean mayRead(Class<?> cell) {
        if (!PINNED || !CELL.equals(cell.getName()) || cell.getClassLoader() != KeyCounter.class.getClassLoader()) return false;
        if (confirmed) return true;
        boolean ok = physical("appeng.api.stacks.KeyCounter", Set.of(ACO + "KeyCounterExecutionIndexMixin", ACO + "NativeKeyCounterStockMixin"), COUNTER)
                && physical("appeng.api.stacks.VariantCounter", Set.of(ACO + "NativeVariantCounterStockMixin"), Set.of(ACO + "NativeVariantCounterStockMixin"))
                && physical("appeng.api.stacks.VariantCounter$UnorderedVariantMap", Set.of(), Set.of(ACO + "SparseProviderRecordCopyMixin"))
                && physical("appeng.api.stacks.AEKey2LongMap$OpenHashMap", Set.of(ACO + "UnorderedCraftingCandidatesMixin"), Set.of(ACO + "UnorderedCraftingCandidatesMixin"))
                && physical("it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap", Set.of(), Set.of())
                && physical("it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap", Set.of(), Set.of())
                && physical("it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap", Set.of(), Set.of())
                && physical(CELL, Set.of(ACO + "ExtendedAePlusBigIntegerCellListingMixin"), CELL_OWNERS)
                && OrderedStockOwners.nativeRead(cell);
        // A first listing may predate the first unordered target record class load. Only cache success.
        if (ok) confirmed = true;
        return ok;
    }

    static boolean plainKey(Class<?> key) { return KEY.get(key); }

    private static boolean physical(String type, Set<String> required, Set<String> allowed) {
        return ScopedTransformOwners.matchesPhysical(type, required, allowed);
    }

    private ResidentStockOwners() {}
}
