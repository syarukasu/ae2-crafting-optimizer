package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingPlan;
import appeng.crafting.inv.CraftingSimulationState;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.Map;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * One of AE2's own orders, planned on its calculation's stock snapshot by ACO's planner ({@link BigCalculation}:
 * the compiled DAG VM, AE2's tree port where the VM does not apply) with AE2's strategy: the full amount, the
 * largest amount found by binary search ({@code CRAFT_LESS}), else a simulation. The plan becomes AE2's own: its
 * amounts recorded in a simulation state of AE2's over that snapshot and built by AE2's
 * {@code CraftingSimulationState.buildCraftingPlan} (where other mods' hooks on plans still apply). Its amounts,
 * crafts and flags are AE2's; its bytes are ACO's plan bytes ({@code BigPlan#bytes}). A plan over ACO's step
 * budget, beyond a long, or failing is left to AE2's calculation, which then runs as AE2 would have run it.
 */
public final class NormalOrder {
    private static final Logger LOG = LogUtils.getLogger();
    private final AeCalculation calc;
    private final CraftingCalculation job;
    private final ICraftingService service;
    private final Level level;

    public NormalOrder(AeCalculation calc, ICraftingService service, Level level) {
        this.calc = calc;
        this.job = calc.job();
        this.service = service;
        this.level = level;
    }

    /** ACO's plan as AE2's, else AE2's own calculation of the same order (a calculation thread). */
    public ICraftingPlan plan() {
        BigPlan plan = calculate();
        ICraftingPlan built = plan == null ? null : built(plan);
        return built != null ? built : calc.runAe2();
    }

    /** AE2's plan of {@code plan}; null (the calculation reset as AE2 built it) should AE2's types refuse it. */
    private ICraftingPlan built(BigPlan plan) {
        try {
            return toAe2(plan);
        } catch (RuntimeException failure) {
            LOG.warn("ACO could not hand over its plan of {}; AE2's calculation plans it", job.getOutput(), failure);
            job.getMissingItems().clear();
            calc.simulate(false);
            return null;
        }
    }

    private BigPlan calculate() {
        try {
            BigPlan plan = new BigCalculation(service, level, BigStock.ofSnapshot(calc.stock()), job.getOutput())
                    .run(BigInteger.valueOf(calc.amount()), calc.craftLess(), UnifiedPlanner.STEP_BUDGET);
            return exact(plan) ? plan : null;
        } catch (RuntimeException failure) {
            LOG.warn("ACO could not plan {}; AE2's calculation plans it", job.getOutput(), failure);
            return null;
        }
    }

    /** A plan AE2's own types hold exactly: within the step budget, every amount a long. */
    static boolean exact(BigPlan plan) {
        return !plan.is(BigPlan.TOO_COMPLEX) && !plan.is(BigPlan.STALE) && plan.is(BigPlan.LONG_SAFE);
    }

    /** The plan as AE2's {@code CraftingPlan}, through AE2's own state and {@code buildCraftingPlan}. */
    private ICraftingPlan toAe2(BigPlan plan) {
        CraftingSimulationState state = calc.state();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> used : plan.items().used().entries()) {
            state.extract(used.getKey(), used.getValue().longValueExact(), Actionable.MODULATE);
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> emitted : plan.items().emitted().entries()) {
            state.emitItems(emitted.getKey(), emitted.getValue().longValueExact());
        }
        for (Map.Entry<IPatternDetails, BigInteger> craft : plan.items().crafts().entrySet()) {
            state.addCrafting(craft.getKey(), craft.getValue().longValueExact());
        }
        state.addBytes(plan.ae2Bytes());
        calc.simulate(plan.is(BigPlan.SIMULATION));
        addAll(job.getMissingItems(), plan.items().missing());
        CraftingPlan built = CraftingSimulationState.buildCraftingPlan(state, job, plan.amount().longValueExact());
        return withPaths(built, plan.is(BigPlan.MULTIPLE_PATHS));
    }

    private static void addAll(KeyCounter into, BigCounter from) {
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : from.entries()) {
            into.add(entry.getKey(), entry.getValue().longValueExact());
        }
    }

    /** AE2 reads several paths from its tree, which ACO's plan never grew: the plan's own flag. */
    private static ICraftingPlan withPaths(CraftingPlan built, boolean multiplePaths) {
        if (built.multiplePaths() == multiplePaths) {
            return built;
        }
        return new CraftingPlan(built.finalOutput(), built.bytes(), built.simulation(), multiplePaths,
                built.usedItems(), built.emittedItems(), built.missingItems(), built.patternTimes());
    }
}
