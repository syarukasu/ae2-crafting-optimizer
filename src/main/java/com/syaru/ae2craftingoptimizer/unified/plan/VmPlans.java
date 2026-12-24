package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingPlan;
import appeng.crafting.inv.CraftingSimulationState;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.unified.submit.PlanSlots;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Map;

/**
 * A long-safe plan of ACO's planner ({@link BigPlan}) as AE2's {@code CraftingPlan} of a normal order: built by AE2's own
 * {@code CraftingSimulationState.buildCraftingPlan} from a state holding the plan's used, emitted and crafted amounts
 * and the plan's byte count, on a {@code CraftingCalculation} AE2's constructor makes for the order ({@link Calculation}),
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
        return build(new Calculation(request, strategy, plan), plan);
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

    /**
     * The calculation a normal order's VM plan is built on ({@link VmPlans}): made by AE2's own constructor (other mods'
     * constructor hooks run as for AE2's), and reading, as a calculation that ran, the simulation and multiple path flags
     * of the plan, so that AE2's {@code buildCraftingPlan} and every hook on it see the flags of the plan being built. It
     * is never run: its requester has no action source, so AE2's constructor copies no network inventory into it. Making
     * it is O(1) however deep the order's patterns go: AE2's constructor (15.4.10) makes the root node of its tree alone,
     * asking the crafting service about the output key only, and a node makes its children only when the tree is
     * requested, which a calculation that is never run never is.
     */
    private static final class Calculation extends CraftingCalculation {
        private final boolean simulation;
        private final boolean paths;

        Calculation(NormalOrders.Request request, CalculationStrategy strategy, BigPlan plan) {
            super(request.level(), request.grid(), new Unsourced(request.requester()), request.output(), strategy);
            this.simulation = plan.is(BigPlan.SIMULATION);
            this.paths = plan.is(BigPlan.MULTIPLE_PATHS);
        }

        @Override
        public boolean isSimulation() {
            return simulation;
        }

        @Override
        public boolean hasMultiplePaths() {
            return paths;
        }

        /** The VM planned the order; this calculation only carries its plan. */
        @Override
        public ICraftingPlan run() {
            throw new IllegalStateException("a VM plan's calculation is not run");
        }

        /** The order's requester (null: none) without its action source: AE2's constructor then reads no stock. */
        private record Unsourced(ICraftingSimulationRequester requester) implements ICraftingSimulationRequester {
            @Override
            public IActionSource getActionSource() {
                return null;
            }

            @Override
            public IGridNode getGridNode() {
                return requester == null ? null : requester.getGridNode();
            }
        }
    }
}
