package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.LiveOrders.key;
import static com.syaru.ae2craftingoptimizer.runtime.LiveOrders.pattern;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.hooks.ticking.TickHandler;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.storage.NetworkStorage;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.google.gson.internal.UnsafeAllocator;
import com.syaru.ae2craftingoptimizer.unified.plan.PlanFutureProbe;
import com.syaru.ae2craftingoptimizer.unified.returns.HeldStock;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Future;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;

/**
 * The start of an order whose plan was slow and whose stock moved, over AE2's own confirm menu, crafting service, network
 * storage and CPU: what is left of its items is held while it is planned again, nothing takes them, the craft starts with
 * them and ends; and however else it goes (nothing to make it of, called off, no CPU, a submit that throws, a full
 * network, a menu forgotten) every item is back.
 */
public final class LiveHold extends LiveTerminal {
    private static final int RANDOM = 400;
    /** The rounds of the stepped orders ({@link #cases}). */
    private static final int ROUNDS = 20;
    private final AEKey top = key("top");
    private final AEKey mid = key("mid");
    private final AEKey leaf = key("leaf");
    private final BigWorld.Pattern makeMid = pattern("mid", mid, leaf, 3);
    private final BigWorld.Pattern makeTop = pattern("top", top, mid, 2);

    private LiveHold(long mids, long leaves) throws Exception {
        // A leaf's worth of each item: a mid is made of 3 leaf, a top of 2 mid.
        worth.putAll(Map.of(top, 6L, mid, 3L, leaf, 1L));
        world.stock.put(mid, mids);
        world.stock.put(leaf, leaves);
        world.provide(makeMid, makeTop);
        world.service.onServerEndTick();
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        new LiveHold(20, 100).notOnTheNetwork();
        for (int round = 0; round < ROUNDS; round++) {
            cases();
        }
        int started = 0;
        for (int seed = 0; seed < RANDOM; seed++) {
            Random random = new Random(seed);
            started += new LiveHold(random.nextInt(25), random.nextInt(120)).random(random) ? 1 : 0;
        }
        check(started > RANDOM / 10 && started < RANDOM * 9 / 10, "both ends are met: " + started + " of " + RANDOM);
        System.out.println("LIVE holds: " + started + " of " + RANDOM + " random orders started");
    }

    /**
     * The orders whose start and planning the test steps through; run {@link #ROUNDS} times, as the planner thread may end a
     * planning before or after the start waits for it.
     */
    private static void cases() throws Exception {
        new LiveHold(20, 100).untouched();
        new LiveHold(20, 100).quick();
        new LiveHold(20, 100).moved();
        new LiveHold(20, 100).movedAgain();
        new LiveHold(20, 100).shownNotGiven();
        new LiveHold(20, 100).gone();
        new LiveHold(20, 100).takenEveryTime();
        for (Off off : Off.values()) {
            new LiveHold(20, 100).calledOff(off);
        }
        new LiveHold(20, 100).storageFails();
        new LiveHold(20, 100).noCpu();
        new LiveHold(20, 100).throwing();
        new LiveHold(20, 100).fullNetwork();
        new LiveHold(20, 100).forgotten();
    }

    /** Ten top planned as the menu plans them, shown, and said to have taken {@code nanos}. */
    private ICraftingPlan show(long nanos) throws Exception {
        check(menu.planJob(top, 10, CalculationStrategy.REPORT_MISSING_ITEMS), "planned");
        ICraftingPlan plan = job();
        PlanFutureProbe.took(plan, nanos);
        set(CraftConfirmMenu.class, "result", menu, plan);
        set(CraftConfirmMenu.class, "job", menu, null);
        return plan;
    }

    /** The plan the menu waits for, the server thread's part of its planning done here. */
    private ICraftingPlan job() throws Exception {
        Future<?> job = waiting();
        long end = System.nanoTime() + 30_000_000_000L;
        while (!job.isDone()) {
            serve();
            check(System.nanoTime() < end, "the planning ends");
            Thread.sleep(0L, 100_000);
        }
        return (ICraftingPlan) job.get();
    }

    private Future<?> waiting() throws Exception {
        return (Future<?>) field(CraftConfirmMenu.class, "job").get(menu);
    }

