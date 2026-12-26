package com.moakiee.thunderbolt.api.crafting;

import appeng.api.networking.IGridService;
import java.util.List;

/** A grid's choice of planners, in the order they are tried. Compile-only signature of Thunderbolt 2.0.0-beta.2. Never bundled. */
public interface ICraftingPlanningService extends IGridService {
    List<PlanningChoice> resolve();
}
