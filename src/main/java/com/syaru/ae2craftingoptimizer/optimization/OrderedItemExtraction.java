package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEItemKey;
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

        default long aco$takePartialUnorderedItem(AEItemKey key, long unit, long maximum) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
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

    public static long takePartial(Reference2ObjectMap<Object, ?> groups, AEItemKey key, long unit, long maximum) {
        // With the existing-group redirect enabled, native remove(amount) also bypasses
        // the item durability hook and adds a negative amount to the same existing row.
        if (groups.getClass() != Reference2ObjectOpenHashMap.class || key.hasTag()
                || !ACOConfig.enableCountedProcessingTransfers()
                || !CraftingMaterialFlowOwnership.orderedItemMutationConfirmed()
                || !CraftingMaterialFlowOwnership.orderedItemKeyConfirmed()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        Object group = groups.get(key.getPrimaryKey());
        if (group == null) return NativeCraftingExtractionAccess.NOT_HANDLED;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (!stockClass(records) || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()
                || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        return FixedItemHashPositions.takePartial((Object2LongOpenHashMap<?>) records, key, unit, maximum);
    }
}
