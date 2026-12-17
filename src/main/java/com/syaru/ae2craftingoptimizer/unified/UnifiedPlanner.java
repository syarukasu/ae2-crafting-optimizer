package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Plans with ACO's exact port of AE2's planner ({@link BigCalculation}) on a snapshot of the grid's
 * stock, then emits the {@link UnifiedPlan} directly: used items become the network extraction,
 * crafts become tasks in AE2's own order (the planner's insertion-ordered craft map). The calculation
 * may run off the server thread, as AE2's does; ids are assigned on the server thread only. A plan
 * that relies on emitted items (level emitters) is not supported and counts as incomplete.
 */
public final class UnifiedPlanner {
    /** Planner steps allowed per attempt before a plan counts as too complex. */
    public static final long STEP_BUDGET = 2_000_000;
    private static final ExecutorService PLANNERS = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "ACO v3 planner");
        thread.setDaemon(true);
        return thread;
    });

    private UnifiedPlanner() {
    }

    /**
     * Snapshots the stock now (server thread), calculates on the planner threads and converts the plan
     * back on the server thread (the calling thread when no server runs). Never blocks the caller.
     */
    public static CompletableFuture<UnifiedPlan> plan(IGrid grid, AEKey what, BigInteger amount) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        Executor serverThread = server != null ? server : Runnable::run;
        return calculate(grid, what, amount).thenApplyAsync(UnifiedPlanner::convert, serverThread);
    }

    /**
     * Snapshots the stock and opens the registered planner policies' sessions now (server thread), and
     * calculates on the planner threads.
     */
    public static CompletableFuture<BigPlan> calculate(IGrid grid, AEKey what, BigInteger amount) {
        BigCalculation calculation = calculation(grid, what);
        return CompletableFuture.supplyAsync(() -> calculation.run(amount, false, STEP_BUDGET), PLANNERS);
    }

    private static BigCalculation calculation(IGrid grid, AEKey what) {
        KeyCounter stock = new KeyCounter();
        stock.addAll(grid.getStorageService().getCachedInventory());
        IGridNode pivot = grid.getPivot();
        Level level = pivot == null ? null : pivot.getLevel();
        BigCalculation calculation = new BigCalculation(grid.getCraftingService(), level, BigStock.of(stock), what);
        calculation.attachPolicySessions(AcoV5.registry().openPlannerSessions(grid, what));
        return calculation;
    }

    /** The plan as a {@link UnifiedPlan} over global ids (server thread). */
    public static UnifiedPlan convert(BigPlan plan) {
        UnifiedPlanBuilder builder = new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(plan.what()), plan.amount());
        for (Object2ObjectMap.Entry<AEKey, BigInteger> used : plan.items().used().entries()) {
            builder.addExtracted(KeyIndex.GLOBAL.idOf(used.getKey()), used.getValue());
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> missing : plan.items().missing().entries()) {
            builder.addMissing(KeyIndex.GLOBAL.idOf(missing.getKey()), missing.getValue());
        }
        for (Map.Entry<IPatternDetails, BigInteger> craft : plan.items().crafts().entrySet()) {
            builder.addTask(PatternIds.id(craft.getKey()), craft.getValue());
        }
        return builder.build(plan.bytes(), !complete(plan));
    }

    private static boolean complete(BigPlan plan) {
        BigCounter emitted = plan.items().emitted();
        return !plan.is(BigPlan.SIMULATION) && !plan.is(BigPlan.TOO_COMPLEX) && emitted.isEmpty();
    }
}
