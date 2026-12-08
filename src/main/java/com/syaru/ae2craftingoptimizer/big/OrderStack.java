package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * The big orders of one CPU. The last order is the active one; staging pushes the active order's
 * direct inputs on top of it, so they run first on the same CPU. Users' orders queue at the bottom.
 * Windows are planned off the server thread on a snapshot of AE2's stock view and run as AE2 jobs.
 */
public final class OrderStack {
    public static final String TAG = "aco:big_orders";
    static final int STAGING_LIMIT = 8;
    static final long RETRY_MISSING = 100;
    static final long RETRY_SUBMIT = 20;
    private final ObjectArrayList<BigOrder> orders = new ObjectArrayList<>();
    private final Executor executor;
    private final long budget;
    private CompletableFuture<Window> pending;

    public OrderStack(Executor executor, long budget) {
        this.executor = executor;
        this.budget = budget;
    }

    public boolean isEmpty() {
        return orders.isEmpty();
    }

    /** The orders, bottom first; the last one is active. */
    public List<BigOrder> orders() {
        return orders;
    }

    /** Queues a user's order behind the others. */
    public void add(AEKey what, BigInteger amount) {
        orders.add(0, new BigOrder(what, amount));
    }

    public void cancelAll() {
        orders.clear();
        pending = null;
    }

    public void tick(WindowHost host, long now) {
        if (orders.isEmpty() || !host.windowCpuActive()) {
            return;
        }
        BigOrder active = orders.top();
        boolean jobRunning = host.windowJobRunning();
        if (active.status() == BigOrder.RUNNING) {
            active.check(jobRunning);
        } else if (pending != null) {
            collect(host, active, now);
        } else if (!jobRunning) {
            plan(host, active, now);
        }
    }

    private void collect(WindowHost host, BigOrder active, long now) {
        if (pending.isDone()) {
            Window window = pending.join();
            pending = null;
            apply(host, active, window, now);
        }
    }

    /**
     * The CPU's cancel: it cancels the big orders when the CPU is idle between windows or runs one of
     * their windows, not when it runs a job it had before the orders came.
     */
    public void cpuCancelled(boolean hasJob) {
        if (!orders.isEmpty() && (!hasJob || orders.top().status() == BigOrder.RUNNING)) {
            cancelAll();
        }
    }

    private void plan(WindowHost host, BigOrder active, long now) {
        if (!active.due(now)) {
            return;
        }
        KeyCounter stock = new KeyCounter();
        stock.addAll(host.windowStock());
        WindowPlanner planner = new WindowPlanner(host.windowCrafting(), host.windowLevel(), budget);
        AEKey what = active.what();
        BigInteger remaining = active.remaining();
        long free = host.windowFreeBytes();
        active.status(BigOrder.PLANNING);
        pending = CompletableFuture.supplyAsync(() -> planner.plan(stock, what, remaining, free), executor);
    }

    private void apply(WindowHost host, BigOrder active, Window window, long now) {
        switch (window.kind()) {
            case Window.RUN -> submit(host, active, window.plan(), now);
            case Window.STAGE -> stage(active, window.needs());
            case Window.MISSING -> active.waitUntil(BigOrder.WAITING_MISSING, now + RETRY_MISSING);
            case Window.CPU_TOO_SMALL -> active.waitUntil(BigOrder.WAITING_CPU, now + RETRY_MISSING);
            case Window.TOO_COMPLEX -> active.status(BigOrder.ERROR_TOO_COMPLEX);
            default -> active.status(BigOrder.ERROR_UNSTAGEABLE);
        }
    }

    private static void submit(WindowHost host, BigOrder active, BigPlan plan, long now) {
        if (host.windowSubmit(Plans.toAe2(plan))) {
            active.started(plan.amount().longValueExact());
        } else {
            active.waitUntil(BigOrder.WAITING_CPU, now + RETRY_SUBMIT);
        }
    }

    private void stage(BigOrder active, BigCounter needs) {
        if (!active.staged(STAGING_LIMIT)) {
            active.status(BigOrder.ERROR_STAGING_LIMIT);
            return;
        }
        active.status(BigOrder.READY);
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : needs.entries()) {
            orders.add(new BigOrder(entry.getKey(), entry.getValue()));
        }
    }

    /** The active order's window finished as planned. */
    public void windowFinished() {
        if (orders.isEmpty() || orders.top().status() != BigOrder.RUNNING) {
            return;
        }
        if (orders.top().finished()) {
            orders.pop();
        }
    }

    public ListTag save() {
        ListTag list = new ListTag();
        for (BigOrder order : orders) {
            list.add(order.save());
        }
        return list;
    }

    public void load(ListTag list) {
        cancelAll();
        for (int i = 0; i < list.size(); i++) {
            BigOrder order = BigOrder.load(list.getCompound(i));
            if (order != null) {
                orders.add(order);
            }
        }
    }

    public void load(CompoundTag data) {
        if (data.contains(TAG, Tag.TAG_LIST)) {
            load(data.getList(TAG, Tag.TAG_COMPOUND));
        } else {
            cancelAll();
        }
    }
}
