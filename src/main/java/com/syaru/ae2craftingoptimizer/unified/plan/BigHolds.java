package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.order.AmountText;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.slf4j.Logger;

/**
 * The start of an order beyond AE2's int ({@link BigConfirmFlow}) whose plan takes more than the network gives by now: as
 * {@link StartHolds} does for a normal order, what is left of its items is held ({@link HeldStock}) while the same order is
 * planned again on them and the network's, and it starts with them. However long the first plan took: the menu waits for
 * these orders' plans anyway. An order takes at most a long of a key at its start, held whole. Server thread only, but for
 * the planning.
 */
final class BigHolds {
    private static final Logger LOG = LogUtils.getLogger();

    private BigHolds() {
    }

    /** Whether {@code order} is planned again before it starts, what is left of its plan's items held for it meanwhile. */
    static boolean begin(IGrid grid, IActionSource source, BigConfirm order) {
        BigCounter used = order.plan().items().used();
        if (source == null || UsedStockCheck.shortfalls(grid.getStorageService().getInventory(), source, used, false)
                .isEmpty()) {
            return false;
        }
        IGridNode pivot = grid.getPivot();
        HeldStock held = new HeldStock(grid, pivot == null ? null : pivot.getLevel(), source);
        try {
            order.holding(held, held.takeAll(used), caps -> again(grid, source, order, caps));
        } catch (RuntimeException failed) {
            LOG.warn("ACO could not plan {} again at its start; the plan starts as it was", order.what(), failed);
            held.giveBack();
            return false;
        }
        LOG.debug("ACO holds the items of {} and plans it again: the network gave less than the plan took", order.what());
        tell(source, "aco.order.start_held", order);
        return true;
    }

    /** {@code order} planned on what the network and the order hold now, no key counted above its amount in {@code caps}. */
    static CompletableFuture<BigPlan> again(IGrid grid, IActionSource source, BigConfirm order,
            Object2LongMap<AEKey> caps) {
        return UnifiedPlanner.calculate(grid, order.what(), order.amount(),
                new NormalStock(false, source, caps, order.held()));
    }

    /**
     * Holds what {@code plan} takes too; the keys it gets less of, each with what is held. A plan that lacks items anyway
     * takes nothing more.
     */
    static Object2LongMap<AEKey> lacking(HeldStock held, BigPlan plan) {
        return plan.is(BigPlan.SIMULATION) ? Object2LongMaps.emptyMap() : held.takeAll(plan.items().used());
    }

    /** {@code submit} with what is held for {@code order} in the network; what it leaves goes back, however it ends. */
    static AcoSubmitResult submit(IActionSource source, BigConfirm order, Supplier<AcoSubmitResult> submit) {
        HeldStock held = order.held();
        if (held == null) {
            return submit.get();
        }
        AcoSubmitResult result;
        try {
            result = held.spend(submit);
        } finally {
            order.release();
        }
        if (result.isAccepted()) {
            tell(source, "aco.order.start_replanned", order);
        }
        return result;
    }

    /** The new plan of {@code order} lacks items: everything held for it goes back, and the player is told. */
    static void lacks(IActionSource source, BigConfirm order) {
        if (order.held() != null) {
            order.release();
            tell(source, "aco.order.start_short", order);
        }
    }

    private static void tell(IActionSource source, String message, BigConfirm order) {
        StartPlans.tell(source, message, order.what(), AmountText.readable(new BigDecimal(order.amount())));
    }
}
