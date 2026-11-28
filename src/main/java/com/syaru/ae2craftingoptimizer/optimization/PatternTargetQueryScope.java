package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** #245: query-local key types only, never wrappers, stock or acceptance results. */
public final class PatternTargetQueryScope implements AutoCloseable {
    private static final ThreadLocal<PatternTargetQueryScope> ACTIVE = new ThreadLocal<>();
    private final PatternTargetQueryScope previous;
    private AEKeyType firstType;
    private AEKeyType secondType;
    private Set<AEKeyType> additionalTypes;
    private boolean nativeKeysOnly;
    private Object owner;

    private PatternTargetQueryScope(KeyCounter[] inputs, Set<AEKey> patternInputs, boolean shareable) {
        previous = ACTIVE.get();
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
        ACTIVE.set(this);
    }

    private PatternTargetQueryScope(AEKeyType first, AEKeyType second) {
        previous = ACTIVE.get();
        firstType = first;
        secondType = second;
        ACTIVE.set(this);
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
        return new PatternTargetQueryScope(inputs, patternInputs, false);
    }

    static PatternTargetQueryScope openForSharing(KeyCounter[] inputs, Set<AEKey> patternInputs) {
        return new PatternTargetQueryScope(inputs, patternInputs, true);
    }

    static PatternTargetQueryScope open(AEKeyType first, AEKeyType second) {
        return new PatternTargetQueryScope(first, second);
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
        var scope = ACTIVE.get();
        if (scope != null && scope.owner == null) scope.owner = cache;
    }

    public static boolean needs(Object cache, Map<AEKeyType, ExternalStorageStrategy> strategies,
            ExternalStorageStrategy candidate) {
        var scope = ACTIVE.get();
        if (scope == null || scope.owner != cache || scope.firstType == null) return true;
        if (candidate != null && scope.additionalTypes == null && strategies.getClass() == IdentityHashMap.class) {
            // AE2 builds this map by identity. A strategy may be shared by several types, so compare
            // the live values for the required types and keep the surrounding wrapper loop intact.
            return strategies.get(scope.firstType) == candidate
                    || (scope.secondType != null && strategies.get(scope.secondType) == candidate);
        }
        for (var entry : strategies.entrySet())
            if (entry.getValue() == candidate && scope.isRequired(entry.getKey())) return true;
        return false;
    }

    @Override public void close() {
        if (ACTIVE.get() != this) throw new IllegalStateException("Unbalanced pattern target query scope");
        if (previous == null && !ProviderBlockObservation.RETAIN_EMPTY_QUERY_SLOT) ACTIVE.remove();
        else ACTIVE.set(previous);
    }
}
