package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import it.unimi.dsi.fastutil.objects.AbstractObject2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.util.Iterator;
import java.util.NoSuchElementException;

/** Flat traversal of AE2's live primary groups, in their original order. */
public final class KeyCounterEntryIterator implements Iterator<Object2LongMap.Entry<AEKey>> {
    public interface SmallCounterAccess {
        Iterator<Object2LongMap.Entry<AEKey>> aco$iterateSmallEntryGroups();

        default Iterator<Object2LongMap.Entry<AEKey>> aco$iterateProviderAdmission() {
            return null;
        }
    }

    public interface AdmissionRows {
        Iterator<Object2LongMap.Entry<AEKey>> aco$singleAdmissionEntry();
    }

    /** Sole row of a slot whose consumer reads both fields before calling any receiver code. */
    public static final class SingleAdmissionEntry extends AbstractObject2LongMap.BasicEntry<AEKey>
            implements Iterator<Object2LongMap.Entry<AEKey>> {
        private boolean available = true;

        public SingleAdmissionEntry(AEKey key, long amount) {
            super(key, amount);
        }

        @Override public boolean hasNext() { return available; }

        @Override public Object2LongMap.Entry<AEKey> next() {
            if (!available) throw new NoSuchElementException();
            available = false;
            return this;
        }
    }

    public static Iterator<Object2LongMap.Entry<AEKey>> forCrafting(KeyCounter counter) {
        if (ACOConfig.enableKeyCounterEntryIteration() && (Object) counter instanceof SmallCounterAccess access) {
            var entries = access.aco$iterateSmallEntryGroups();
            if (entries != null) return entries;
        }
        return counter.iterator();
    }

    /** Only for a consumer that reads the key and amount immediately and never retains the entry. */
    public static Iterator<Object2LongMap.Entry<AEKey>> forProviderAdmission(KeyCounter counter) {
        if (ACOConfig.enableKeyCounterEntryIteration() && ProviderAdmissionContract.MATCHES
                && (Object) counter instanceof SmallCounterAccess access) {
            var entries = access.aco$iterateProviderAdmission();
            if (entries != null) return entries;
        }
        return forCrafting(counter);
    }

    private static final class ProviderAdmissionContract {
        private static final boolean MATCHES = OptionalAddonMixinContracts.matchesClass(
                "ae2", "appeng/helpers/patternprovider/PatternProviderLogic.class",
                "77132116b776d1ac237759986878758f5083d6ddfaec6cd163b71c7886c3fff6");
    }

    public static KeyCounterEntryIterator trySmallGroups(
            Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> groups) {
        // Larger counters retain AE2's native iterator, even when used by a crafting addon.
        return groups.size() <= 8 ? new KeyCounterEntryIterator(groups.values().iterator()) : null;
    }

    private Iterator<? extends Iterable<Object2LongMap.Entry<AEKey>>> groups;
    private Iterator<Object2LongMap.Entry<AEKey>> entries;
    private Iterator<Object2LongMap.Entry<AEKey>> lastReturnedFrom;
    private boolean ready;

    public KeyCounterEntryIterator(Iterator<? extends Iterable<Object2LongMap.Entry<AEKey>>> groups) {
        this.groups = groups;
    }

    @Override
    public boolean hasNext() {
        // AE2 15.4.10's child iterators read their own cursor in hasNext().
        // A successful check stays valid until this iterator advances or removes an entry.
        if (ready) return true;
        while (entries == null || !entries.hasNext()) {
            if (groups == null || !groups.hasNext()) {
                groups = null;
                return false;
            }
            entries = groups.next().iterator();
        }
        ready = true;
        return true;
    }

    @Override
    public Object2LongMap.Entry<AEKey> next() {
        if (!hasNext()) throw new NoSuchElementException();
        ready = false;
        lastReturnedFrom = entries;
        return entries.next();
    }

    @Override
    public void remove() {
        // hasNext() may already have opened a different primary group.
        if (lastReturnedFrom == null) {
            throw new IllegalStateException("no calls to next() since the last call to remove()");
        }
        lastReturnedFrom.remove();
        ready = false;
        lastReturnedFrom = null;
    }
}
