package com.moakiee.thunderbolt.api.crafting;

import net.minecraft.resources.ResourceLocation;

/** AE2's calculation, or an engine by its id. Compile-only signature of Thunderbolt 2.0.0-beta.2. Never bundled. */
public record PlanningChoice(Kind kind, ResourceLocation engineId) {
    public static final PlanningChoice VANILLA = new PlanningChoice(Kind.VANILLA, null);

    public enum Kind {
        VANILLA,
        ENGINE
    }
}
