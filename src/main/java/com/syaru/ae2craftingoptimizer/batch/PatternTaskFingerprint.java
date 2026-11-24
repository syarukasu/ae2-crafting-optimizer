package com.syaru.ae2craftingoptimizer.batch;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputObservations;
import com.syaru.ae2craftingoptimizer.util.StableFingerprint;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class PatternTaskFingerprint {
    private static final Map<IPatternDetails, String> CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private PatternTaskFingerprint() {
    }

    public static String of(IPatternDetails details) {
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(details, pattern -> compute(pattern, null));
        }
    }

    public static String of(IPatternDetails details, CraftingInputObservations observations) {
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(details, pattern -> compute(pattern, observations));
        }
    }

    public static void clear() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    private static String compute(IPatternDetails details, CraftingInputObservations observations) {
        StringBuilder value = new StringBuilder(256);
        value.append(details.getClass().getName())
                .append('|')
                .append(details.getDefinition().toTagGeneric());
        var inputs = observations == null ? details.getInputs() : observations.inputs();
        for (IPatternDetails.IInput input : inputs) {
            value.append("|i:").append(observations == null ? input.getMultiplier() : observations.multiplier(input));
            var alternatives = observations == null ? input.getPossibleInputs() : observations.possibleInputs(input);
            for (GenericStack possible : alternatives) {
                value.append(':')
                        .append(possible.what().toTagGeneric())
                        .append('@')
                        .append(possible.amount());
            }
        }
        var outputs = observations == null ? details.getOutputs() : observations.outputs();
        for (GenericStack output : outputs) {
            value.append("|o:")
                    .append(output.what().toTagGeneric())
                    .append('@')
                    .append(output.amount());
        }
        return StableFingerprint.sha256(value) + ':' + details.getDefinition().getId();
    }
}
