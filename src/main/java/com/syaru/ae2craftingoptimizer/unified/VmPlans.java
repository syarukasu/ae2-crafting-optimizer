package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingPlan;
import appeng.crafting.inv.CraftingSimulationState;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Map;

/**
 * A long-safe plan of the DAG VM ({@link BigPlan}) as AE2's {@code CraftingPlan} of a normal order: built by AE2's own
 * {@code CraftingSimulationState.buildCraftingPlan} from a state holding the plan's used, emitted and crafted amounts
 * and AE2's byte count, on the {@code CraftingCalculation} AE2's constructor made for the order, holding the plan's
 * missing amounts. Other mods' changes to the plan builder (ExtendedAE Plus' pattern scaling) thus apply as to AE2's
 * own plans. The builder reads the simulation and multiple path flags from a calculation that ran; the VM's flags,
 * which equal AE2's, are set on the record.
 */
public final class VmPlans {
    private VmPlans() {
    }

    /**
     * The plan of {@code job} (not run); every amount of {@code plan} fits a long ({@link BigPlan#LONG_SAFE}), else
     * {@link ArithmeticException}.
     */
    public static CraftingPlan build(CraftingCalculation job, BigPlan plan) {
        BigPlan.Items items = plan.items();
        PlanState state = new PlanState(items.used());
        state.takeAll();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> emitted : items.emitted().entries()) {
            state.emitItems(emitted.getKey(), emitted.getValue().longValueExact());
        }
        for (Map.Entry<IPatternDetails, BigInteger> craft : items.crafts().entrySet()) {
            state.addCrafting(craft.getKey(), craft.getValue().longValueExact());
        }
        state.addBytes(plan.ae2Bytes());
        KeyCounter missing = job.getMissingItems();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : items.missing().entries()) {
            missing.add(entry.getKey(), entry.getValue().longValueExact());
        }
        return flags(CraftingSimulationState.buildCraftingPlan(state, job, plan.amount().longValueExact()), plan);
    }

    private static CraftingPlan flags(CraftingPlan built, BigPlan plan) {
        boolean simulation = plan.is(BigPlan.SIMULATION);
        boolean paths = plan.is(BigPlan.MULTIPLE_PATHS);
        if (built.simulation() == simulation && built.multiplePaths() == paths) {
            return built;
        }
        return new CraftingPlan(built.finalOutput(), built.bytes(), simulation, paths, built.usedItems(),
                built.emittedItems(), built.missingItems(), built.patternTimes());
    }

    /**
     * AE2's simulation state over a parent holding exactly the plan's used amounts: taking each of them whole records
     * it in the state's required extraction, as AE2's own attempt records what it took from the network.
     */
    private static final class PlanState extends CraftingSimulationState {
        private final KeyCounter used = new KeyCounter();
        private final BigCounter amounts;

        PlanState(BigCounter amounts) {
            this.amounts = amounts;
            for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : amounts.entries()) {
                used.add(entry.getKey(), entry.getValue().longValueExact());
            }
        }

        /** Takes every used amount, in the plan's order. */
        void takeAll() {
            for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : amounts.entries()) {
                extract(entry.getKey(), entry.getValue().longValueExact(), Actionable.MODULATE);
            }
        }

        @Override
        protected long simulateExtractParent(AEKey what, long amount) {
            return Math.min(used.get(what), amount);
        }

        @Override
        protected Iterable<AEKey> findFuzzyParent(AEKey input) {
            ObjectArrayList<AEKey> keys = new ObjectArrayList<>();
            for (Object2LongMap.Entry<AEKey> entry : used.findFuzzy(input, FuzzyMode.IGNORE_ALL)) {
                keys.add(entry.getKey());
            }
            return keys;
        }
    }
}
