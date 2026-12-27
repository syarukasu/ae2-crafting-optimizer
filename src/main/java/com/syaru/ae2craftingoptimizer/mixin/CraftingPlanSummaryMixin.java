package com.syaru.ae2craftingoptimizer.mixin;

import appeng.menu.me.crafting.CraftingPlanSummary;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import com.syaru.ae2craftingoptimizer.order.PlanSummary;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** AE2's plan summary takes the rows of ACO's exact one, and keeps what other mods' hooks gave it ({@link PlanSummary.Shown}). */
@Mixin(value = CraftingPlanSummary.class, remap = false)
public abstract class CraftingPlanSummaryMixin implements PlanSummary.Shown {
    @Shadow
    @Final
    @Mutable
    private long usedBytes;
    @Shadow
    @Final
    @Mutable
    private boolean simulation;
    @Shadow
    @Final
    @Mutable
    private List<CraftingPlanSummaryEntry> entries;

    @Override
    public void aco$show(CraftingPlanSummary exact) {
        usedBytes = exact.getUsedBytes();
        simulation = exact.isSimulation();
        entries = exact.getEntries();
    }
}
