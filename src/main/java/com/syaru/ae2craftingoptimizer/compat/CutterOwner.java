package com.syaru.ae2craftingoptimizer.compat;

/**
 * ExtendedAE declares currentRecipe and findRecipe() two classes above the concrete slicer context.
 * AE2 Overclocked normally probes each class and catches the two failures on every lookup. Start
 * its existing lookup at the same declaring class. The field value itself must never be cached.
 */
public final class CutterOwner {
    private static final String CONTEXT =
            "com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter$CutterRecipeContext";

    private CutterOwner() {
    }

    public static Class<?> declaring(Class<?> type) {
        return CONTEXT.equals(type.getName()) ? type.getSuperclass().getSuperclass() : type;
    }

    public static Class<?> method(Class<?> type, String name, Class<?>[] parameters) {
        return "findRecipe".equals(name) && parameters.length == 0 ? declaring(type) : type;
    }
}
