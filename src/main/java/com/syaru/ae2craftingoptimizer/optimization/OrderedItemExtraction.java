package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess.FixedTake;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.world.level.Level;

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

        default FixedTake aco$takeFixedProcessingInput(KeyCounter stock, ProcessingExecutionProgram.Slot slot, Level level) {
            return null;
        }

        default AEKey aco$unchangedFluidRoundTrip(AEFluidKey key, long amount) { return null; }

        /** Positive-remainder partial extract only; anything else returns NOT_HANDLED without writing. */
        default long aco$takePartialExtract(AEKey key, long amount) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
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

    /** A debit and refund would keep the same physical key and slot, with no table resize. */
    public static AEKey unchangedFluidRoundTrip(Reference2ObjectMap<Object, ?> groups, AEFluidKey key, long debit) {
        if (groups.getClass() != Reference2ObjectOpenHashMap.class || key.hasTag() || debit <= 0
                || !supportsFixedKey(key) || !CraftingMaterialFlowOwnership.orderedItemMutationConfirmed()
                || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()
                || !ACOConfig.enableCountedProcessingTransfers()) return null;
        var group = groups.get(key.getPrimaryKey());
        if (group == null) return null;
        var records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (!stockClass(records) || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()) return null;
        var table = (Object2LongOpenHashMap<?>) records;
        if (table.defaultReturnValue() != 0) return null;
        var keys = FixedItemHashPositions.keys(table);
        int index = FixedItemHashPositions.find(table, keys, -1, null, key);
        if (index < 0 || !(keys[index] instanceof AEFluidKey actual) || actual.hasTag()) return null;
        var values = FixedItemHashPositions.valuesAt(table, keys, actual, index);
        return values != null && values[index] > debit ? actual : null;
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
        if (canWriteRow(table, key)) {
            long copies = FixedItemHashPositions.takePartial(table, key, hint, unit, maximum);
            if (copies != NativeCraftingExtractionAccess.NOT_HANDLED) return copies;
        }
        return takeFromCount(stock, key, unit, maximum, FixedItemHashPositions.read(table, key, hint));
    }

    /**
     * ListCraftingInventory.extract MODULATE: writes the same existing row only when the
     * remainder stays positive. Never falls back to stock.remove; no removal or resize.
     */
    public static long takePartialExtract(Reference2ObjectMap<Object, ?> groups, AEKey key, int hint, long amount) {
        if (amount <= 0 || groups.getClass() != Reference2ObjectOpenHashMap.class
                || (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class)
                || !supportsFixedKey(key)) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        Object group = groups.get(key.getPrimaryKey());
        if (group == null) return NativeCraftingExtractionAccess.NOT_HANDLED;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (records == null || !stockClass(records)
                || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()
                || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        var table = (Object2LongOpenHashMap<?>) records;
        if (!canWriteRow(table, key)) return NativeCraftingExtractionAccess.NOT_HANDLED;
        return FixedItemHashPositions.takePartial(table, key, hint, 1, amount);
    }

    /** The compiled native input admits only equality against this one declaration. */
    public static FixedTake takeFixedProcessingInput(Reference2ObjectMap<Object, ?> groups, KeyCounter stock,
            ProcessingExecutionProgram.Slot slot, Level level) {
        var definition = slot.template();
        var key = definition.what();
        long unit = definition.amount();
        long maximum = slot.copies();
        boolean stableKey = key instanceof AEItemKey || key instanceof AEFluidKey;
        if (groups.getClass() != Reference2ObjectOpenHashMap.class
                || !(stableKey || VerifiedChemicalKey.matchesPayload(key)) || !supportsFixedKey(key)
                || !ProcessingExecutionProgram.ownsFixedInput(slot.input())
                || unit <= 0 || maximum <= 0 || maximum > Long.MAX_VALUE / unit) return null;
        Object group = groups.get(key.getPrimaryKey());
        if (group == null) return FixedTake.MISSING;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (!stockClass(records) || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()
                || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) return null;
        var table = (Object2LongOpenHashMap<?>) records;
        Object[] keys = FixedItemHashPositions.keys(table);
        var hint = stableKey ? slot.rowHint() : null;
        int pos = FixedItemHashPositions.find(table, keys, hint == null ? -1 : hint.position(),
                hint == null ? null : hint.representative(), key);
        if (pos == FixedItemHashPositions.ABSENT) return FixedTake.MISSING;
        if (pos < 0 || !(keys[pos] instanceof AEKey actual) || actual.getClass() != key.getClass()) return null;
        boolean directChemical = !stableKey && VerifiedChemicalKey.matchesDirectDebit(actual);
        if (!stableKey && !directChemical && !VerifiedChemicalKey.matchesPayload(actual)) return null;
        boolean direct = canWriteRow(table, actual, directChemical) && table.defaultReturnValue() == 0;
        long[] values = FixedItemHashPositions.valuesAt(table, keys, actual, pos);
        if (values == null || values[pos] < 0) return null;
        long stored = values[pos];
        // The pinned validator compares this exact declaration to the selected row. For
        // immutable native keys, the probe (or its still-identical hint) already did that.
        if ((!direct || !stableKey) && !slot.input().isValid(actual, level)) return FixedTake.MISSING;
        if (stableKey) slot.rememberRow(actual, pos);
        long copies = Math.min(maximum, stored / unit);
        long debit = copies * unit;
        if (debit > 0) {
            if (direct && debit < stored) values[pos] = stored - debit;
            else if (debit < stored) stock.remove(actual, debit);
            else if (direct && stableKey && FixedItemHashPositions.removeResolved(table, pos)) {
                // Native fastutil removes and rehashes this same table. The caller still
                // owns the single stock notification after the primary group is removed.
                if (table.isEmpty()) groups.remove(actual.getPrimaryKey());
            } else stock.remove(actual);
        }
        return new FixedTake(actual, copies);
    }

    private static boolean canWriteRow(Object2LongOpenHashMap<?> table, AEKey key) {
        return canWriteRow(table, key, false);
    }

    private static boolean canWriteRow(Object2LongOpenHashMap<?> table, AEKey key, boolean verifiedChemical) {
        return (key instanceof AEItemKey item && !item.hasTag() || key instanceof AEFluidKey fluid && !fluid.hasTag()
                    || verifiedChemical)
                && table.getClass().getClassLoader() == KeyCounter.class.getClassLoader()
                && ACOConfig.enableCountedProcessingTransfers()
                && CraftingMaterialFlowOwnership.orderedItemMutationConfirmed();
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
