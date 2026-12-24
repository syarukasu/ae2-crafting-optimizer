package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;

/**
 * 3.0.1 item 1: a CPU's v3 jobs run once per server tick, wherever AE2's crafting tick reaches them first.
 * <ul>
 *   <li>{@code ClusterJobs.tryClaimTick}: the first ask of a tick claims it, every later ask in the same tick
 *       is refused; the next tick is claimed again.</li>
 *   <li>Two CPU logics of one quantum computer ({@code tickCraftingLogic} HEAD) and the crafting service's
 *       end-of-tick catch-up ({@code onServerEndTick} TAIL) run the jobs exactly as one tick would: same pushes,
 *       same network, tick for tick, to the end.</li>
 *   <li>A CPU no logic reaches (a quantum computer without sub-CPU jobs) runs from the catch-up of its own grid
 *       alone, with the same throughput; another grid's catch-up leaves it alone.</li>
 *   <li>The end-of-tick sweep parks a CPU on no grid without claiming the tick, so it runs on at once.</li>
 * </ul>
 */
public final class TickClaimFixture {
    private TickClaimFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        claims();
        logicsAndCatchUpRunOnce();
        sweepClaimsNothing();
        System.out.println("Tick claim fixture passed (one claim per tick; two logic heads plus the end-of-tick "
                + "catch-up push exactly as one tick, tick for tick; logic-less CPUs catch up; the sweep claims "
                + "nothing)");
    }

    private static void claims() {
        ClusterJobs jobs = ClusterJobs.cpu();
        check(!jobs.tickedIn(0L) && jobs.tryClaimTick(0L), "a fresh CPU claims its first tick");
        check(!jobs.tryClaimTick(0L) && jobs.tickedIn(0L), "a second ask in the same tick is refused");
        check(jobs.tryClaimTick(1L) && !jobs.tickedIn(0L) && !jobs.tryClaimTick(1L), "the next tick is claimed again");
        check(ClusterJobs.quantum().tryClaimTick(1L), "each CPU claims for itself");
    }

    /** One reference CPU ticked once a tick, one ticked by two logics and the catch-up, one by the catch-up only. */
    private static void logicsAndCatchUpRunOnce() {
        UnifiedJobFixture.World once = submitted();
        UnifiedJobFixture.World twice = submitted();
        UnifiedJobFixture.World logicLess = submitted();
        for (long tick = 1; tick <= 500 && once.slot.busy(); tick++) {
            deliver(once, twice, logicLess);
            UnifiedTicker.tickHost(once.cpu, tick);
            UnifiedTicker.tickHost(twice.cpu, tick);
            UnifiedTicker.tickHost(twice.cpu, tick);
            UnifiedTicker.catchUp(twice.grid, tick);
            UnifiedTicker.catchUp(once.grid, tick);
            int before = logicLess.pushes;
            UnifiedTicker.catchUp(once.grid, tick);
            check(logicLess.pushes == before, "another grid's catch-up leaves the CPU alone");
            UnifiedTicker.catchUp(logicLess.grid, tick);
            check(twice.pushes == once.pushes && logicLess.pushes == once.pushes,
                    "tick " + tick + ": " + once.pushes + " / " + twice.pushes + " / " + logicLess.pushes);
            check(twice.stock(twice.leaf).equals(once.stock(once.leaf)), "the same network use at tick " + tick);
        }
        deliver(once, twice, logicLess);
        check(!once.slot.busy() && !twice.slot.busy() && !logicLess.slot.busy(), "all three end together");
        check(once.stock(once.top).intValue() == 10 && twice.stock(twice.top).intValue() == 10
                && logicLess.stock(logicLess.top).intValue() == 10, "each delivered its 10 top");
    }

    private static void sweepClaimsNothing() {
        UnifiedJobFixture.World world = submitted();
        world.gridless = true;
        UnifiedTicker.sweep();
        check(!world.slot.tickedIn(7L), "parking claims no tick");
        world.gridless = false;
        int before = world.pushes;
        world.deliver();
        UnifiedTicker.tickHost(world.cpu, 7L);
        check(world.slot.tickedIn(7L) && world.pushes > before, "back on its grid, it runs in the same tick");
        world.tickUntilIdle(500);
    }

    private static UnifiedJobFixture.World submitted() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        return world;
    }

    private static void deliver(UnifiedJobFixture.World... worlds) {
        for (UnifiedJobFixture.World world : worlds) {
            world.deliver();
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
