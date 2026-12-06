package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.AbstractObject2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Set;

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
        if (!ACOConfig.enableKeyCounterEntryIteration()) return counter.iterator();
        var entries = ProviderAdmissionContract.MATCHES ? trySingleAdmission(counter) : null;
        return entries != null ? entries : forCrafting(counter);
    }

    public static Iterator<Object2LongMap.Entry<AEKey>> tryAdvancedProviderAdmission(Class<?> provider, KeyCounter counter) {
        if (!ACOConfig.enableKeyCounterEntryIteration() || !AdvancedProviderAdmissionContract.TARGET.equals(provider.getName())
                || !AdvancedProviderAdmissionContract.MATCHES) return null;
        return trySingleAdmission(counter);
    }

    private static Iterator<Object2LongMap.Entry<AEKey>> trySingleAdmission(KeyCounter counter) {
        return (Object) counter instanceof SmallCounterAccess access
                ? access.aco$iterateProviderAdmission() : null;
    }

    private static final class ProviderAdmissionContract {
        private static final boolean MATCHES = OptionalAddonMixinContracts.matchesClass(
                "ae2", "appeng/helpers/patternprovider/PatternProviderLogic.class",
                "77132116b776d1ac237759986878758f5083d6ddfaec6cd163b71c7886c3fff6");
    }

    private static final class AdvancedProviderAdmissionContract {
        private static final String TARGET = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final Set<String> REQUIRED = Set.of(ACO + "PatternProviderInputIterationMixin");
        private static final Set<String> OWNERS = Set.of(ACO + "PatternProviderInputIterationMixin",
                ACO + "AdvancedAePatternProviderLogicTargetAccessMixin",
                ACO + "AdvancedAePatternProviderIntentCaptureMixin");
        private static final Set<String> WITH_APPFLUX = Set.of(ACO + "PatternProviderInputIterationMixin",
                ACO + "AdvancedAePatternProviderLogicTargetAccessMixin",
                ACO + "AdvancedAePatternProviderIntentCaptureMixin", "mixins.aae.json:appflux.MixinAdvPatternProviderLogic");
        private static final boolean MATCHES = OptionalAddonMixinContracts.matchesClass("advanced_ae",
                TARGET.replace('.', '/') + ".class", "7b15bd2f31481cc10e2ac70ba72a62130dda38b5d2d38d2defae8f53493c5946")
                && (ScopedTransformOwners.matchesPhysical(TARGET, REQUIRED, OWNERS)
                    || OptionalAddonMixinContracts.matchesClass("advanced_ae",
                        "net/pedroksl/advanced_ae/mixins/appflux/MixinAdvPatternProviderLogic.class",
                        "1f68821912ff2cdaddebaf0300fd5b85bec6c9377b5aec378ab141b8b0f4b3f6")
                    && ScopedTransformOwners.matchesPhysical(TARGET, REQUIRED, WITH_APPFLUX));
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
