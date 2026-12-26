package com.syaru.ae2craftingoptimizer.api;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;

/**
 * Patterns a provider only advertises: AE2 Patterns' composite pattern lists its output and no input, and says how that
 * output is spread over other patterns. It crafts nothing, so no plan may craft it (it would make its output of nothing);
 * the spread itself reaches the planner as a planner policy (API v5, contract 4). Told by the class's name, so that no
 * class of the mod is loaded.
 */
public final class ControlPatterns {
    private static final String COMPOSITE = "com.syaru.ae2mrp.pattern.ControlPattern";
    private static final ClassValue<Boolean> CONTROL = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return named(type);
        }
    };

    private ControlPatterns() {
    }

    private static boolean named(Class<?> type) {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            if (COMPOSITE.equals(at.getName())) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code details} is only advertised, never crafted. */
    public static boolean control(IPatternDetails details) {
        return CONTROL.get(details.getClass());
    }

    /** The patterns of {@code listed} that craft, in their order. */
    public static List<IPatternDetails> crafting(Iterable<IPatternDetails> listed) {
        ObjectArrayList<IPatternDetails> crafting = new ObjectArrayList<>();
        for (IPatternDetails details : listed) {
            if (!control(details)) {
                crafting.add(details);
            }
        }
        return List.copyOf(crafting);
    }
}