    /** What AE2's {@code broadcastChanges} does with a finished job: starts it, or shows it. Whether it started one. */
    private boolean arrives() throws Exception {
        ICraftingPlan plan = job();
        set(CraftConfirmMenu.class, "result", menu, plan);
        if (!plan.simulation() && menu.isAutoStart()) {
            menu.startJob();
            return true;
        }
        set(CraftConfirmMenu.class, "job", menu, null);
        return false;
    }

    private boolean holding() throws Exception {
        return waiting() != null;
    }

    private void ends(long total) throws Exception {
        check(left == 1 && menu.submitError.result() == null, "the menu closes, the order started");
        check(cpu.isBusy() && ReturnStores.ids().length == 0, "the CPU has the items, nothing is held any more");
        check(world.run(200), "the craft ends");
        check(world.stock(top) == 10 && total() == total, "ten top, nothing lost or made: " + total() + " of " + total);
    }

    /**
     * AE2 looks for patterns through the requester's own node: one without a node, or on another network, has nothing
     * crafted on this one, whatever its patterns.
     */
    private void notOnTheNetwork() throws Exception {
        ICraftingService none = BigWorld.proxy(ICraftingService.class, (m, a) -> switch (m.getName()) {
            case "getCraftingFor" -> List.of();
            default -> false;
        });
        IGrid other = BigWorld.proxy(IGrid.class, (m, a) -> "getCraftingService".equals(m.getName()) ? none : null);
        IGridNode elsewhere = BigWorld.proxy(IGridNode.class, (m, a) -> "getGrid".equals(m.getName()) ? other : null);
        for (IGridNode node : new IGridNode[] {null, elsewhere}) {
            ICraftingSimulationRequester requester = BigWorld.proxy(ICraftingSimulationRequester.class,
                    (m, a) -> "getGridNode".equals(m.getName()) ? node : world.player);
            Future<ICraftingPlan> job = world.service.beginCraftingCalculation(world.level, requester, top, 10,
                    CalculationStrategy.REPORT_MISSING_ITEMS);
            // AE2's own calculation runs while the server's tick waits for it.
            Method tick = TickHandler.class.getDeclaredMethod("simulateCraftingJobs", LevelAccessor.class);
            tick.setAccessible(true);
            long end = System.nanoTime() + 30_000_000_000L;
            while (!job.isDone() && System.nanoTime() < end) {
                tick.invoke(TickHandler.instance(), world.level);
            }
            check(job.isDone(), "AE2's calculation ends");
            ICraftingPlan plan = job.get();
            check(plan.simulation() && plan.patternTimes().isEmpty() && plan.missingItems().get(top) == 10,
                    "nothing is crafted: " + plan.patternTimes());
        }
        check(!show(1_000_000L).simulation(), "from the terminal it is");
    }

    /** Nothing moved: AE2's start as it is. */
    private void untouched() throws Exception {
        long total = total();
        show(1_000_000_000L);
        menu.startJob();
        check(!holding() && player.messages.isEmpty(), "a slow plan whose items are there starts at once");
        ends(total);
    }

    /** A quick plan is made again while the server waits, as before. */
    private void quick() throws Exception {
        long total = total();
        show(1_000_000L);
        steal(mid, 8);
        menu.startJob();
        check(!holding() && player.messages.equals(List.of("aco.order.start_replanned")), "started: " + player.messages);
        ends(total);
    }

