package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.function.LongSupplier;

/** Fixture access to a normal order's future ({@link NormalPlanFuture}), its failure log and its stock check. */
public final class PlanFutureProbe {
    private PlanFutureProbe() {
    }

    /** The most times an order is planned again on capped stock. */
    public static int maxReplans() {
        return NormalPlanFuture.MAX_REPLANS;
    }

    /** The most keys the failure log remembers. */
    public static int maxLogKeys() {
        return PlanFailures.Log.MAX_KEYS;
    }

    /** What a fixture order does: build, check the network, plan again. */
    public interface Order {
        ICraftingPlan build(BigPlan plan);

        default Object2LongMap<AEKey> shortfalls(BigPlan plan) {
            return new Object2LongOpenHashMap<>();
        }

        default CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
            throw new AssertionError("not planned again");
        }
    }

    /** An order of {@code order} on {@code planning}, run on the calling thread as on the server thread. */
    public static Future<ICraftingPlan> start(Order order, CompletableFuture<BigPlan> planning) {
        return NormalPlanFuture.start(new NormalPlanFuture.Order() {
            @Override
            public ICraftingPlan build(BigPlan plan) {
                return order.build(plan);
            }

            @Override
            public Object2LongMap<AEKey> shortfalls(BigPlan plan) {
                return order.shortfalls(plan);
            }

            @Override
            public CompletableFuture<BigPlan> replan(Object2LongMap<AEKey> caps) {
                return order.replan(caps);
            }

            @Override
            public Executor server() {
                return Runnable::run;
            }
        }, planning);
    }

    /** ACO's {@code plan} as one that took {@code nanos} to make. */
    public static void took(ICraftingPlan plan, long nanos) {
        StartPlans.keep(plan, nanos);
    }

    /** What a fixture's network and planner answer to a plan that starts ({@link StartPlans}). */
    public interface Start {
        long gives(AEKey key, long amount);

        BigPlan plan(GenericStack output, Object2LongMap<AEKey> caps);

        ICraftingPlan build(BigPlan plan);
    }

    /** The plan that starts for {@code plan} ({@link StartPlans#current}). */
    public static ICraftingPlan starts(ICraftingPlan plan, Start start) {
        return starts(plan, start, Long.MAX_VALUE);
    }

    /** The same with {@code nanos} to plan it again in. */
    public static ICraftingPlan starts(ICraftingPlan plan, Start start, long nanos) {
        return StartPlans.current(plan, new StartPlans.Start() {
            @Override
            public long gives(AEKey key, long amount) {
                return start.gives(key, amount);
            }

            @Override
            public BigPlan plan(GenericStack output, Object2LongMap<AEKey> caps) {
                return start.plan(output, caps);
            }

            @Override
            public ICraftingPlan build(BigPlan again) {
                return start.build(again);
            }
        }, nanos);
    }

    /** What a budget of {@code most} a tick leaves after each of {@code spent}, spent in the tick beside it. */
    public static long[] budget(long most, long[][] spent) {
        StartBudget budget = new StartBudget(most);
        long[] left = new long[spent.length];
        for (int i = 0; i < spent.length; i++) {
            budget.left(spent[i][0]);
            budget.spend(spent[i][1]);
            left[i] = budget.left(spent[i][0]);
        }
        return left;
    }

    /** A failure log on {@code clock}, {@code interval} between two lines of one key, writing into {@code lines}. */
    public static Log log(LongSupplier clock, long interval, List<String> lines) {
        return new Log(new PlanFailures.Log(clock, interval, (warn, line, cause) -> lines.add(line)));
    }

    /** A fixture's handle on a failure log. */
    public static final class Log {
        private final PlanFailures.Log log;

        private Log(PlanFailures.Log log) {
            this.log = log;
        }

        public void warn(String key, String line) {
            log.warn(key, line, null);
        }

        public int size() {
            return log.size();
        }
    }

    /** {@link UsedStockCheck#shortfalls}: what {@code storage} gives {@code source} less of than {@code used}. */
    public static Object2LongMap<AEKey> shortfalls(MEStorage storage, IActionSource source, BigCounter used,
            boolean simulated) {
        return UsedStockCheck.shortfalls(storage, source, used, simulated);
    }

    /** {@link NormalStock#cap}: the snapshot with {@code caps} applied. */
    public static void cap(BigStock stock, Object2LongMap<AEKey> caps) {
        new NormalStock(false, null, caps).cap(stock);
    }

    /** {@link BigConfirm#planning}: a new planning of {@code order}. */
    public static void planning(BigConfirm order, CompletableFuture<BigPlan> calculation) {
        order.planning(calculation);
    }

    /** {@link BigConfirm#replans}: whether {@code order}'s finished {@code plan} is planned again. */
    public static boolean replans(BigConfirm order, BigPlan plan, Object2LongMap<AEKey> shortfall,
            Function<Object2LongMap<AEKey>, CompletableFuture<BigPlan>> replan) {
        return order.replans(plan, shortfall, replan);
    }

    /** {@link BigConfirm#cancel}: what closing the menu does to the order. */
    public static void cancel(BigConfirm order) {
        order.cancel();
    }

    /** {@link BigConfirm#pending}: the planning in progress, or null. */
    public static CompletableFuture<BigPlan> pending(BigConfirm order) {
        return order.pending();
    }

    /** {@code SIMULATE}, for fixtures that stub a storage. */
    public static Actionable simulate() {
        return Actionable.SIMULATE;
    }
}
