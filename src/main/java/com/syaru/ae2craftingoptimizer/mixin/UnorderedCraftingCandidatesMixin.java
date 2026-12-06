package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.InputTemplate;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.GtInputAdmission;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates;
import com.syaru.ae2craftingoptimizer.optimization.SparseProviderInputCopy;
import com.syaru.ae2craftingoptimizer.optimization.ProviderPayloadProgram;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import com.syaru.ae2craftingoptimizer.optimization.OrderedItemExtraction;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.List;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The AE2-owned subclass of the pinned fastutil map. */
@Mixin(targets = "appeng.api.stacks.AEKey2LongMap$OpenHashMap", remap = false)
public abstract class UnorderedCraftingCandidatesMixin extends Object2LongOpenHashMap<AEKey>
        implements UnorderedCraftingCandidates.Access, CraftingExecutionTemplates.PhysicalRows, NativeStockCounterAccess.Records,
        FilteredStockMerge.Records, SparseProviderInputCopy.Records, ProviderPayloadProgram.Singleton,
        KeyCounterEntryIterator.AdmissionRows, GtInputAdmission.SingletonRow {
    @Unique private UnorderedCraftingCandidates aco$craftingCandidates;
    @Unique private int aco$solePhysicalSlot;
    @Unique private InputTemplate aco$solePhysicalTemplate;
    @Unique private AEKey aco$exactDeclaration;
    @Unique private int aco$exactPosition;
    @Unique private UnorderedCraftingCandidates.ExactMatch aco$exactHit;

    @Override
    public InputTemplate aco$solePhysicalTemplate(long amount) {
        if (containsNullKey || size != 1 || !NativeStockCounterAccess.hasPinnedOpenHashTable()) return null;
        int slot = aco$findSoleSlot();
        if (slot < 0) return null;
        Object[] table = key;
        var live = (AEKey) table[slot];
        var previous = aco$solePhysicalTemplate;
        if (previous == null || previous.key() != live || previous.amount() != amount) {
            previous = new InputTemplate(live, amount);
            aco$solePhysicalTemplate = previous;
        }
        return previous;
    }

    @Override
    public Iterator<Object2LongMap.Entry<AEKey>> aco$singleAdmissionEntry() {
        if (containsNullKey || size != 1) return null;
        int slot = aco$findSoleSlot();
        // A zero can be removed by VariantCounter's ordinary iterator if dropZeros is set.
        if (slot < 0 || value[slot] == 0) return null;
        Object[] table = key;
        return new KeyCounterEntryIterator.SingleAdmissionEntry((AEKey) table[slot], value[slot]);
    }

    @Unique
    private int aco$findSoleSlot() {
        Object[] table = key;
        int slot = aco$solePhysicalSlot;
        if (slot < n && table[slot] != null) return slot;
        slot = n;
        while (--slot >= 0 && table[slot] == null) {}
        if (slot >= 0) aco$solePhysicalSlot = slot;
        return slot;
    }

    @Override
    public Object aco$soleAdmissionKey() {
        if (size != 1 || containsNullKey) return null;
        int slot = aco$findSoleSlot();
        Object[] table = key;
        return slot < 0 ? null : table[slot];
    }

    @Override public boolean aco$isOnlyPayloadEntry(AEKey expected, long amount) {
        if (size != 1 || containsNullKey) return false;
        int slot = HashCommon.mix(expected.hashCode()) & mask;
        // A removed collision can leave a lone entry displaced. Let AE2 handle it.
        Object[] table = key;
        return table[slot] == expected && value[slot] == amount;
    }

    @Override public int aco$addSoleListedKey(Object primary, FilteredStockMerge.Records destination, int hint) {
        if (size != 1 || containsNullKey) return -1;
        Object[] table = key;
        int slot = hint;
        if (slot >= n || table[slot] == null) {
            slot = n;
            while (--slot >= 0 && table[slot] == null) {}
            if (slot < 0) return -1;
        }
        var incoming = (AEKey) table[slot];
        // Existing native primary groups suppress the fuzzy/durability query for these two exact classes.
        if ((incoming.getClass() != AEItemKey.class && incoming.getClass() != AEFluidKey.class)
                || incoming.getPrimaryKey() != primary) return -1;
        return destination.aco$addIntoExistingPrimary(incoming, value[slot]) ? slot : -1;
    }

    @Override public boolean aco$addIntoExistingPrimary(AEKey incoming, long amount) {
        int slot = aco$planExistingPrimaryAdd(incoming);
        if (slot < 0) return false;
        aco$commitExistingPrimaryAdd(slot, incoming, amount);
        return true;
    }

    @Override public int aco$planExistingPrimaryAdd(AEKey incoming) {
        int slot = HashCommon.mix(incoming.hashCode()) & mask;
        Object[] table = key;
        if (table[slot] == incoming) return slot;
        if (size == 0) return defRetValue == 0 && maxFill != 0 ? slot : -1;
        if (!(incoming.getClass() == AEItemKey.class && !((AEItemKey) incoming).hasTag()
                || incoming.getClass() == AEFluidKey.class && !((AEFluidKey) incoming).hasTag())
                || !OrderedItemExtraction.supportsFixedKey(incoming)) return -1;
        // Fastutil probes with the incoming key. Preserve the stored key for equal variants and
        // only install a new variant when addTo would not rehash the table.
        while (table[slot] != null) {
            if (incoming.equals(table[slot])) return slot;
            slot = (slot + 1) & mask;
        }
        return defRetValue == 0 && size < maxFill ? slot : -1;
    }

    @Override public void aco$commitExistingPrimaryAdd(int slot, AEKey incoming, long amount) {
        Object[] table = key;
        if (table[slot] != null) {
            value[slot] += amount; // The storage bus uses ordinary long addition, including wraparound.
        } else {
            table[slot] = incoming;
            value[slot] = amount;
            size++;
        }
    }

    @Override
    public boolean aco$copySingletonInputTo(Object2LongMap<AEKey> destination) {
        if (size != 1 || containsNullKey || !NativeStockCounterAccess.hasPinnedOpenHashTable()) return false;
        // AE2 created the destination immediately before putAll. Copy the single entry through
        // the same primitive put, retaining the stored key and its actual hashCode callback.
        Object[] slots = key;
        for (int i = n - 1; i >= 0; i--) {
            if (slots[i] instanceof AEKey entry) {
                destination.put(entry, value[i]);
                return true;
            }
        }
        return false;
    }

    @Override
    public List<AEKey> aco$unorderedCraftingKeys() {
        if (containsNullKey) {
            aco$craftingCandidates = null;
            return null;
        }
        int count = size;
        var observed = UnorderedCraftingCandidates.observe(aco$craftingCandidates, key, count);
        aco$craftingCandidates = observed;
        return count == 0 ? List.of() : observed;
    }

    @Override
    public UnorderedCraftingCandidates.ExactMatch aco$findStoredProcessingKey(AEKey template) {
        if (containsNullKey || !NativeStockCounterAccess.hasPinnedOpenHashTable()) return null;
        if (size == 0) return UnorderedCraftingCandidates.ExactMatch.MISSING;
        // Use the live probe chain so equal keys retain the representative held by the inventory.
        Object[] table = key;
        boolean stable = (template instanceof AEItemKey item && !item.hasTag()
                || template instanceof AEFluidKey fluid && !fluid.hasTag()) && OrderedItemExtraction.supportsFixedKey(template);
        var previous = aco$exactHit;
        if (stable && aco$exactDeclaration == template && previous != null
                && aco$exactPosition < n && table[aco$exactPosition] == previous.key()) return previous;
        int slot = HashCommon.mix(template.hashCode()) & mask;
        Object stored;
        while ((stored = table[slot]) != null) {
            if (template.equals(stored)) {
                var match = new UnorderedCraftingCandidates.ExactMatch((AEKey) stored);
                if (stable && stored.getClass() == template.getClass()) {
                    aco$exactDeclaration = template;
                    aco$exactPosition = slot;
                    aco$exactHit = match;
                }
                return match;
            }
            slot = (slot + 1) & mask;
        }
        return UnorderedCraftingCandidates.ExactMatch.MISSING;
    }

    @Override
    public boolean aco$projectResidentRow(AEKey incoming, int mixedHash, long projected, boolean wide) {
        if (incoming == null || projected <= 0 || containsNullKey || defRetValue != 0L || maxFill < 1) return false;
        Object[] table = key;
        int slot = mixedHash & mask;
        Object stored = table[slot];
        if (stored == incoming) {
            long current = value[slot];
            long next = wide ? Long.MAX_VALUE : NativeStockCounterAccess.mergePositive(current, projected, false);
            if (next == 0) return false;
            value[slot] = next;
            return true;
        }
        if (stored != null || size != 0) {
            // getLong/put probe using the incoming key while addTo reverses equality.
            // Certified item keys compare the same interned identities and untagged
            // fluid keys compare the same type. Foreign/tagged fluid rows stay native.
            boolean item = incoming.getClass() == AEItemKey.class;
            if (!item && (incoming.getClass() != AEFluidKey.class || ((AEFluidKey) incoming).hasTag())) return false;
            while (stored != null) {
                if (item ? stored.getClass() != AEItemKey.class
                        : stored.getClass() != AEFluidKey.class || ((AEFluidKey) stored).hasTag()) return false;
                if (incoming.equals(stored)) {
                    long current = value[slot];
                    long next = wide ? Long.MAX_VALUE : NativeStockCounterAccess.mergePositive(current, projected, false);
                    if (next == 0) return false;
                    // Keep the representative previously installed by another mount.
                    value[slot] = next;
                    return true;
                }
                stored = table[slot = (slot + 1) & mask];
            }
            // A native insertion here would resize the table and change variant order.
            if (size >= maxFill) return false;
        }
        table[slot] = incoming;
        value[slot] = projected;
        size++;
        return true;
    }

    @Override
    public boolean aco$mergePositiveStoredAmount(AEKey incoming, long amount, boolean saturateNegative) {
        if (incoming == null || amount <= 0L || defRetValue != 0L || !NativeStockCounterAccess.hasPinnedOpenHashTable()) {
            return false;
        }
        Class<?> nativeType = incoming.getClass();
        if (nativeType != AEItemKey.class && nativeType != AEFluidKey.class
                && (saturateNegative || !VerifiedChemicalKey.matches(incoming))) {
            return false;
        }
        // The pinned open hash map uses the same key direction, probe order and insertion slot.
        // addTo reverses equals, so leave foreign occupants and their callbacks to the original methods.
        Object[] table = key;
        int slot = HashCommon.mix(incoming.hashCode()) & mask;
        Object stored;
        while ((stored = table[slot]) != null) {
            if (stored.getClass() != nativeType) return false;
            if (incoming.equals(stored)) {
                value[slot] = NativeStockCounterAccess.mergePositive(value[slot], amount, saturateNegative);
                return true;
            }
            slot = (slot + 1) & mask;
        }
        table[slot] = incoming;
        value[slot] = amount;
        if (size++ >= maxFill) rehash(HashCommon.arraySize(size + 1, f));
        return true;
    }
}
