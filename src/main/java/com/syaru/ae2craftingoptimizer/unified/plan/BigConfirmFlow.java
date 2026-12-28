package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CraftingSubmitErrorCode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.core.AEConfig;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.CraftConfirmPlanPacket;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.hooks.ticking.TickHandler;
import appeng.menu.AEBaseMenu;
import appeng.menu.me.crafting.CraftAmountMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.order.AmountRestoreMessage;
import com.syaru.ae2craftingoptimizer.order.OrderNetwork;
import com.syaru.ae2craftingoptimizer.order.PlanSummary;
import com.syaru.ae2craftingoptimizer.order.PlanSummaryMessage;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * AE2's confirm menu for an order beyond its int (server thread): plans with {@link UnifiedPlanner} off
 * the server thread, checks that the network gives the player what the plan takes (planning again with a short key
 * capped, as a normal order does, before anything is shown or started: {@link BigConfirm#replans}), shows AE2's summary
 * (saturated longs, for its table and CPU list) beside the exact one, lists the CPUs that take the plan's exact bytes, and starts it as one unified job
 * ({@link UnifiedSubmit}) on the chosen CPU or, on automatic, the one AE2 would pick for the player; a
 * quantum computer's capacity is AQE's exact BigInteger. An order whose items moved while its plan was shown is planned
 * again as it starts, what is left of them held for it, and then starts by itself ({@link BigHolds}).
 */
public final class BigConfirmFlow {
    private BigConfirmFlow() {
    }

    /** The grid of a menu's host, or null. */
    public static IGrid grid(AEBaseMenu menu) {
        if (!(menu.getTarget() instanceof IActionHost host)) {
            return null;
        }
        IGridNode node = host.getActionableNode();
        return node == null ? null : node.getGrid();
    }

    public static void begin(CraftConfirmMenu menu, BigConfirm order) {
        IGrid grid = grid(menu);
        if (grid == null) {
            order.cancel();
            return;
        }
        order.cancel();
        order.planning(UnifiedPlanner.calculate(grid, order.what(), order.amount()));
    }

    /** After AE2's {@code broadcastChanges}: shows a finished plan, and starts it when asked to, on {@code selectedCpu}. */
    public static void poll(CraftConfirmMenu menu, BigConfirm order, ICraftingCPU selectedCpu) {
        CompletableFuture<BigPlan> pending = order.pending();
        if (pending == null || !pending.isDone()) {
            return;
        }
        BigPlan plan = pending.handle((result, error) -> result).join();
        IGrid grid = grid(menu);
        try {
            if (grid != null && order.replans(plan, shortfalls(grid, menu, order, plan), caps -> replanned(grid, menu, order, caps))) {
                return;
            }
        } catch (RuntimeException failed) {
            // Another mod's storage or pattern: the order ends as one that could not be planned, not the server's tick.
            PlanFailures.replanning(plan, failed);
            order.planned(null);
            fail(menu, order, "aco.order.failed");
            return;
        }
        order.planned(plan);
        if (grid == null) {
            order.release();
            return;
        }
        planned(menu, order, grid, selectedCpu);
    }

    private static CompletableFuture<BigPlan> replanned(IGrid grid, CraftConfirmMenu menu, BigConfirm order,
            Object2LongMap<AEKey> caps) {
        return order.held() == null ? UnifiedPlanner.calculate(grid, order.what(), order.amount(), caps)
                : BigHolds.again(grid, menu.getActionSource(), order, caps);
    }

    /**
     * What the network gives the menu's player less of than finished {@code plan} takes ({@link UsedStockCheck}, used
     * keys only, {@code SIMULATE}): nothing where the plan is not known, the menu has no action source or AE2's config
     * already plans on simulated extraction. An order that is starting takes it at once ({@link BigHolds#lacking}).
     */
    private static Object2LongMap<AEKey> shortfalls(IGrid grid, CraftConfirmMenu menu, BigConfirm order, BigPlan plan) {
        if (plan == null || !plan.known()) {
            return new Object2LongOpenHashMap<>();
        }
        if (order.held() != null) {
            return BigHolds.lacking(order.held(), plan);
        }
        return UsedStockCheck.shortfalls(grid.getStorageService().getInventory(), menu.getActionSource(),
                plan.items().used(), AEConfig.instance().isCraftingSimulatedExtraction());
    }

    private static void planned(CraftConfirmMenu menu, BigConfirm order, IGrid grid, ICraftingCPU selectedCpu) {
        BigPlan plan = order.plan();
        if (plan == null || !plan.known()) {
            fail(menu, order, plan == null ? "aco.order.failed" : "aco.order.unfinished");
            return;
        }
        PlanSummary summary = PlanSummary.of(plan);
        menu.setPlan(ShownPlans.of(plan, summary, grid, menu.getActionSource()));
        show(menu, summary);
        if (summary.simulation()) {
            BigHolds.lacks(menu.getActionSource(), order);
        } else if (order.held() != null) {
            launch(menu, order, grid, selectedCpu);
        } else if (menu.isAutoStart()) {
            start(menu, order, selectedCpu);
        }
    }

    private static void show(CraftConfirmMenu menu, PlanSummary summary) {
        if (menu.getPlayer() instanceof ServerPlayer player) {
            OrderNetwork.toPlayer(player, new PlanSummaryMessage(menu.containerId, summary));
            NetworkHandler.instance().sendTo(new CraftConfirmPlanPacket(menu.getPlan()), player);
        }
    }

    private static void fail(CraftConfirmMenu menu, BigConfirm order, String reason) {
        menu.getPlayer().sendSystemMessage(Component.translatable(reason));
        back(menu, order);
    }

    /**
     * AE2's start button: submits the plan, then returns to the terminal, or shows why not. A plan whose items moved is made
     * again first ({@link BigHolds}), and {@link #poll} starts the new one.
     */
    public static void start(CraftConfirmMenu menu, BigConfirm order, ICraftingCPU selectedCpu) {
        menu.clearError();
        BigPlan plan = order.plan();
        IGrid grid = grid(menu);
        if (plan == null || grid == null || !PlanSummary.startable(plan)) {
            return;
        }
        menu.setAutoStart(false);
        if (!BigHolds.begin(grid, menu.getActionSource(), order)) {
            launch(menu, order, grid, selectedCpu);
        }
    }

    private static void launch(CraftConfirmMenu menu, BigConfirm order, IGrid grid, ICraftingCPU selectedCpu) {
        AcoSubmitResult result = BigHolds.submit(menu.getActionSource(), order,
                () -> submit(grid, menu, order.plan(), slot(selectedCpu)));
        if (result.isAccepted()) {
            menu.getHost().returnToMainMenu(menu.getPlayer(), menu);
            return;
        }
        menu.submitError = new CraftConfirmMenu.SyncableSubmitResult(CraftingSubmitResult.simpleError(code(result)));
    }

    /** AE2's error for a rejected submit: no CPU, else an incomplete plan (stock gone, amount too large). */
    private static CraftingSubmitErrorCode code(AcoSubmitResult result) {
        return result.status() == AcoSubmitResult.Status.NO_AVAILABLE_CPU
                ? CraftingSubmitErrorCode.NO_CPU_FOUND : CraftingSubmitErrorCode.INCOMPLETE_PLAN;
    }

    private static AcoSubmitResult submit(IGrid grid, CraftConfirmMenu menu, BigPlan plan, int slot) {
        UnifiedPlan unified;
        try {
            unified = UnifiedPlanner.convert(plan);
        } catch (ArithmeticException | IllegalArgumentException outOfRange) {
            return AcoSubmitResult.rejected(AcoSubmitResult.Status.AMOUNT_EXCEEDS_LIMIT);
        }
        return UnifiedSubmit.submit(grid, unified, slot, menu.getActionSource(),
                TickHandler.instance().getCurrentTick());
    }

    /** The v3 slot of the CPU chosen on the screen, or -1 (automatic). */
    private static int slot(ICraftingCPU cpu) {
        UnifiedHost host = cpu == null ? null : UnifiedHost.of(cpu);
        return host == null ? -1 : host.aco$jobs().slotId();
    }

    /** AE2's replan button: plans the same order again. */
    public static void replan(CraftConfirmMenu menu, BigConfirm order) {
        menu.clearError();
        begin(menu, order);
    }

    /** AE2's back button: reopens the amount menu with the order's exact amount in its field. */
    public static void back(CraftConfirmMenu menu, BigConfirm order) {
        menu.clearError();
        order.cancel();
        if (!(menu.getPlayer() instanceof ServerPlayer player) || menu.getLocator() == null) {
            return;
        }
        CraftAmountMenu.open(player, menu.getLocator(), order.what(), 1);
        if (player.containerMenu instanceof CraftAmountMenu reopened) {
            OrderNetwork.toPlayer(player, new AmountRestoreMessage(reopened.containerId, order.amount()));
        }
    }

    /** AE2's CPU list: a CPU is listed when it takes the plan's exact bytes now (any CPU while planning). */
    public static boolean fits(ICraftingCPU cpu, BigConfirm order) {
        BigPlan plan = order.plan();
        return plan == null || UnifiedSubmit.takes(cpu, plan.bytes());
    }

    /** Stops an order's planning, and gives back what is held for it, when its menu closes or plans one of AE2's own. */
    public static void end(BigConfirm order) {
        if (order != null) {
            order.cancel();
        }
    }
}
