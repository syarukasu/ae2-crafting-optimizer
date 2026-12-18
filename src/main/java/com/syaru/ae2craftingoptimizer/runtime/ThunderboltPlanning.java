package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridService;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/**
 * Thunderbolt's choice of planning engine for a grid ({@code ICraftingPlanningService#resolve}): when it names
 * an engine of its own, that engine plans the order (Thunderbolt routes AE2's {@code computePlan} to it) and ACO
 * steps aside. Read through its public API by method handle, nothing reflective; any doubt leaves the order to
 * Thunderbolt.
 */
public final class ThunderboltPlanning {
    private static final String API = "com.moakiee.thunderbolt.api.crafting.";
    private static final Class<? extends IGridService> SERVICE = service();
    private static final MethodHandle RESOLVE = handle(SERVICE, "resolve", List.class);
    private static final MethodHandle KIND = handle(type(API + "PlanningChoice"), "kind",
            type(API + "PlanningChoice$Kind"));

    private ThunderboltPlanning() {
    }

    /** Whether Thunderbolt chose an engine of its own (not AE2's) for {@code grid}'s orders. */
    public static boolean engines(IGrid grid) {
        if (SERVICE == null) {
            return false;
        }
        try {
            return ownEngine((List<?>) RESOLVE.invoke(grid.getService(SERVICE)));
        } catch (Throwable unexpected) {
            return true;
        }
    }

    private static boolean ownEngine(List<?> choices) throws Throwable {
        for (Object choice : choices) {
            if (!"VANILLA".equals(((Enum<?>) KIND.invoke(choice)).name())) {
                return true;
            }
        }
        return false;
    }

    private static Class<? extends IGridService> service() {
        Class<?> type = type(API + "ICraftingPlanningService");
        return type != null && IGridService.class.isAssignableFrom(type) ? type.asSubclass(IGridService.class) : null;
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name, false, ThunderboltPlanning.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError absent) {
            return null;
        }
    }

    private static MethodHandle handle(Class<?> owner, String name, Class<?> result) {
        if (owner == null || result == null) {
            return null;
        }
        try {
            return MethodHandles.publicLookup().findVirtual(owner, name, MethodType.methodType(result));
        } catch (NoSuchMethodException | IllegalAccessException changed) {
            return null;
        }
    }
}
