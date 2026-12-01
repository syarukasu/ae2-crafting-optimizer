package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Map;
import java.util.Set;

/** Certificates for the native side-effect-free old-row lookup on unordered groups. */
public final class NativePositiveLookup {
    private static final String MERGED = "org.spongepowered.asm.mixin.transformer.meta.MixinMerged";
    private static final String GROUP = "appeng.api.stacks.VariantCounter$UnorderedVariantMap";
    private static final String TABLE = "appeng.api.stacks.AEKey2LongMap$OpenHashMap";
    private static final boolean CERTIFIED = certified();
    private final Reference2ObjectMap<?, ?> groups;

    private NativePositiveLookup(Reference2ObjectMap<?, ?> groups) { this.groups = groups; }

    public static NativePositiveLookup bind(KeyCounter current, Object2LongMap<AEKey> old) {
        if (!CERTIFIED || current.getClass() != KeyCounter.class || old.getClass() != Object2LongOpenHashMap.class
                || old.size() < 32 || !((Object) current instanceof FilteredStockMerge.Counter counter)) return null;
        var groups = counter.aco$storageGroups();
        return groups.getClass() == Reference2ObjectOpenHashMap.class ? new NativePositiveLookup(groups) : null;
    }

    public static boolean pureFlatKey(AEKey key) {
        return key != null && (key.getClass() == AEItemKey.class
                || key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag() || VerifiedChemicalKey.matches(key));
    }

    public boolean recordable(AEKey key) {
        return key != null && (key.getClass() == AEItemKey.class
                || key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag()) && unordered(key);
    }

    public boolean opaque(AEKey key) {
        if (key == null) return true;
        if (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag()
                || VerifiedChemicalKey.matches(key)) return !unordered(key);
        return true;
    }

    private boolean unordered(AEKey key) {
        Object group = groups.get(key.getPrimaryKey());
        return group != null && group.getClass().getName().equals(GROUP)
                && group.getClass().getClassLoader() == KeyCounter.class.getClassLoader();
    }

    private static boolean certified() {
        try {
            var loader = KeyCounter.class.getClassLoader();
            return OpenTablePort.available() && NativeStockCounterAccess.hasPinnedOpenHashTable()
                    && StorageWatcherSparseProof.matches(loader, Map.of(
                            "appeng.me.service.StorageService", "b45c1a905dc209ce7b786555f6b22397e746fd0957f364cb7598460a0461a3a7",
                            "appeng.me.helpers.InterestManager", "c1032d8fe2446055b2158969224f1b32a9b7309e4e46101f6553b0a53e1fa440"))
                    && OrderedStockOwners.knownMethodOwners(appeng.me.service.StorageService.class, Set.of(
                            "aco:StorageServiceCraftingPlanGenerationMixin", "aco:StorageServiceWatcherHistoryMixin",
                            "aco:StorageServiceLevelEmitterContinuationMixin"), "aco:StorageServiceLevelEmitterContinuationMixin", MERGED)
                    && OrderedStockOwners.knownMethodOwners(appeng.me.helpers.InterestManager.class, Set.of(), null, MERGED)
                    && StorageWatcherSparseProof.matches(loader, Map.of(
                            "it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap$MapIterator", "fc971ff8ee6dba08e12aed899d529c6e80f95067163aa4c437a4e92b9dea76b6",
                            "it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap$KeyIterator", "02130fba1bbdec1d476b46f24d43fe155e3766891de2cdcdb812883f3e9ab335"))
                    && StorageWatcherSparseProof.matches(loader, Map.of(
                            KeyCounter.class.getName(), "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66",
                            "appeng.api.stacks.VariantCounter", "b4284a2f46dd3f88ca2ed97ef6da1ccd14562c014aea3188733ddfa80ad99dbe",
                            GROUP, "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e",
                            TABLE, "84f4990858340b8bb4e93ad656e075cbf09e23b7a853c7effd07187078c0644a",
                            AEItemKey.class.getName(), "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1",
                            AEFluidKey.class.getName(), "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b"))
                    && OrderedStockOwners.knownMethodOwners(KeyCounter.class, Set.of("aco:KeyCounterExecutionIndexMixin",
                            "aco:KeyCounterCalculationIndexMixin", "aco:KeyCounterEntryIterationMixin", "aco:NativeKeyCounterStockMixin",
                            "aco:ProcessingInputLookupMixin", "aco:KeyCounterBigIntegerSidecarLifecycleMixin"), "aco:NativeKeyCounterStockMixin", MERGED)
                    && OrderedStockOwners.knownMethodOwners(Class.forName("appeng.api.stacks.VariantCounter", false, loader), Set.of("aco:NativeVariantCounterStockMixin"), null, MERGED)
                    && OrderedStockOwners.knownMethodOwners(Class.forName(GROUP, false, loader), Set.of("aco:SparseProviderRecordCopyMixin"), null, MERGED)
                    && OrderedStockOwners.knownMethodOwners(Class.forName(TABLE, false, loader), Set.of("aco:UnorderedCraftingCandidatesMixin"), null, MERGED)
                    && OrderedStockOwners.knownMethodOwners(AEItemKey.class, Set.of(), null, MERGED)
                    && OrderedStockOwners.knownMethodOwners(AEFluidKey.class, Set.of(), null, MERGED);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return false; }
    }
}
