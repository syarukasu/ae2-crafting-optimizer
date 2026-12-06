package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.InputTemplate;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess.FixedTake;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import com.syaru.ae2craftingoptimizer.optimization.OrderedItemExtraction;
import com.syaru.ae2craftingoptimizer.optimization.OrderedProcessingSlots;
import com.syaru.ae2craftingoptimizer.optimization.ProcessingExecutionProgram;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = KeyCounter.class, remap = false)
public abstract class KeyCounterEntryIterationMixin
        implements KeyCounterEntryIterator.SmallCounterAccess, CraftingExecutionTemplates.NativeFuzzyEntries,
        CraftingExecutionTemplates.PhysicalTemplates, OrderedItemExtraction.Source {
    // AE2's package-private VariantCounter implements Iterable<Entry<AEKey>>.
    @Shadow @Final private Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> lists;

    @Override
    public long aco$liveUnorderedItemCount(AEItemKey key) {
        int hint = this instanceof OrderedProcessingSlots.Lookup lookup ? lookup.aco$itemPosition() : -1;
        return OrderedItemExtraction.read(lists, key, hint);
    }

    @Override
    public long aco$takeOrderedItem(KeyCounter stock, AEItemKey key, long unit, long maximum) {
        return aco$takeOrderedTemplates(stock, key, unit, maximum);
    }

    @Override
    public long aco$takeOrderedTemplates(KeyCounter stock, AEKey key, long unit, long maximum) {
        int hint = this instanceof OrderedProcessingSlots.Lookup lookup ? lookup.aco$itemPosition() : -1;
        return OrderedItemExtraction.take(lists, stock, key, hint, unit, maximum);
    }

    @Override
    public long aco$takePartialExtract(AEKey key, long amount) {
        int hint = this instanceof OrderedProcessingSlots.Lookup lookup ? lookup.aco$itemPosition() : -1;
        return OrderedItemExtraction.takePartialExtract(lists, key, hint, amount);
    }

    @Override
    public FixedTake aco$takeFixedProcessingInput(KeyCounter stock, ProcessingExecutionProgram.Slot slot, Level level) {
        return OrderedItemExtraction.takeFixedProcessingInput(lists, stock, slot, level);
    }

    @Override
    public AEKey aco$unchangedFluidRoundTrip(AEFluidKey key, long amount) {
        return OrderedItemExtraction.unchangedFluidRoundTrip(lists, key, amount);
    }

    @Override
    public Iterator<Object2LongMap.Entry<AEKey>> aco$iterateSmallEntryGroups() {
        if (lists.isEmpty()) return Collections.emptyIterator();
        if (lists.size() == 1) return lists.values().iterator().next().iterator();
        return KeyCounterEntryIterator.trySmallGroups(lists);
    }

    @Override
    public Iterator<Object2LongMap.Entry<AEKey>> aco$iterateProviderAdmission() {
        if (!OrderedExecutionFeatures.crafting() || ((Object) this).getClass() != KeyCounter.class
                || lists.getClass() != Reference2ObjectOpenHashMap.class || lists.size() != 1
                || !NativeStockCounterAccess.hasPinnedOpenHashTable()
                || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) return null;
        Object records = UnorderedCraftingCandidates.unorderedRecords(lists.values().iterator().next());
        if (!OrderedItemExtraction.stockClass(records)
                || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()) return null;
        return records instanceof KeyCounterEntryIterator.AdmissionRows rows ? rows.aco$singleAdmissionEntry() : null;
    }

    @Override
    public Collection<Object2LongMap.Entry<AEKey>> aco$findFuzzyEntries(AEKey key) {
        return ((KeyCounter) (Object) this).findFuzzy(key, FuzzyMode.IGNORE_ALL);
    }

    @Override
    public List<AEKey> aco$readUnorderedCandidates(AEKey key) {
        if (((Object) this).getClass() != KeyCounter.class || lists.getClass() != Reference2ObjectOpenHashMap.class
                || !NativeStockCounterAccess.hasPinnedOpenHashTable() || !OrderedItemExtraction.supportsFixedKey(key)) {
            return null;
        }
        Object group = lists.get(key.getPrimaryKey());
        if (group == null) return null;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (!OrderedItemExtraction.stockClass(records) || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()
                || !(records instanceof UnorderedCraftingCandidates.Access access)
                || !CraftingMaterialFlowOwnership.directCandidateReadConfirmed()) return null;
        // The installed unordered findFuzzy returns precisely this entry set, regardless of fuzzy mode.
        return access.aco$unorderedCraftingKeys();
    }

    @Override
    public InputTemplate aco$solePhysicalTemplate(GenericStack definition, Collection<?> nativeRows) {
        var key = definition.what();
        if (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class) return null;
        var group = lists.get(key.getPrimaryKey());
        if (group == null) return null;
        var records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (records instanceof CraftingExecutionTemplates.PhysicalRows owner
                // CRF can replace the AE2 map's superclass and keep its first entry outside the fastutil table.
                && records.getClass().getSuperclass() == Object2LongOpenHashMap.class
                && records instanceof Object2LongMap<?> map && map.object2LongEntrySet() == nativeRows) {
            return owner.aco$solePhysicalTemplate(definition.amount());
        }
        return null;
    }

    @Override
    public List<AEKey> aco$findUnorderedKeys(AEKey key, Collection<Object2LongMap.Entry<AEKey>> entries) {
        if (!UnorderedCraftingCandidates.isUnorderedEntrySet(entries)
                || (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class)) return null;
        var group = lists.get(key.getPrimaryKey());
        return group == null ? null : UnorderedCraftingCandidates.find(group, entries);
    }

    @Override
    public List<AEKey> aco$findProvenUnorderedKeys(AEKey key, Collection<Object2LongMap.Entry<AEKey>> entries) {
        if (((Object) this).getClass() != KeyCounter.class || lists.getClass() != Reference2ObjectOpenHashMap.class
                || !NativeStockCounterAccess.hasPinnedOpenHashTable())
            return null;
        boolean nativeKey = key.getClass() == AEItemKey.class ? CraftingMaterialFlowOwnership.orderedItemKeyConfirmed()
                : key.getClass() == AEFluidKey.class && CraftingMaterialFlowOwnership.orderedFluidKeyConfirmed();
        if (!nativeKey) return null;
        Object group = lists.get(key.getPrimaryKey());
        if (group == null || !CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) return null;
        Object records = UnorderedCraftingCandidates.unorderedRecords(group);
        if (!OrderedItemExtraction.stockClass(records) || records.getClass().getClassLoader() != KeyCounter.class.getClassLoader()
                || !(records instanceof UnorderedCraftingCandidates.Access owner)
                || ((Object2LongOpenHashMap<?>) records).object2LongEntrySet() != entries) return null;
        return owner.aco$unorderedCraftingKeys();
    }
}
