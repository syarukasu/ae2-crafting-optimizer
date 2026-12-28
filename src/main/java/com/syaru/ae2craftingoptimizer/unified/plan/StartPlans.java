package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.hooks.ticking.TickHandler;
import com.google.common.collect.MapMaker;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningVetoes;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;

/**
 * A normal order's plan as it starts ({@code ICraftingService.submitJob}, server thread). A plan takes its items from the
 * network all at once or not at all, and a large one takes many keys whole: anything another order takes while the player
 * reads the plan fails the start. So the network is asked, per key the plan takes, what it gives now, and where that is
 * less the same order (the output and amount that were confirmed, nothing else) is planned again on what is there, as
 * ACO's own orders are before they start ({@link BigConfirmFlow}). The start stays one synchronous call: the planner
 * runs on the server thread, so only for a plan it made quickly ({@link #MOST_NANOS}), and only while the plannings of the
 * tick's starts together took no longer than that ({@link StartBudget}). Where the order can no longer be
 * made whole, the plan goes on as it was, and AE2 says which item is missing. A slower plan started from AE2's confirm
 * menu is planned again off the server thread, what it takes held for it meanwhile ({@link StartHolds}). Plans of others
 * are left alone.
 */
public final class StartPlans {
    /** The longest a plan may have taken, asked to built, to be made again while the server waits. */
    private static final long MOST_NANOS = 500_000_000L;
    private static final Logger LOG = LogUtils.getLogger();
    private static final StartBudget BUDGET = new StartBudget(MOST_NANOS);
    /** ACO's plans of normal orders with how long each took. Holds no requester: a menu holds its plan. */
    private static final ConcurrentMap<ICraftingPlan, Long> TOOK = new MapMaker().weakKeys().makeMap();

    private StartPlans() {
    }

    /** Remembers that ACO made {@code plan} in {@code nanos}. */
    static ICraftingPlan keep(ICraftingPlan plan, long nanos) {
        TOOK.put(plan, nanos);
        return plan;
    }

    /** Forgets that ACO made {@code plan}: it starts, or fails to, as any other. */
    static ICraftingPlan forget(ICraftingPlan plan) {
        TOOK.remove(plan);
        return plan;
    }

    /** Whether ACO made {@code plan}, too slowly for it to be made again while the server waits. */
    static boolean slow(ICraftingPlan plan) {
        Long took = TOOK.get(plan);
        return took != null && took > MOST_NANOS;
    }

    /** Whether {@code grid} gives {@code source} less of a key than {@code plan} takes. */
    static boolean isShort(ICraftingPlan plan, IGrid grid, IActionSource source) {
        return !shortfalls(plan, new Network(grid, source)).isEmpty();
    }

    /** The plan to start for {@code plan} on {@code grid}: itself while the network gives {@code source} all it takes. */
    public static ICraftingPlan current(ICraftingPlan plan, IGrid grid, IActionSource source) {
        if (source == null || !again(plan) || !PlanningTerms.allow(PlanningVetoes.gate(), grid)) {
            return plan;
        }
        long left = BUDGET.left(TickHandler.instance().getCurrentTick());
        long from = System.nanoTime();
        try {
            ICraftingPlan now = current(plan, new Network(grid, source), left);
            if (now != plan) {
                LOG.debug("ACO planned {} again at its start: the network gave less than the plan took", now.finalOutput());
                tell(source, "aco.order.start_replanned", now.finalOutput());
            }
            return now;
        } catch (RuntimeException failed) {
            LOG.warn("ACO could not plan {} again at its start; the plan starts as it was", plan.finalOutput(), failed);
            return plan;
        } finally {
            BUDGET.spend(System.nanoTime() - from);
        }
    }

    private static boolean again(ICraftingPlan plan) {
        Long took = plan == null || plan.simulation() ? null : TOOK.get(plan);
        return took != null && took <= MOST_NANOS;
    }

    /**
     * {@code plan}, or the same order planned on what {@code start}'s network gives; {@code plan} where none covers it, or
     * none was found in {@code nanos}: no planning begins after that.
     */
    static ICraftingPlan current(ICraftingPlan plan, Start start, long nanos) {
        long from = System.nanoTime();
        Object2LongOpenHashMap<AEKey> caps = new Object2LongOpenHashMap<>();
        ICraftingPlan now = plan;
        for (int round = 0; round <= NormalPlanFuture.MAX_REPLANS; round++) {
            Object2LongMap<AEKey> shortfalls = shortfalls(now, start);
            if (shortfalls.isEmpty()) {
                return now;
            }
            if (System.nanoTime() - from >= nanos) {
                return plan;
            }
            UsedStockCheck.merge(caps, shortfalls);
            BigPlan again = start.plan(plan.finalOutput(), caps);
            if (!PlanFailures.buildable(again) || again.is(BigPlan.SIMULATION)) {
                return plan;
            }
            now = start.build(again);
        }
        return plan;
    }

    /** What the network gives less of than {@code plan} takes, each key with what it gives. */
    private static Object2LongMap<AEKey> shortfalls(ICraftingPlan plan, Start start) {
        Object2LongOpenHashMap<AEKey> shortfalls = new Object2LongOpenHashMap<>();
        for (Object2LongMap.Entry<AEKey> used : plan.usedItems()) {
            long gives = start.gives(used.getKey(), used.getLongValue());
            if (gives < used.getLongValue()) {
                shortfalls.put(used.getKey(), Math.max(gives, 0L));
            }
        }
        return shortfalls;
    }

    /** The player who starts the order of {@code output}, if a player does, is told {@code message} about it. */
    static void tell(IActionSource source, String message, GenericStack output) {
        tell(source, message, output.what(), output.amount());
    }

    /** The player who starts an order of {@code amount} of {@code what}, if a player does, is told {@code message}. */
    static void tell(IActionSource source, String message, AEKey what, Object amount) {
        Player player = source.player().orElse(null);
        if (player != null) {
            player.sendSystemMessage(Component.translatable(message, what.getDisplayName(), amount));
        }
    }

    /** What a start asks of the network and the planner. */
    interface Start {
        /** How much of {@code amount} the network gives now ({@code SIMULATE}). */
        long gives(AEKey key, long amount);

        /** {@code output} planned on what the network holds now, no key counted above its amount in {@code caps}. */
        BigPlan plan(GenericStack output, Object2LongMap<AEKey> caps);

        /** {@code plan} as AE2's. */
        ICraftingPlan build(BigPlan plan);
    }

    /** A start on a grid, by an action source. */
    private record Network(IGrid grid, IActionSource source) implements Start, ICraftingSimulationRequester {
        @Override
        public long gives(AEKey key, long amount) {
            return grid.getStorageService().getInventory().extract(key, amount, Actionable.SIMULATE, source);
        }

        @Override
        public BigPlan plan(GenericStack output, Object2LongMap<AEKey> caps) {
            return UnifiedPlanner.now(grid, output.what(), BigInteger.valueOf(output.amount()),
                    new NormalStock(false, source, caps));
        }

        @Override
        public ICraftingPlan build(BigPlan plan) {
            IGridNode pivot = grid.getPivot();
            NormalOrders.Request request = new NormalOrders.Request(grid, pivot == null ? null : pivot.getLevel(), this,
                    new GenericStack(plan.what(), plan.amount().longValueExact()));
            return PlanningTerms.finished(PlanningVetoes.gate(),
                    VmPlans.build(request, CalculationStrategy.REPORT_MISSING_ITEMS, plan));
        }

        @Override
        public IActionSource getActionSource() {
            return source;
        }

        @Override
        public IGridNode getGridNode() {
            return grid.getPivot();
        }
    }
}
