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

    public interface NativeRecipeMemoAccess {
        RecipeMemo aco$getCountedRecipeMemo();
    }

    /** Per-pattern immutable declarations. Stock and admission observations remain local to the current offer. */
    public static final class RecipeMemo {
        private volatile DeclaredRequirements requirements;
        private volatile DeclaredOutputs outputMemo;

        public Map<AEKey, BigInteger> requirements(IPatternDetails.IInput[] inputs) {
            var previous = requirements;
            if (previous != null && previous.program() != null && previous.program().stillDeclared(inputs)) {
                return Collections.unmodifiableMap(previous.totals());
            }
            var previousTotals = previous == null ? null : previous.totals();
            var current = readProcessingRequirements(inputs, previous);
            if (current != previousTotals || previous != null && previous.program() != null) {
                requirements = reusableKeys(current) ? DeclaredRequirements.from(current, inputs) : null;
            }
            // A target gets a fresh read-only map identity on each public offer.
            return current == null ? null : Collections.unmodifiableMap(current);
        }

        public Map<AEKey, BigInteger> outputs(GenericStack[] declared) {
            var previous = outputMemo;
            if (previous != null && previous.matches(declared)) return previous.totals();
            var totals = countedOutputs(declared);
            outputMemo = reusableKeys(totals) ? new DeclaredOutputs(declared.clone(), totals) : null;
            return totals;
        }
    }

    private record DeclaredRequirements(Map<AEKey, BigInteger> totals, AEKey[] keys, long[] amounts,
            ProcessingExecutionProgram program) {
        static DeclaredRequirements from(Map<AEKey, BigInteger> totals, IPatternDetails.IInput[] inputs) {
            var keys = new AEKey[totals.size()];
            var amounts = new long[keys.length];
            int slot = 0;
            for (var entry : totals.entrySet()) {
                keys[slot] = entry.getKey();
                amounts[slot++] = entry.getValue().longValueExact();
            }
            var program = ProcessingExecutionProgram.compile(inputs);
            if (program != null) {
                for (int i = 0; i < keys.length; i++) {
                    var row = program.liveSlot(i, inputs[i]);
                    if (row == null || row.template().what() != keys[i] || row.template().amount() != 1
                            || row.copies() != amounts[i]) {
                        program = null;
                        break;
                    }
                }
            }
            return new DeclaredRequirements(totals, keys, amounts, program);
        }

        boolean matches(int slot, AEKey key, long amount) {
            return key == keys[slot] && amount == amounts[slot];
        }
    }

    private record DeclaredOutputs(GenericStack[] definition, Map<AEKey, BigInteger> totals) {
        boolean matches(GenericStack[] declared) {
            if (definition.length != declared.length) return false;
            for (int i = 0; i < definition.length; i++) {
                if (definition[i] != declared[i]) return false;
            }
            return true;
        }
    }

    /** Static facts of the pinned, exact AEProcessingPattern class. */
    public static Map<AEKey, BigInteger> processingRequirements(IPatternDetails.IInput[] inputs) {
        var required = readProcessingRequirements(inputs, null);
        return required == null ? null : Collections.unmodifiableMap(required);
    }

    private static Map<AEKey, BigInteger> readProcessingRequirements(
            IPatternDetails.IInput[] inputs, DeclaredRequirements previous) {
        boolean checking = previous != null && previous.keys().length == inputs.length;
        Map<AEKey, BigInteger> required = checking ? null : new LinkedHashMap<>();
        for (int i = 0; i < inputs.length; i++) {
            var input = inputs[i];
            var alternatives = input.getPossibleInputs();
            long multiplier = input.getMultiplier();
            if (alternatives.length != 1 || multiplier <= 0) return null;
            var stack = alternatives[0];
            if (stack == null || stack.amount() != 1) return null;
            var key = stack.what();
            // Revalidate the live declaration in its original callback order. A matched
            // key is already known native and the prior quantity fits in a long.
            if (checking && previous.matches(i, key, multiplier)) continue;
            if (!isNativeKey(key)) return null;
            if (checking) {
                required = copyPrefix(previous.totals(), i);
                checking = false;
            }
            if (required.putIfAbsent(key, BigInteger.valueOf(multiplier)) != null) return null;
        }
        return checking ? previous.totals() : required;
    }

    private static Map<AEKey, BigInteger> copyPrefix(Map<AEKey, BigInteger> previous, int count) {
        Map<AEKey, BigInteger> copy = new LinkedHashMap<>();
        var entries = previous.entrySet().iterator();
        for (int i = 0; i < count; i++) {
            var entry = entries.next();
            copy.put(entry.getKey(), entry.getValue());
        }
        return copy;
    }

    private static boolean isNativeKey(AEKey key) {
        return key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class;
    }

    private static boolean reusableKeys(Map<AEKey, BigInteger> amounts) {
        if (amounts == null) return false;
        for (var key : amounts.keySet()) {
            // Item equality uses the identity of interned tags. Fluid equality compares tag contents.
            if (key == null || (key.getClass() != AEItemKey.class
                    && (key.getClass() != AEFluidKey.class || ((AEFluidKey) key).hasTag()))) return false;
        }
        return true;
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
