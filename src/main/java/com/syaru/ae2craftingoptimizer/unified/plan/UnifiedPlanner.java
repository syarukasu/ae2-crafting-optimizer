package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.exec.AddOns;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.submit.PlanSlots;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * Plans with ACO's planner ({@link BigCalculation}, exact amounts) on a snapshot of the grid's
 * stock, then emits the {@link UnifiedPlan} directly: used items become the network extraction,
 * crafts become tasks in AE2's own order (the planner's insertion-ordered craft map), each with what the planner chose
 * for its input slots ({@link PlanSlots}). The calculation
 * may run off the server thread, as AE2's does; ids are assigned on the server thread only. Items the plan
 * relies on level emitters for are part of the plan, as AE2's {@code emittedItems}: the job awaits them.
 */
public final class UnifiedPlanner {
    /**
     * The planner threads: one per spare core (at least two), idle ones let go. An order waiting for a thread plans on
     * a snapshot taken when it was asked, so too few threads would make parallel orders wait until their snapshots
     * are stale and plan twice.
     */
    private static final ExecutorService PLANNERS = Threads.of("ACO v3 planner",
            Math.max(2, Runtime.getRuntime().availableProcessors() - 1));

    private UnifiedPlanner() {
    }

    /**
     * Snapshots the stock now (server thread), calculates on the planner threads and converts the plan
     * back on the server thread (the calling thread when no server runs). Never blocks the caller. The planner threads
     * ask nothing of the grid's patterns or crafting service themselves: the server thread answers for them
     * ({@code PlanWorld}), as AE2's calculation asks only while the server thread waits for it.
     */
    public static CompletableFuture<UnifiedPlan> plan(IGrid grid, AEKey what, BigInteger amount) {
        return calculate(grid, what, amount).thenApplyAsync(UnifiedPlanner::convert, serverThread());
    }

