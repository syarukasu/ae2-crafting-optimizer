package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import net.minecraft.nbt.CompoundTag;

/**
 * ACO orders as AE2's jobs: a plan's emitted items are awaited by its job, which runs only on a CPU whose awaited items
 * the level emitters see; a saved job is restored on its grid while its CPU is off, so that a cancel reaches it, as
 * AE2 reads its CPU's job back at load.
 */
final class JobParityCases {
    private JobParityCases() {
    }

    static void run() {
        emittedItemsAreAwaited();
        savedJobRestoredWhileOff();
        unstoredItemsStayInTheCpu();
        System.out.println("  ACO orders await their emitted items; saved jobs restored while their CPU is off; what the "
                + "network cannot take back stays in the CPU");
    }

    private static void emittedItemsAreAwaited() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        int sub = KeyIndex.GLOBAL.idOf(world.subA);
        UnifiedPlan plan = new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(world.top), BigInteger.ONE)
                .addEmitted(sub, BigInteger.valueOf(3)).build(BigInteger.ZERO, false);
        check(plan.isComplete() && plan.emitted().getBig(sub).intValue() == 3, "a plan with emitted items is complete");
        world.reportsWaits = false;
        check(UnifiedSubmit.submit(world.grid, plan, -1, 0).status() == AcoSubmitResult.Status.NO_AVAILABLE_CPU,
                "no CPU whose emitters could see the order takes it");
        world.reportsWaits = true;
        check(UnifiedSubmit.submit(world.grid, plan, -1, 0).isAccepted(), "an AE2 CPU takes it");
        UnifiedJob job = world.slot.job();
        check(job.waitingFor().getBig(sub).intValue() == 3, "the job awaits its emitted items");
        check(RuntimeHost.take(world.runtime, world.subA, 5, Actionable.MODULATE) == 3
                && job.cpuInventory().getBig(sub).intValue() == 3, "the emitted items arrive into the job, no more");
        UnifiedJobs.cancel(world.cpu);
        ReturnStores.detach();
    }

    private static void savedJobRestoredWhileOff() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger before = world.stock(world.leaf);
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        world.refusePushes = true;
        FixtureTicks.serverTick(1);
        BigInteger held = world.slot.job().cpuInventory().getBig(KeyIndex.GLOBAL.idOf(world.leaf));
        CompoundTag data = new CompoundTag();
        world.slot.write(data, new UnifiedJobFixture.Codecs(world));
        world.slot.read(data);
        world.offline = true;
        int pushes = world.pushes;
        FixtureTicks.serverTick(2);
        check(world.slot.job() != null, "the saved job is restored while its CPU is off");
        check(world.pushes == pushes, "and it does not run while its CPU is off");
        check(world.slot.job().cpuInventory().getBig(KeyIndex.GLOBAL.idOf(world.leaf)).equals(held), "holding its items");
        check(UnifiedJobs.cancel(world.cpu), "a cancel reaches it while its CPU is off");
        check(world.stock(world.leaf).equals(before), "its items are back in the network");
        ReturnStores.detach();
    }

    /**
     * What an ended standard craft's network did not take back stays in its AE2 CPU logic's inventory (where AE2's logic
     * offers it again every tick), up to a long per key; beyond a long, and on a logic that keeps nothing, it stays in
     * the leftovers (the return store).
     */
    private static void unstoredItemsStayInTheCpu() {
        java.util.Map<appeng.api.stacks.AEKey, Long> kept = new java.util.HashMap<>();
        com.syaru.ae2craftingoptimizer.unified.front.FrontLogic logic = (com.syaru.ae2craftingoptimizer.unified.front.FrontLogic)
                java.lang.reflect.Proxy.newProxyInstance(JobParityCases.class.getClassLoader(), new Class<?>[] {
                    com.syaru.ae2craftingoptimizer.unified.front.FrontLogic.class,
                    com.syaru.ae2craftingoptimizer.unified.front.StandardFront.HeldReturns.class}, (p, m, a) -> {
                        if ("aco$keepUnstored".equals(m.getName())) {
                            kept.merge((appeng.api.stacks.AEKey) a[0], (Long) a[1], Long::sum);
                            return null;
                        }
                        throw new AssertionError(m.getName());
                    });
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        com.syaru.ae2craftingoptimizer.v3.core.BigCountTable leftovers = new com.syaru.ae2craftingoptimizer.v3.core
                .BigCountTable();
        int leaf = KeyIndex.GLOBAL.idOf(world.leaf);
        int sub = KeyIndex.GLOBAL.idOf(world.subA);
        BigInteger huge = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.valueOf(9));
        leftovers.addBig(leaf, BigInteger.valueOf(12));
        leftovers.addBig(sub, huge);
        com.syaru.ae2craftingoptimizer.unified.front.HeldReturnsProbe.keep(logic, leftovers);
        check(kept.get(world.leaf) == 12L && kept.get(world.subA) == Long.MAX_VALUE, "the CPU keeps up to a long per key");
        check(leftovers.isZero(leaf) && leftovers.getBig(sub).intValue() == 9, "only what is beyond a long stays over");
    }
}
