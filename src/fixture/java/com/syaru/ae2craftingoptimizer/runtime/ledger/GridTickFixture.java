package com.syaru.ae2craftingoptimizer.runtime.ledger;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.LedgerWorld;
import com.syaru.ae2craftingoptimizer.runtime.waiting.GridOrder;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** Compare every delivered grid and storage occurrence, including changes that keep the same size. */
public final class GridTickFixture {
    private GridTickFixture() {
    }

    public static void runAll() throws ReflectiveOperationException {
        orderAndPublicList();
        storageOrder();
        spacing();
        System.out.println("Grid traversal, mount order, duplicates, phase and resync bounds passed");
    }

    private static void orderAndPublicList() {
        var grids = new ObjectOpenHashSet<Object>();
        var pending = new ArrayList<Object>();
        var order = new GridOrder<>(() -> grids);
        var random = new Random(131L);
        for (int n = 0; n < 500; n++) {
            for (int i = 0; i < 4; i++) {
                pending.add(new Object());
            }
            compare(grids, order);
            order.invalidate();
            if (!grids.isEmpty() && random.nextBoolean()) {
                var old = grids.iterator();
                for (int i = 0; i < 4; i++) {
                    old.next();
                    old.remove();
                }
            }
            grids.addAll(pending);
            pending.clear();
            compare(grids, order);
            compare(grids, order);
            if (n % 11 == 0) {
                check(GridOrder.published(order) == grids, "same live public collection");
                check(GridOrder.published(grids) == grids, "foreign iterables unchanged");
            }
        }
        var oldOrder = new ArrayList<>(grids);
        var snapshot = order.iterator();
        Object first = snapshot.next();
        var nested = order.iterator();
        check(first == nested.next(), "independent nested traversal");
        order.invalidate();
        grids.remove(first);
        grids.add(new Object());
        compare(grids, order);
        for (int i = 1; i < oldOrder.size(); i++) {
            check(snapshot.next() == oldOrder.get(i) && nested.next() == oldOrder.get(i), "old traversal survives");
        }
        check(!snapshot.hasNext() && !nested.hasNext(), "cursor ends exactly once");
        compare(grids, order);
        order.invalidate();
        grids.clear();
        compare(grids, order);
    }

    private static void compare(Iterable<Object> original, Iterable<Object> result) {
        Iterator<Object> actual = result.iterator();
        for (Object grid : original) {
            check(actual.hasNext() && actual.next() == grid, "each callback keeps its identity and position");
        }
        check(!actual.hasNext(), "no duplicate callback");
    }

    private static void storageOrder() throws ReflectiveOperationException {
        var world = new LedgerWorld();
        var n = world.network;
        var a = new LedgerWorld.Bus();
        var b = new LedgerWorld.Bus();
        AEKey x = new FixtureSupport.Key("grid_tick_order");
        n.mount(10, a);
        n.mount(10, a);
        world.step();
        int reads = n.mountReads;
        for (int i = 1; i <= 25; i++) {
            a.rows.put(x, i);
            world.step();
            check(world.host.stacks.get(x) == 2L * i, "duplicate and live changes");
        }
        check(n.mountReads == reads, "stable membership needs no new traversal");
        n.unmount(a);
        b.rows.put(x, 99);
        n.mount(5, b);
        world.step();
        check(n.mountReads > reads && world.host.stacks.get(x) == 124, "equal-size replacement");
        n.unmount(a);
        n.unmount(b);
        world.step();
        check(world.host.stacks.get(x) == 0, "no stale mounts");
        n.mount(1, b);
        world.step();
        world.ledger.invalidate();
        b.rows.put(x, 201);
        world.step();
        check(world.host.stacks.get(x) == 201, "restart from the same table");
    }

    private static void spacing() {
        int ticks = AcoFlags.RESYNC_TICKS;
        int count = Math.min(ticks, 1200);
        if (ticks < 1 || ticks > 4096) {
            return;
        }
        var due = new int[ticks + 1];
        for (int i = 0; i < count; i++) {
            var clock = new LedgerClock();
            check(clock.resyncDue(30) && !clock.resyncDue(30), "immediate, once per tick");
            int first = 1;
            while (first <= ticks && !clock.resyncDue(30L + first)) {
                first++;
            }
            check(first <= ticks && ++due[first] == 1, "distinct first phase, never late");
            check(!clock.resyncDue(29L + first + ticks), "regular period unchanged");
            check(clock.resyncDue(30L + first + ticks), "next check on time");
        }
        var reloaded = new LedgerClock();
        check(reloaded.resyncDue(42L), "initial check");
        reloaded.restart();
        check(reloaded.resyncDue(42L), "immediate after invalidation");
        boolean[] phases = new boolean[ticks];
        for (int i = 0; i < count; i++) {
            var clock = new LedgerClock();
            check(clock.resyncDue(i), "one new grid per tick");
            int next = i + 1;
            while (next <= i + ticks && !clock.resyncDue(next)) next++;
            check(next <= i + ticks && !phases[next % ticks], "distinct absolute deadlines");
            phases[next % ticks] = true;
        }
    }
}
