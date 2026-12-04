package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ProviderLookupWitness;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** #245: query-local key types only, never wrappers, stock or acceptance results. */
public final class PatternTargetQueryScope implements AutoCloseable {
    public static final boolean EMPTY_LANE_EXIT = Boolean.getBoolean("aco.measure.providerEmptyLaneExit");
    private final ProviderLookupFrames frames;
    private PatternTargetQueryScope previous;
    private AEKeyType firstType;
    private AEKeyType secondType;
    private Set<AEKeyType> additionalTypes;
    private boolean nativeKeysOnly;
    private Object owner;

    private PatternTargetQueryScope(ProviderLookupFrames frames) {
        this.frames = frames;
    }

    private void readTypes(KeyCounter[] inputs, Set<AEKey> patternInputs, boolean shareable) {
        nativeKeysOnly = shareable;
        for (var slot : inputs) {
            var entries = KeyCounterEntryIterator.forCrafting(slot);
            while (entries.hasNext()) {
                var entry = entries.next();
                if (entry.getLongValue() > 0) addRequired(entry.getKey());
            }
        }
        // Blocking checks may examine inputs advertised by other patterns on this provider.
        var nativeInputs = patternInputs instanceof NativeProviderInputSet indexed ? indexed : null;
        int kinds = nativeInputs == null ? -1 : nativeInputs.nativeKinds();
        if (kinds < 0) {
            for (var key : patternInputs) addRequired(key);
        } else {
            if ((kinds & NativeProviderInputSet.ITEMS) != 0) addRequiredType(AEKeyType.items());
            if ((kinds & NativeProviderInputSet.FLUIDS) != 0) addRequiredType(AEKeyType.fluids());
            addRequiredType(nativeInputs.chemicalType());
        }
    }

    private static PatternTargetQueryScope prepare() {
        var frames = ProviderLookupFrames.current();
        var frame = frames.idleQuery;
        frames.idleQuery = null;
        return frame == null ? new PatternTargetQueryScope(frames) : frame;
    }

    private PatternTargetQueryScope publish() {
        previous = frames.query;
        frames.query = this;
        return this;
    }

    private void addRequired(AEKey key) {
        if (nativeKeysOnly && key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class
                && !VerifiedChemicalKey.matches(key)) {
            nativeKeysOnly = false;
        }
        addRequiredType(key.getType());
    }

    private void addRequiredType(AEKeyType type) {
        if (type == null || type == firstType || type == secondType) return;
        if (firstType == null) {
            firstType = type;
        } else if (secondType == null) {
            secondType = type;
        } else {
            if (additionalTypes == null) {
                additionalTypes = Collections.newSetFromMap(new IdentityHashMap<>(4));
            }
            additionalTypes.add(type);
        }
    }

    private boolean isRequired(AEKeyType type) {
        return type != null && (type == firstType || type == secondType
                || (additionalTypes != null && additionalTypes.contains(type)));
    }

    public static PatternTargetQueryScope open(KeyCounter[] inputs, Set<AEKey> patternInputs) {
        return open(inputs, patternInputs, false);
    }

    static PatternTargetQueryScope openForSharing(KeyCounter[] inputs, Set<AEKey> patternInputs) {
        return open(inputs, patternInputs, true);
    }

    private static PatternTargetQueryScope open(KeyCounter[] inputs, Set<AEKey> patternInputs, boolean shareable) {
        var frame = prepare();
        try {
            // Inventory/key-type callbacks may reenter before this scope is published.
            frame.readTypes(inputs, patternInputs, shareable);
        } catch (RuntimeException | Error failure) {
            frame.release();
            throw failure;
        }
        return frame.publish();
    }

    static PatternTargetQueryScope open(AEKeyType first, AEKeyType second) {
        var frame = prepare();
        frame.firstType = first;
        frame.secondType = second;
        return frame.publish();
    }

    boolean hasOnlyNativeTypes() {
        return nativeKeysOnly && additionalTypes == null;
    }

    AEKeyType firstType() {
        return firstType;
    }

    AEKeyType secondType() {
        return secondType;
    }

    public static void bind(Object cache) {
        var scope = ProviderLookupFrames.current().query;
        if (scope != null && scope.owner == null) scope.owner = cache;
    }

    public static MEStorage createWrapper(Object cache, Map<AEKeyType, ExternalStorageStrategy> strategies,
            ExternalStorageStrategy candidate, boolean extractableOnly, Runnable invalidationListener) {
        var frames = ProviderLookupFrames.current();
        var scope = frames.query;
        if (strategies.getClass() != IdentityHashMap.class) {
            ProviderBlockObservation.forgetWrapperObservation(frames.block);
        }
        if (scope != null && scope.owner == cache && scope.firstType != null && !scope.needs(strategies, candidate)) {
            ProviderBlockObservation.passFilteredWrapper(frames.block);
            return null;
        }
        return ProviderBlockObservation.createWrapper(frames.block, cache, candidate,
                extractableOnly, invalidationListener);
    }

    public static boolean allRequestedLanesAbsent(Object cache, Map<AEKeyType, ExternalStorageStrategy> strategies) {
        if (!EMPTY_LANE_EXIT || !OrderedExecutionFeatures.crafting()
                || strategies.getClass() != IdentityHashMap.class) return emptyLaneDecline("empty_lane_not_enabled");
        if (!EmptyTarget.VERIFIED) return emptyLaneDecline("empty_lane_target_owner");
        var frames = ProviderLookupFrames.current();
        var scope = frames.query;
        var observation = frames.block;
        if (observation == null) return emptyLaneDecline("empty_lane_no_observation");
        // AEProcessingPattern owns its external push and has no counted-input query scope.
        // In this case every registered strategy remains relevant.
        if (scope == null || scope.owner != cache || scope.firstType == null || scope.additionalTypes != null) {
            return observation.provesEveryLaneAbsent(cache, strategies.values());
        }
        var first = strategies.get(scope.firstType);
        var second = scope.secondType == null ? null : strategies.get(scope.secondType);
        // A null value or a foreign strategy still uses the original loop and its callbacks.
        if (first == null || scope.secondType != null && second == null) return emptyLaneDecline("empty_lane_no_strategy");
        return observation.provesAbsentLanes(cache, first, second);
    }

    private static final class EmptyTarget {
        private static final boolean VERIFIED = ProviderLookupWitness.verified(ProviderLookupWitness.TARGET);
    }

    static boolean emptyLaneDecline(String stage) {
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult(stage);
        return false;
    }

    private boolean needs(Map<AEKeyType, ExternalStorageStrategy> strategies, ExternalStorageStrategy candidate) {
        if (candidate != null && additionalTypes == null && strategies.getClass() == IdentityHashMap.class) {
            // AE2 builds this map by identity. A strategy may be shared by several types, so compare
            // the live values for the required types and keep the surrounding wrapper loop intact.
            return strategies.get(firstType) == candidate
                    || (secondType != null && strategies.get(secondType) == candidate);
        }
        for (var entry : strategies.entrySet())
            if (entry.getValue() == candidate && isRequired(entry.getKey())) return true;
        return false;
    }

    @Override public void close() {
        if (frames.owner != Thread.currentThread() || frames.query != this)
            throw new IllegalStateException("Unbalanced pattern target query scope");
        frames.query = previous;
        release();
    }

    private void release() {
        previous = null;
        firstType = null;
        secondType = null;
        additionalTypes = null;
        nativeKeysOnly = false;
        owner = null;
        frames.idleQuery = this;
    }
}
