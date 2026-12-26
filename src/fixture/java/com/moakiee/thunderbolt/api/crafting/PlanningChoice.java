package com.moakiee.thunderbolt.api.crafting;

import net.minecraft.resources.ResourceLocation;

/** AE2's calculation, or an engine by its id. As in Thunderbolt 2.0.0-beta.2. */
public record PlanningChoice(Kind kind, ResourceLocation engineId) {
    public static final PlanningChoice VANILLA = new PlanningChoice(Kind.VANILLA, null);

    public enum Kind {
        VANILLA,
        ENGINE
    }
}
