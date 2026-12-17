package com.syaru.ae2craftingoptimizer.runtime;

/** An {@code AECraftingPattern} that keeps its audited grid layout ({@code CraftingGridFillMixin}). */
public interface CraftingLayout {
    /** The pattern's layout, computed once; {@link CraftingSlots#plain} is false for AE2's own fill. */
    CraftingSlots aco$layout();
}
