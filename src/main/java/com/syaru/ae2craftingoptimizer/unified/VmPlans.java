package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.CalculationStrategy;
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
 * A long-safe plan of ACO's planner ({@link BigPlan}) as AE2's {@code CraftingPlan} of a normal order: built by AE2's own
 * {@code CraftingSimulationState.buildCraftingPlan} from a state holding the plan's used, emitted and crafted amounts
 * and the plan's byte count, on a {@code CraftingCalculation} AE2's constructor makes for the order ({@link VmCalculation}),
 * holding the plan's missing amounts and reading the plan's simulation and multiple path flags.
 * Other mods' changes to the plan builder (ExtendedAE Plus' pattern scaling) thus apply as to AE2's own plans, and see
 * the flags of the plan they change. Built on the server thread, as AE2's constructor reads the grid's services.
 */
public final class VmPlans {
    private VmPlans() {
    }

    /**
     * The plan of the order {@code request} asked with {@code strategy}; every amount of {@code plan} fits a long
     * ({@link BigPlan#LONG_SAFE}), else {@link ArithmeticException}.
     */
    public static CraftingPlan build(NormalOrders.Request request, CalculationStrategy strategy, BigPlan plan) {
        return build(new VmCalculation(request, strategy, plan), plan);
    }

    private static CraftingPlan build(CraftingCalculation job, BigPlan plan) {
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
        CraftingPlan built = CraftingSimulationState.buildCraftingPlan(state, job, plan.amount().longValueExact());
        PlanSlots.keep(built, items);
        return built;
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
