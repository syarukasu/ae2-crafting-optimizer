package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable Java method ownership and ordered quantities for counted execution. */
public final class CountedNativeContracts {
    private CountedNativeContracts() {}
    private static final ClassValue<Boolean> PROVIDER = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("pushPattern", IPatternDetails.class, KeyCounter[].class)
                        .getDeclaringClass() == PatternProviderLogic.class;
            } catch (NoSuchMethodException absent) { return false; }
        }
    };
    private static final ClassValue<Boolean> INPUT_PUSH = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("pushInputsToExternalInventory", KeyCounter[].class,
                        IPatternDetails.PatternInputSink.class).getDeclaringClass() == IPatternDetails.class;
            } catch (NoSuchMethodException absent) { return false; }
        }
    };
    public static boolean nativeProvider(Object provider) { return PROVIDER.get(provider.getClass()); }
    public static boolean usesDefaultInputPush(IPatternDetails pattern) { return INPUT_PUSH.get(pattern.getClass()); }
    public static boolean defaultExternalPush(IPatternDetails pattern) {
        return pattern.supportsPushInputsToExternalInventory() && usesDefaultInputPush(pattern);
    }

    /** Static facts of the pinned, exact AEProcessingPattern class. */
    public static Map<AEKey, BigInteger> processingRequirements(IPatternDetails.IInput[] inputs) {
        Map<AEKey, BigInteger> required = new LinkedHashMap<>();
        for (var input : inputs) {
            var alternatives = input.getPossibleInputs();
            long multiplier = input.getMultiplier();
            if (alternatives.length != 1 || multiplier <= 0) return null;
            var stack = alternatives[0];
            if (stack == null || stack.amount() != 1) return null;
            var key = stack.what();
            if (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class) return null;
            if (required.putIfAbsent(key, BigInteger.valueOf(multiplier)) != null) return null;
        }
        return Collections.unmodifiableMap(required);
    }

    static boolean matchesProcessingRequirements(Map<AEKey, BigInteger> required, IPatternDetails.IInput[] inputs) {
        if (required.size() != inputs.length) return false;
        var entries = required.entrySet().iterator();
        for (var input : inputs) {
            var entry = entries.next();
            var alternatives = input.getPossibleInputs();
            long multiplier = input.getMultiplier();
            if (alternatives.length != 1 || alternatives[0] == null || alternatives[0].amount() != 1
                    || alternatives[0].what() != entry.getKey() || multiplier != entry.getValue().longValueExact()) {
                return false;
            }
        }
        return true;
    }

    public static Map<AEKey, BigInteger> countedOutputs(GenericStack[] outputs) {
        Map<AEKey, BigInteger> totals = new LinkedHashMap<>();
        for (var output : outputs) {
            if (output == null || output.amount() <= 0) return null;
            totals.merge(output.what(), BigInteger.valueOf(output.amount()), BigInteger::add);
        }
        return Collections.unmodifiableMap(totals);
    }
}