    private void moved() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        menu.startJob();
        check(holding() && !cpu.isBusy() && world.stock(mid) == 0, "the 12 mid left are out of the network");
        check(ReturnStores.pending(mid).longValueExact() == 12 && total() == total, "and held");
        check(steal(mid, 5) == 0, "nothing takes them");
        menu.startJob();
        check(holding() && !cpu.isBusy(), "pressing start again changes nothing");
        ICraftingPlan plan = job();
        check(plan.usedItems().get(mid) == 12 && plan.usedItems().get(leaf) == 24, "12 mid, and 8 made of 24 leaf");
        check(steal(leaf, 1_000) == 76, "the leaf of the new plan is held before it starts");
        check(arrives(), "it starts by itself");
        check(player.messages.equals(List.of("aco.order.start_held", "aco.order.start_replanned")), "" + player.messages);
        ends(total);
    }

    /** The leaf the planning counts on goes while it plans: planned once more, on what is left. */
    private void movedAgain() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 4);
        menu.startJob();
        steal(leaf, 90);
        check(!arrives(), "10 leaf make 3 of the 4 mid: not started");
        check(player.messages.contains("aco.order.start_short"), "said so: " + player.messages);
        nothingHeld(total, "short");
        world.stock.merge(leaf, 90L, Long::sum);
        gone -= 90;
        show(1_000_000_000L);
        steal(mid, 1);
        menu.startJob();
        steal(leaf, 80);
        check(arrives(), "20 leaf make the 5 mid");
        ends(total);
    }

    private void gone() throws Exception {
        long total = total();
        ICraftingPlan first = show(1_000_000_000L);
        steal(mid, 20);
        steal(leaf, 60);
        menu.startJob();
        check(!arrives(), "40 leaf are not enough");
        ICraftingPlan plan = (ICraftingPlan) field(CraftConfirmMenu.class, "result").get(menu);
        check(plan != first && plan.simulation() && !plan.missingItems().isEmpty(), "the menu shows what is missing");
        check(!cpu.isBusy() && left == 0, "nothing started");
        nothingHeld(total, "not enough");
        check(menu.isAutoStart() && menu.planJob(top, 1, CalculationStrategy.REPORT_MISSING_ITEMS)
                && !menu.isAutoStart(), "another planning in the menu does not start by itself");
    }

    /** The network shows 8 mid it does not give: they are not counted beside the held ones. */
    private void shownNotGiven() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        world.phantom.put(mid, 8L);
        menu.startJob();
        check(job().usedItems().get(mid) == 12 && arrives(), "only the 12 it gave");
        world.phantom.clear();
        ends(total);
    }

    /** Whatever a new plan counts on is taken before it can be held: given up after as many plannings as an order has. */
    private void takenEveryTime() throws Exception {
        AEKey wide = key("wide");
        List<AEKey> kinds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            kinds.add(key("kind " + i));
            world.stock.put(kinds.get(i), 10L);
        }
        world.provide(new BigWorld.Pattern("wide", new GenericStack[] {new GenericStack(wide, 1)}, new BigWorld.Input[] {
            new BigWorld.Input(kinds.stream().map(kind -> new GenericStack(kind, 1)).toArray(GenericStack[]::new), 1, null,
                    false)}));
        world.service.onServerEndTick();
        check(menu.planJob(wide, 10, CalculationStrategy.REPORT_MISSING_ITEMS), "planned");
        ICraftingPlan plan = job();
        PlanFutureProbe.took(plan, 1_000_000_000L);
        set(CraftConfirmMenu.class, "result", menu, plan);
        set(CraftConfirmMenu.class, "job", menu, null);
        check(plan.usedItems().get(kinds.get(0)) == 10, "of the first kind");
        world.stock.put(kinds.get(0), 0L);
        menu.startJob();
        int next = 1;
        while (!waiting().isDone()) {
            world.stock.put(kinds.get(next++), 0L);
            Runnable task = server.poll();
            while (task == null && !waiting().isDone()) {
                Thread.sleep(0L, 100_000);
                task = server.poll();
            }
            if (task != null) {
                task.run();
            }
        }
        ICraftingPlan last = job();
        check(!last.simulation() && next > PlanFutureProbe.maxReplans(), "planned " + next + " times");
        // The last kind it counted on is gone too.
        for (AEKey kind : kinds) {
            world.stock.put(kind, last.usedItems().get(kind) > 0 ? 9L : world.stock(kind));
        }
        check(arrives() && !cpu.isBusy() && waiting().isDone(), "it is tried once and not planned again");
        check(menu.submitError.result() != null && ReturnStores.ids().length == 0, "AE2 says what is missing");
    }

    /** When the player calls the order off. */
    private enum Off { WHILE_PLANNING, ONCE_PLANNED, BY_PLANNING_ANEW }

    private void calledOff(Off off) throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        menu.startJob();
        check(total() == total && ReturnStores.ids().length == 1, "held");
        if (off == Off.ONCE_PLANNED) {
            job();
        }
        if (off == Off.BY_PLANNING_ANEW) {
            check(menu.planJob(top, 1, CalculationStrategy.REPORT_MISSING_ITEMS), "planned anew");
        } else {
            waiting().cancel(true);
        }
        nothingHeld(total, off + "");
        Thread.sleep(20L);
        serve();
        nothingHeld(total, off + ", the planning over");
        check(world.stock(mid) == 12 && !cpu.isBusy(), "the network has its 12 mid");
    }

    /** A storage throws as the new plan is checked: the menu's job ends, and everything is back (issue 337). */
    private void storageFails() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        // Only the new plan takes leaf: however soon it is there, the start itself does not meet it.
        poisoned = leaf;
        menu.startJob();
        try {
            job();
            throw new AssertionError("the order ends as failed");
        } catch (java.util.concurrent.ExecutionException expected) {
            poisoned = null;
        }
        nothingHeld(total, "a storage that threw");
        check(!cpu.isBusy(), "not started");
    }

    /** The CPU is taken meanwhile: AE2's error, everything back, and the start button works again. */
    private void noCpu() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        menu.startJob();
        check(world.submit(LiveWorld.plan(mid, 2, Map.of(leaf, 6L), Map.of(makeMid, 2L)), null, cpu).successful(), "taken");
        check(arrives() && left == 0 && menu.submitError.result() != null, "the menu shows AE2's error");
        check(ReturnStores.ids().length == 0 && world.stock(mid) == 12, "everything is back");
        check(world.run(100) && total() == total, "the other craft ends");
        menu.startJob();
        ends(total);
    }

    /** The submit throws once the held items are in the network. */
    private void throwing() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        menu.startJob();
        job();
        broken = true;
        // The hold takes nothing from the cells any more; the craft's CPU is what fails.
        set(CraftConfirmMenu.class, "selectedCpu", menu, UnsafeAllocator.INSTANCE.newInstance(CraftingCPUCluster.class));
        try {
            arrives();
            throw new AssertionError("the submit throws");
        } catch (NullPointerException expected) {
            broken = false;
        }
        nothingHeld(total, "after a submit that threw");
        check(((NetworkStorage) world.network).extract(mid, 50, Actionable.SIMULATE, world.player) == 12, "once");
    }

    /** The network takes nothing back: the items wait in the store, where a player can claim them. */
    private void fullNetwork() throws Exception {
        long total = total();
        show(1_000_000_000L);
        steal(mid, 8);
        menu.startJob();
        int[] ids = ReturnStores.ids();
        check(ids.length == 1 && !ReturnStores.claim(ids[0], world.grid, Level.OVERWORLD, BlockPos.ZERO),
                "held items are not to be claimed");
        full = true;
        waiting().cancel(true);
        check(total() == total && ReturnStores.pending(mid).longValueExact() == 12, "they wait");
        full = false;
        check(ReturnStores.claim(ids[0], world.grid, Level.OVERWORLD, BlockPos.ZERO), "claimed");
        nothingHeld(total, "claimed");
    }

    /** A holder nobody has any more holds nothing. */
    private void forgotten() throws Exception {
        long total = total();
        HeldStock held = new HeldStock(world.grid, world.level, world.player);
        check(held.take(mid, 7) && !held.take(leaf, 101) && held.amount(leaf) == 100, "taken as far as there is");
        int id = ReturnStores.ids()[0];
        check(!ReturnStores.claim(id, world.grid, Level.OVERWORLD, BlockPos.ZERO) && held.amount(mid) == 7, "held");
        held = null;
        boolean claimed = false;
        for (int i = 0; i < 100 && !claimed; i++) {
            System.gc();
            Thread.sleep(5L);
            claimed = ReturnStores.claim(id, world.grid, Level.OVERWORLD, BlockPos.ZERO);
        }
        check(claimed, "an entry of a forgotten hold is returned as any other");
        nothingHeld(total, "forgotten");
    }

    /** Others take and bring at random while the order starts; whether it started. */
    private boolean random(Random random) throws Exception {
        long total = total();
        if (show(1_000_000_000L).simulation()) {
            return false;
        }
        trade(random);
        menu.startJob();
        boolean started = left == 1;
        while (!started && holding()) {
            trade(random);
            started = arrives() && left == 1;
            check(started || !menu.isAutoStart() || !holding() || waiting().isDone() || !cpu.isBusy(), "no start half made");
            if (menu.submitError.result() != null) {
                break;
            }
        }
        if (started) {
            ends(total);
        } else {
            nothingHeld(total, "not started");
            check(!cpu.isBusy(), "no craft runs");
        }
        return started;
    }

    private void trade(Random random) {
        for (AEKey key : List.of(mid, leaf)) {
            if (random.nextInt(3) == 0) {
                steal(key, random.nextInt(key == mid ? 12 : 60));
            }
        }
    }
}
