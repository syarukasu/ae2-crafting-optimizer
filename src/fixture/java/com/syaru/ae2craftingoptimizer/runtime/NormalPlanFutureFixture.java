package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.plan.BigConfirm;
import com.syaru.ae2craftingoptimizer.unified.plan.PlanFutureProbe;
import com.syaru.ae2craftingoptimizer.unified.plan.PlannerRuns;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A normal order's future without AE2's own calculation (3.0.3): cancelling it cancels ACO's planning and stops the
 * planner run in progress; a plan ACO's planner could not make (stale, beyond a long), a planning that
 * failed and a build that threw end the future exceptionally at once, on the calling (server) thread, with the reason
 * in its message, and no class of the future refers to AE2's {@code CraftingCalculation}; the failure log writes the
 * first failure of a key and reason, then one a minute with how many it left out, and remembers a bounded number of
 * keys; a plan that counts on stock the network does not give is planned again on capped stock, at most
 * {@link PlanFutureProbe#maxReplans()} times.
 */
public final class NormalPlanFutureFixture {
    private NormalPlanFutureFixture() {
    }

    public static void main(String[] args) throws Exception {
        FixtureSupport.markBootstrapped();
        cancelReachesPlanning();
        cancelStopsTheRun();
        interruptEndsTheAttempt();
        noBoundEndsAPlan();
        cancelledPlanBuildsNothing();
        unplannableEndsAtOnce();
        failuresEndTheFuture();
        noAe2Calculation();
        logIsThinned();
        replannedOnShortStock();
        replansAreBounded();
        cancelReachesTheReplan();
        failuresOfTheReplanEndIt();
        bigOrderReplans();
        System.out.println("Normal plan future fixture passed (cancel reaches the planning and stops its run; no "
                + "bound ends a plan; stale and wide plans, a failed planning and a failed build end the order at once, with no "
                + "AE2 calculation; the failure log writes one line a minute per key and remembers at most "
                + PlanFutureProbe.maxLogKeys() + " keys; short stock plans again, at most "
                + PlanFutureProbe.maxReplans() + " times; so does an order beyond a long, before it shows or starts)");
    }

    private static AEKey key(String name, int id) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, id, 0);
    }

    /** Cancelling the order cancels the planning it waits on. */
    private static void cancelReachesPlanning() {
        CompletableFuture<BigPlan> planning = new CompletableFuture<>();
        Future<ICraftingPlan> order = PlanFutureProbe.start(plan -> {
            throw new AssertionError("not built");
        }, planning);
        check(order.cancel(true), "the order is cancelled");
        check(planning.isCancelled(), "cancelling the order cancels the planning");
        check(order.isCancelled() && order.isDone(), "the order reads as cancelled");
    }

    /** A run in progress is interrupted; a run started after the cancel never runs. */
    private static void cancelStopsTheRun() throws InterruptedException {
        ExecutorService threads = Executors.newSingleThreadExecutor();
        PlannerRuns runs = new PlannerRuns(threads);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        CompletableFuture<String> first = runs.run(() -> spin(started, stopped));
        CompletableFuture<String> result = runs.stoppedWith(first.thenCompose(value -> runs.run(() -> "again")));
        check(started.await(10, TimeUnit.SECONDS), "the run started");
        check(result.cancel(true), "the calculation is cancelled while its run is in progress");
        check(stopped.await(10, TimeUnit.SECONDS), "cancelling the calculation interrupts its run");
        AtomicBoolean ran = new AtomicBoolean();
        CompletableFuture<Boolean> late = runs.run(() -> ran.getAndSet(true));
        threads.shutdown();
        check(threads.awaitTermination(10, TimeUnit.SECONDS), "the planner thread ends");
        check(late.isCancelled() && !ran.get(), "a run started after the cancel never runs");
    }

    private static String spin(CountDownLatch started, CountDownLatch stopped) {
        started.countDown();
        while (!Thread.currentThread().isInterrupted()) {
            Thread.onSpinWait();
        }
        stopped.countDown();
        return "stopped";
    }

    /** An interrupted planner thread abandons its attempt at the next step: the plan reads as cancelled. */
    private static void interruptEndsTheAttempt() {
        BigWorld world = new BigWorld();
        AEKey what = key("y", 2);
        Thread.currentThread().interrupt();
        BigPlan plan;
        try {
            plan = new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                    .run(BigInteger.TEN, false);
        } finally {
            Thread.interrupted();
        }
        check(plan.is(BigPlan.CANCELLED) && !plan.known(), "an interrupted attempt ends as cancelled");
    }

    /** No count ends a plan that is not cancelled: a chain of 100,000 keys plans whole, nothing cancelled. */
    private static void noBoundEndsAPlan() {
        BigWorld world = new BigWorld();
        AEKey[] chain = new AEKey[100_001];
        for (int i = 0; i < chain.length; i++) {
            chain[i] = key("w" + i, 100 + i);
        }
        for (int i = 0; i + 1 < chain.length; i++) {
            BigWorld.Input input = new BigWorld.Input(new GenericStack[] {new GenericStack(chain[i + 1], 1)}, 1, null,
                    false);
            world.add(new BigWorld.Pattern("w" + i, new GenericStack[] {new GenericStack(chain[i], 1)},
                    new BigWorld.Input[] {input}));
        }
        world.stock.add(chain[chain.length - 1], 10);
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), chain[0])
                .run(BigInteger.TEN, false);
        check(plan.known() && !plan.is(BigPlan.SIMULATION) && plan.items().crafts().size() == chain.length - 1,
                "a chain of 100,000 keys plans whole: " + plan.flags());
    }

    /** A plan cancelled on the planner thread ends the order as cancelled, nothing built. */
    private static void cancelledPlanBuildsNothing() {
        BigWorld world = new BigWorld();
        AEKey what = key("u", 7);
        Thread.currentThread().interrupt();
        BigPlan cancelled;
        try {
            cancelled = new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                    .run(BigInteger.ONE, false);
        } finally {
            Thread.interrupted();
        }
        Future<ICraftingPlan> order = PlanFutureProbe.start(plan -> {
            throw new AssertionError("a cancelled plan is not built");
        }, CompletableFuture.completedFuture(cancelled));
        check(order.isCancelled(), "a cancelled plan cancels the order");
    }

    /** Stale or wide: the order ends exceptionally at once, on this thread, the reason in its message. */
    private static void unplannableEndsAtOnce() {
        AEKey what = key("t", 8);
        expectFailure(new BigPlan(what, BigInteger.ONE, BigInteger.ZERO, 0, BigPlan.STALE, null), "STALE");
        expectFailure(new BigPlan(what, BigInteger.ONE, BigInteger.ZERO, 0, 0, null), "WIDE");
    }

    private static void expectFailure(BigPlan plan, String reason) {
        AtomicInteger built = new AtomicInteger();
        Future<ICraftingPlan> order = PlanFutureProbe.start(ignored -> {
            built.incrementAndGet();
            return null;
        }, CompletableFuture.completedFuture(plan));
        check(order.isDone() && !order.isCancelled() && built.get() == 0, reason + ": the order ends at once, unbuilt");
        check(cause(order).getMessage().contains(reason), reason + ": the reason is in the message: "
                + cause(order).getMessage());
    }

    private static Throwable cause(Future<ICraftingPlan> order) {
        try {
            order.get(1, TimeUnit.SECONDS);
        } catch (ExecutionException expected) {
            return expected.getCause();
        } catch (InterruptedException | TimeoutException unexpected) {
            throw new AssertionError("the order does not end", unexpected);
        }
        throw new AssertionError("the order completed normally");
    }

    /** A failed planning and a build that throws an Error end the order with the cause kept. */
    private static void failuresEndTheFuture() {
        CompletableFuture<BigPlan> planning = new CompletableFuture<>();
        Future<ICraftingPlan> order = PlanFutureProbe.start(plan -> null, planning);
        planning.completeExceptionally(new IllegalStateException("planner thread failed"));
        check(cause(order).getCause() instanceof IllegalStateException, "a failed planning ends the order");
        BigWorld world = new BigWorld();
        AEKey what = key("s", 9);
        world.stock.add(what, 4);
        BigPlan planned = new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                .run(BigInteger.ONE, false);
        Future<ICraftingPlan> thrown = PlanFutureProbe.start(plan -> {
            throw new StackOverflowError("deep");
        }, CompletableFuture.completedFuture(planned));
        check(cause(thrown).getCause() instanceof StackOverflowError, "an Error of the build ends the order");
    }

    /** No class of the order's future refers to AE2's own calculation. */
    private static void noAe2Calculation() throws java.io.IOException {
        for (String name : new String[] {"NormalPlanFuture", "NormalPlanFuture$Order", "PlanFailures", "NormalOrders"}) {
            String path = "com/syaru/ae2craftingoptimizer/unified/plan/" + name + ".class";
            try (java.io.InputStream in = PlanFutureProbe.class.getClassLoader().getResourceAsStream(path)) {
                check(in != null, "class " + name + " is on the class path");
                String bytes = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
                check(!bytes.contains("appeng/crafting/CraftingCalculation"), name
                        + " refers to AE2's CraftingCalculation");
            }
        }
    }

    /** One line per key and minute, the count of the lines left out on the next; the keys remembered are bounded. */
    private static void logIsThinned() {
        long[] now = {0};
        List<String> lines = new ArrayList<>();
        PlanFutureProbe.Log log = PlanFutureProbe.log(() -> now[0], 60, lines);
        for (int i = 0; i < 100; i++) {
            now[0] = i * 59L / 99L;
            log.warn("ingot|WIDE", "failed");
        }
        check(lines.size() == 1, "100 failures in 59 seconds write one line: " + lines.size());
        now[0] = 60;
        log.warn("ingot|WIDE", "failed");
        check(lines.size() == 2 && lines.get(1).contains("99 more"), "the next line counts the 99 left out: "
                + lines.get(lines.size() - 1));
        log.warn("ingot|STALE", "failed");
        check(lines.size() == 3, "another reason of the key writes at once");
        for (int i = 0; i < PlanFutureProbe.maxLogKeys() * 3; i++) {
            log.warn("key " + i, "failed");
        }
        check(log.size() == PlanFutureProbe.maxLogKeys(), "the keys remembered stay bounded: " + log.size());
    }

    /** The first plan counts on stock the network does not give: planned again on the capped key, then built. */
    private static void replannedOnShortStock() {
        AEKey fluid = key("f", 10);
        BigPlan first = completed(key("r", 11));
        BigPlan second = completed(key("r2", 12));
        List<Object2LongMap<AEKey>> asked = new ArrayList<>();
        AtomicInteger checks = new AtomicInteger();
        Future<ICraftingPlan> order = PlanFutureProbe.start(new PlanFutureProbe.Order() {
            @Override
            public ICraftingPlan build(BigPlan plan) {
                check(plan == second, "the plan built is the one made on capped stock");
                return BigWorld.proxy(ICraftingPlan.class, (m, a) -> null);
            }

            @Override
            public Object2LongMap<AEKey> shortfalls(BigPlan plan) {
                Object2LongOpenHashMap<AEKey> found = new Object2LongOpenHashMap<>();
                if (checks.getAndIncrement() == 0) {
                    found.put(fluid, 0);
                }
                return found;
            }

            @Override
            public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
                asked.add(caps);
                return CompletableFuture.completedFuture(second);
            }
        }, CompletableFuture.completedFuture(first));
        check(order.isDone() && !order.isCancelled(), "the order ends with the second plan");
        check(asked.size() == 1 && asked.get(0).getLong(fluid) == 0, "planned again once, the short key capped at 0");
    }

    /** A network that never gives what any plan takes: planned again at most the bound, then the last plan built. */
    private static void replansAreBounded() {
        AEKey fluid = key("g", 13);
        BigPlan plan = completed(key("q", 14));
        AtomicInteger replans = new AtomicInteger();
        AtomicInteger built = new AtomicInteger();
        PlanFutureProbe.start(new PlanFutureProbe.Order() {
            @Override
            public ICraftingPlan build(BigPlan ignored) {
                built.incrementAndGet();
                return null;
            }

            @Override
            public Object2LongMap<AEKey> shortfalls(BigPlan ignored) {
                Object2LongOpenHashMap<AEKey> found = new Object2LongOpenHashMap<>();
                found.put(fluid, replans.get());
                return found;
            }

            @Override
            public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
                replans.incrementAndGet();
                check(caps.getLong(fluid) == 0, "caps keep their lowest amount over the rounds");
                return CompletableFuture.completedFuture(plan);
            }
        }, CompletableFuture.completedFuture(plan));
        check(replans.get() == PlanFutureProbe.maxReplans() && built.get() == 1, "planned again "
                + replans.get() + " times, then built once");
    }

    /** The check of a plan or the planning again throws, in a storage or pattern of another mod: the order ends (issue 337). */
    private static void failuresOfTheReplanEndIt() {
        AEKey fluid = key("i", 19);
        for (boolean check : new boolean[] {true, false}) {
            Future<ICraftingPlan> order = PlanFutureProbe.start(new PlanFutureProbe.Order() {
                @Override
                public ICraftingPlan build(BigPlan ignored) {
                    throw new AssertionError("not built");
                }

                @Override
                public Object2LongMap<AEKey> shortfalls(BigPlan ignored) {
                    if (check) {
                        throw new IllegalStateException("storage");
                    }
                    return shortfall(fluid, 0);
                }

                @Override
                public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
                    throw new IllegalStateException("pattern");
                }
            }, CompletableFuture.completedFuture(completed(key("j", 20))));
            check(cause(order).getCause() instanceof IllegalStateException, "the order ends with the cause kept");
        }
    }

    /** Cancelling the order while it is planned again cancels that planning. */
    private static void cancelReachesTheReplan() {
        AEKey fluid = key("h", 15);
        CompletableFuture<BigPlan> again = new CompletableFuture<>();
        Future<ICraftingPlan> order = PlanFutureProbe.start(new PlanFutureProbe.Order() {
            @Override
            public ICraftingPlan build(BigPlan ignored) {
                throw new AssertionError("not built");
            }

            @Override
            public Object2LongMap<AEKey> shortfalls(BigPlan ignored) {
                Object2LongOpenHashMap<AEKey> found = new Object2LongOpenHashMap<>();
                found.put(fluid, 1);
                return found;
            }

            @Override
            public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
                return again;
            }
        }, CompletableFuture.completedFuture(completed(key("p", 16))));
        check(order.cancel(true) && again.isCancelled(), "cancelling the order cancels its planning again");
    }

    /**
     * An order beyond AE2's int ({@code BigConfirm}): a finished plan the network gives less of is planned again with the
     * short key capped (the caps kept at their lowest over the rounds), still planning meanwhile; at most the bound;
     * never for no shortfall or an unknown plan; a new planning starts the count again; closing the menu cancels the
     * planning again.
     */
    private static void bigOrderReplans() {
        AEKey fluid = key("bf", 17);
        BigPlan plan = completed(key("br", 18));
        BigConfirm order = new BigConfirm(fluid, BigInteger.TEN.pow(30));
        PlanFutureProbe.planning(order, CompletableFuture.completedFuture(plan));
        List<Object2LongMap<AEKey>> asked = new ArrayList<>();
        CompletableFuture<BigPlan> again = new CompletableFuture<>();
        check(!PlanFutureProbe.replans(order, plan, new Object2LongOpenHashMap<>(), caps -> again),
                "nothing short: the plan stands");
        int rounds = 0;
        while (PlanFutureProbe.replans(order, plan, shortfall(fluid, 5 - rounds), caps -> {
            asked.add(caps);
            return again;
        })) {
            rounds++;
        }
        check(rounds == PlanFutureProbe.maxReplans() && PlanFutureProbe.pending(order) == again,
                "planned again " + rounds + " times, still planning");
        check(asked.get(0).getLong(fluid) == 5 && asked.get(rounds - 1).getLong(fluid) == 6 - rounds,
                "the short key capped at its lowest: " + asked);
        PlanFutureProbe.planning(order, CompletableFuture.completedFuture(plan));
        check(PlanFutureProbe.replans(order, plan, shortfall(fluid, 1), caps -> again), "a new planning counts anew");
        check(!PlanFutureProbe.replans(order, null, shortfall(fluid, 1), caps -> again), "no plan: nothing again");
        PlanFutureProbe.cancel(order);
        check(again.isCancelled(), "closing the menu cancels the planning again");
    }

    private static Object2LongMap<AEKey> shortfall(AEKey key, long given) {
        Object2LongOpenHashMap<AEKey> found = new Object2LongOpenHashMap<>();
        found.put(key, given);
        return found;
    }

    /** A long-safe plan of one {@code what} from stock. */
    private static BigPlan completed(AEKey what) {
        BigWorld world = new BigWorld();
        world.stock.add(what, 4);
        return new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                .run(BigInteger.ONE, false);
    }
}