    /** The server thread, as an executor (the calling thread when no server runs). */
    static Executor serverThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null ? server : Runnable::run;
    }

    /**
     * Snapshots the stock and opens the registered planner policies' sessions now (server thread), and
     * calculates on the planner threads. Cancelling the future stops the calculation: the attempt in progress
     * ends at its next step, and no run on a fresh snapshot starts after it.
     */
    public static CompletableFuture<BigPlan> calculate(IGrid grid, AEKey what, BigInteger amount) {
        return calculate(grid, what, amount, false);
    }

    /** {@link #calculate(IGrid, AEKey, BigInteger)} with AE2's strategy: with {@code craftLess}, AE2's CRAFT_LESS. */
    public static CompletableFuture<BigPlan> calculate(IGrid grid, AEKey what, BigInteger amount, boolean craftLess) {
        return start(grid, what, new Attempt(new PlannerRuns(PLANNERS), amount, craftLess, new Reading(null, null)));
    }

    /**
     * One of ACO's own orders ({@link BigConfirmFlow}) planned again: as {@link #calculate(IGrid, AEKey, BigInteger)},
     * no key counted above its amount in {@code caps} (what the network was found to give less of).
     */
    static CompletableFuture<BigPlan> calculate(IGrid grid, AEKey what, BigInteger amount,
            Object2LongMap<AEKey> caps) {
        return start(grid, what, new Attempt(new PlannerRuns(PLANNERS), amount, false, new Reading(null, caps)));
    }

    /**
     * A normal order's calculation ({@code beginCraftingCalculation}): on the stock AE2's calculation would read for its
     * requester ({@link NormalStock}), with the registered planner policies' sessions, as the mods behind them have AE2's
     * calculation split the same outputs.
     */
    public static CompletableFuture<BigPlan> calculate(IGrid grid, AEKey what, BigInteger amount, NormalStock stock) {
        return start(grid, what, new Attempt(new PlannerRuns(PLANNERS), amount, stock.craftLess(),
                new Reading(stock, null)));
    }

    /**
     * {@code amount} of {@code what} planned here and now, on the server thread, as a normal order: for a plan made again as
     * it starts ({@link StartPlans}). The thread that takes the snapshot plans, so it answers every question itself.
     */
    static BigPlan now(IGrid grid, AEKey what, BigInteger amount, NormalStock stock) {
        Reading reading = new Reading(stock, null);
        BigPlan plan = calculation(grid, what, true, reading).run(amount, stock.craftLess());
        return plan.is(BigPlan.STALE) ? calculation(grid, what, false, reading).run(amount, stock.craftLess()) : plan;
    }

    private static CompletableFuture<BigPlan> start(IGrid grid, AEKey what, Attempt attempt) {
        CompletableFuture<BigPlan> first = attempt.plan(calculation(grid, what, true, attempt.reading()));
        return attempt.runs().stoppedWith(first.thenCompose(plan -> plan.is(BigPlan.STALE)
                ? CompletableFuture.supplyAsync(() -> calculation(grid, what, false, attempt.reading()), serverThread())
                        .thenCompose(attempt::plan)
                : CompletableFuture.completedFuture(plan)));
    }

    /**
     * The runs of one calculation; cancelling the calculation interrupts the one in progress ({@link PlannerRuns}),
     * each on a snapshot read as {@code reading} says.
     */
    private record Attempt(PlannerRuns runs, BigInteger amount, boolean craftLess, Reading reading) {
        /**
         * Plans on the planner threads; a run that ended on a question the server thread had not answered yet runs again,
         * once the server thread has answered it, on the same stock ({@link BigCalculation#retry}).
         */
        CompletableFuture<BigPlan> plan(BigCalculation calculation) {
            return runs.run(() -> calculation.run(amount, craftLess)).thenCompose(plan ->
                    calculation.missed()
                            ? CompletableFuture.supplyAsync(calculation::retry, serverThread()).thenCompose(this::plan)
                            : CompletableFuture.completedFuture(plan));
        }
    }

    /**
     * How a calculation reads the grid's stock: as a normal order's ({@code normal}, null for ACO's own orders), and no
     * key above its amount in {@code caps} (null: none).
     */
    private record Reading(NormalStock normal, Object2LongMap<AEKey> caps) {
        /** Caps the snapshot as the normal order's stock and {@code caps} say. */
        void cap(BigStock stock) {
            if (normal != null) {
                normal.cap(stock);
            }
            if (caps != null) {
                new NormalStock(false, null, caps).cap(stock);
            }
        }
    }

    /**
     * The calculation on a snapshot of the grid's stock (server thread): AE2's cached inventory read
     * directly (no intermediate copy), or a normal order's {@link NormalStock}, and only the families a cached recipe
     * graph of {@code what} reads when {@code subset} allows it and no planner policy takes part. Every order opens the
     * registered planner policies' sessions.
     */
    private static BigCalculation calculation(IGrid grid, AEKey what, boolean subset, Reading reading) {
        NormalStock normal = reading.normal();
        List<AcoPlannerSession> sessions = AddOns.registry().openPlannerSessions(grid, what);
        KeyCounter cached = normal == null ? grid.getStorageService().getCachedInventory() : normal.read(grid);
        ICraftingService service = grid.getCraftingService();
        BigStock stock = subset ? BigStock.snapshot(service, cached, what, !sessions.isEmpty()) : BigStock.of(cached);
        reading.cap(stock);
        IGridNode pivot = grid.getPivot();
        Level level = pivot == null ? null : pivot.getLevel();
        BigCalculation calculation = new BigCalculation(service, level, stock, what);
        calculation.attachPolicySessions(sessions);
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
        for (Object2ObjectMap.Entry<AEKey, BigInteger> emitted : plan.items().emitted().entries()) {
            builder.addEmitted(KeyIndex.GLOBAL.idOf(emitted.getKey()), emitted.getValue());
        }
        for (Map.Entry<IPatternDetails, BigInteger> craft : plan.items().crafts().entrySet()) {
            builder.addTask(PatternIds.id(craft.getKey()), craft.getValue(),
                    PlanSlots.takes(plan.items(), craft.getKey()));
        }
        return builder.build(plan.bytes(), !complete(plan));
    }

    /** A plan a job can run: computed and not a simulation. Emitted items are awaited by the job, as AE2's. */
    private static boolean complete(BigPlan plan) {
        return plan.known() && !plan.is(BigPlan.SIMULATION);
    }

    /**
     * Daemon thread pools of the planners: a fixed number of threads, each let go after a minute idle, so that a server
     * with no order holds none.
     */
    private static final class Threads {
        private static final long IDLE_SECONDS = 60L;

        private Threads() {
        }

        /** At most {@code threads} threads named {@code name}; further work waits in order. */
        static ExecutorService of(String name, int threads) {
            ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, IDLE_SECONDS, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(), runnable -> {
                        Thread thread = new Thread(runnable, name);
                        thread.setDaemon(true);
                        return thread;
                    });
            pool.allowCoreThreadTimeOut(true);
            return pool;
        }
    }
}
