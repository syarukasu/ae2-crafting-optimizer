package com.moakiee.thunderbolt.api.crafting;

import appeng.api.networking.IGridService;
import java.util.List;

/** A grid's choice of planners, in the order they are tried. As in Thunderbolt 2.0.0-beta.2. */
public interface ICraftingPlanningService extends IGridService {
    List<PlanningChoice> resolve();
}
