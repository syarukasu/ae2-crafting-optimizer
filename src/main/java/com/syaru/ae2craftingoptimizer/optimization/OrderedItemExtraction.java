package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

/** A single live read at the ordinary CPU's SIMULATE/MODULATE boundary. */
public final class OrderedItemExtraction {
    private OrderedItemExtraction() {}

    public interface Source {
        long aco$liveUnorderedItemCount(AEItemKey key);

        default long aco$takeOrderedItem(KeyCounter stock, AEItemKey key, long unit, long maximum) {
            return takeFromCount(stock, key, unit, maximum, aco$liveUnorderedItemCount(key));
        }

        default long aco$takeOrderedTemplates(KeyCounter stock, AEKey key, long unit, long maximum) {
            return key instanceof AEItemKey item ? aco$takeOrderedItem(stock, item, unit, maximum)
                    : NativeCraftingExtractionAccess.NOT_HANDLED;
        }
    }

    public static boolean supportsFixedKey(AEKey key) {
        if (key instanceof AEItemKey && key.getClass() == AEItemKey.class) {
            return CraftingMaterialFlowOwnership.orderedItemKeyConfirmed();
        }
        if (key instanceof AEFluidKey fluid && key.getClass() == AEFluidKey.class) {
            return !fluid.hasTag() && CraftingMaterialFlowOwnership.orderedFluidKeyConfirmed();
        }
        return VerifiedChemicalKey.matches(key) && CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed();
    }

    public static long read(Reference2ObjectMap<Object, ?> groups, AEItemKey key) {
        return read(groups, key, -1);
    }

    public static boolean stockClass(Object records) {
        return records instanceof Object2LongOpenHashMap<?> table && table.getClass().getSuperclass() == Object2LongOpenHashMap.class
                && "appeng.api.stacks.AEKey2LongMap$OpenHashMap".equals(table.getClass().getName());
    }

    public static long read(Reference2ObjectMap<Object, ?> groups, AEItemKey key, int hint) {
        if (groups.getClass() != Reference2ObjectOpenHashMap.class || !CraftingMaterialFlowOwnership.orderedItemKeyConfirmed()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        Object group = groups.get(key.getPrimaryKey());
        if (group == null) return 0;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        // A fuzzy tree can call foreign comparators. CRF's compact map can store entries outside fastutil.
        if (!stockClass(records) || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        return FixedItemHashPositions.read((Object2LongOpenHashMap<?>) records, key, hint);
    }

    public static long take(Reference2ObjectMap<Object, ?> groups, KeyCounter stock,
                            AEKey key, int hint, long unit, long maximum) {
        if (groups.getClass() != Reference2ObjectOpenHashMap.class
                || !supportsFixedKey(key)) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        Object group = groups.get(key.getPrimaryKey());
        if (group == null) return 0;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (records == null) {
            return takeFromCount(stock, key, unit, maximum, NativeSortedCraftingRows.quantity(group, key));
        }
        if (!stockClass(records) || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        var table = (Object2LongOpenHashMap<?>) records;
        // With the existing-group redirect enabled, native remove(amount) also bypasses
        // the item durability hook and adds a negative amount to the same existing row.
        if (key instanceof AEItemKey item && !item.hasTag()
                && records.getClass().getClassLoader() == KeyCounter.class.getClassLoader()
                && ACOConfig.enableCountedProcessingTransfers()
                && CraftingMaterialFlowOwnership.orderedItemMutationConfirmed()) {
            long copies = FixedItemHashPositions.takePartial(table, key, hint, unit, maximum);
            if (copies != NativeCraftingExtractionAccess.NOT_HANDLED) return copies;
        }
        return takeFromCount(stock, key, unit, maximum, FixedItemHashPositions.read(table, key, hint));
    }

    /** The ordinary long mutation. The caller owns the single inventory listener notification. */
    public static long takeFromCount(KeyCounter stock, AEKey key, long unit, long maximum, long stored) {
        if (stored < 0 || unit <= 0 || maximum <= 0) return NativeCraftingExtractionAccess.NOT_HANDLED;
        long fullTemplates = Math.min(maximum, stored / unit);
        if (fullTemplates == 0) return 0;
        long extracted = fullTemplates * unit;
        if (extracted < stored) stock.remove(key, extracted);
        else stock.remove(key);
        return fullTemplates;
    }
}
