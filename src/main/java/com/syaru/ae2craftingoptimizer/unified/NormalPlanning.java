package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.crafting.CraftingCalculation;
import com.syaru.ae2craftingoptimizer.runtime.PlannerMixins;
import com.syaru.ae2craftingoptimizer.runtime.ThunderboltPlanning;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;

/**
 * AE2's own orders (terminal, export bus, interface: {@code beginCraftingCalculation}, any amount AE2 takes) planned
 * with ACO's planner. AE2 has just built its calculation, so its stock snapshot, its requester's permissions and
 * the construction hooks of other mods are AE2's; instead of AE2's calculation running in time slices on its pool,
 * ACO plans that snapshot there and hands back AE2's own plan type ({@link NormalOrder}). AE2's calculation, still
 * untouched, runs instead whenever ACO cannot stand for it: the setting off, a mixin of another mod ACO would pass
 * over ({@link PlannerMixins}), Thunderbolt's own engine chosen ({@link ThunderboltPlanning}), or a plan ACO cannot
 * give exactly (see {@link NormalOrder}).
 */
public final class NormalPlanning {
    private NormalPlanning() {
    }

    /** ACO's plan of {@code job} on {@code pool}, or null to let AE2 submit its calculation (server thread). */
    public static Future<ICraftingPlan> begin(IGrid grid, Level level, CraftingCalculation job,
            CalculationStrategy strategy) {
        if (!AcoFlags.ENABLE_NORMAL_PLANNER || !PlannerMixins.clear() || ThunderboltPlanning.engines(grid)) {
            return null;
        }
        MixinCalculation calculation = MixinCalculation.of(job, strategy == CalculationStrategy.CRAFT_LESS);
        if (calculation == null) {
            return null;
        }
        NormalOrder order = new NormalOrder(calculation, grid.getCraftingService(), level);
        return pool().submit(order::plan);
    }

    private static ExecutorService pool() {
        return com.syaru.ae2craftingoptimizer.mixin.CraftingServicePoolAccessor.aco$pool();
    }
}
