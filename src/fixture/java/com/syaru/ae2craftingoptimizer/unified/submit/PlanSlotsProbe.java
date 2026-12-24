package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.networking.crafting.ICraftingPlan;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.plan.PlannedTask;
import com.syaru.ae2craftingoptimizer.v3.plan.SlotTakes;
import java.util.ArrayList;
import java.util.List;

/** Fixture access to what a normal order's tasks get of the planner's slot choices ({@link PlanSlots}). */
public final class PlanSlotsProbe {
    private PlanSlotsProbe() {
    }

    /** Per task of {@code plan} as its CPU takes it, its slot takes ("slot key=amount", "none" where it has none). */
    public static List<String> takes(ICraftingPlan plan) {
        List<String> tasks = new ArrayList<>();
        for (PlannedTask task : StandardSubmit.convert(plan).tasks()) {
            SlotTakes takes = task.takes();
            StringBuilder text = new StringBuilder(PatternIds.details(task.patternId()) + ":");
            for (int row = 0; takes != null && row < takes.size(); row++) {
                text.append(' ').append(takes.slot(row)).append(' ').append(KeyIndex.GLOBAL.keyOf(takes.key(row)))
                        .append('=').append(takes.amount(row));
            }
            tasks.add(takes == null ? text + " none" : text.toString());
        }
        return tasks;
    }
}
