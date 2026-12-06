package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderLogic;
import java.util.Set;

/** One synchronous counted payload, not a stock or acceptance cache. */
public final class GTCountedInputPush {
    private static final ThreadLocal<Payload> ACTIVE = new ThreadLocal<>();
    private GTCountedInputPush() {}

    public static boolean supported(IPatternDetails pattern) {
        return pattern.getClass() == AEProcessingPattern.class
                || CountedNativeContracts.defaultExternalPush(pattern);
    }

    public static boolean push(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return push(provider, pattern, inputs, false);
    }

    /** The counted CPU has just allocated this payload and has never passed it to a callback. */
    public static boolean pushNewExtraction(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return push(provider, pattern, inputs, provider.getClass() == PatternProviderLogic.class);
    }

    private static boolean push(
            ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs, boolean shareTypes) {
        var previous = ACTIVE.get();
        if (previous != null) previous.shareTypes = false;
        ACTIVE.set(new Payload(provider, pattern, inputs, shareTypes));
        try { return SingleCraftingProviderExecution.push(provider, pattern, inputs); }
        finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    public static void toSlot(IPatternDetails pattern, KeyCounter[] inputs,
            IPatternDetails.PatternInputSink sink) {
        var payload = ACTIVE.get();
        if (payload != null && payload.pattern == pattern && payload.inputs == inputs
                && pattern.getClass() == AEProcessingPattern.class) {
            // #245: sparse native reconstruction forwards one recipe, not the counted payload.
            // GT's original sink merges by key; sparse slot order is irrelevant here.
            for (var slot : inputs) {
                var entries = KeyCounterEntryIterator.forCrafting(slot);
                while (entries.hasNext()) {
                    var entry = entries.next();
                    sink.pushInput(entry.getKey(), entry.getLongValue());
                }
            }
        } else {
            pattern.pushInputsToExternalInventory(inputs, sink);
        }
    }

    public static void enterNativePush(PatternProviderLogic provider, IPatternDetails pattern, KeyCounter[] inputs) {
        var payload = ACTIVE.get();
        if (payload == null || !payload.shareTypes) return;
        if (payload.entered || payload.provider != provider || payload.pattern != pattern || payload.inputs != inputs) {
            payload.shareTypes = false;
        } else {
            payload.entered = true;
        }
    }

    public static void invalidateSharedTypes() {
        var payload = ACTIVE.get();
        if (payload != null) payload.shareTypes = false;
    }

    public static PatternTargetQueryScope openTargetQuery(
            PatternProviderLogic provider, IPatternDetails pattern, KeyCounter[] inputs, Set<AEKey> patternInputs) {
        var payload = ACTIVE.get();
        if (payload == null || !payload.entered || !payload.shareTypes || payload.provider != provider
                || payload.pattern != pattern || payload.inputs != inputs) {
            return PatternTargetQueryScope.open(inputs, patternInputs);
        }
        if (payload.typesCaptured) return PatternTargetQueryScope.open(payload.firstType, payload.secondType);
        var scope = PatternTargetQueryScope.openForSharing(inputs, patternInputs);
        if (scope.hasOnlyNativeTypes()) {
            payload.firstType = scope.firstType();
            payload.secondType = scope.secondType();
            payload.typesCaptured = true;
        } else {
            payload.shareTypes = false;
        }
        return scope;
    }

    private static final class Payload {
        private final ICraftingProvider provider;
        private final IPatternDetails pattern;
        private final KeyCounter[] inputs;
        private boolean shareTypes;
        private boolean entered;
        private boolean typesCaptured;
        private AEKeyType firstType;
        private AEKeyType secondType;

        private Payload(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs, boolean shareTypes) {
            this.provider = provider;
            this.pattern = pattern;
            this.inputs = inputs;
            this.shareTypes = shareTypes;
        }
    }
}

