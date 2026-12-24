package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.CraftingLinkNexus;
import appeng.crafting.execution.CraftingCpuHelper;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.unified.front.FrontProbe;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

/**
 * Regression of a live-server defect: a quantum computer runs two standard crafts, each fronted by its own
 * sub-CPU logic; craft B's requester cancelled its link. Whichever reaches the CPU's jobs first, sub-CPU A's
 * {@code tickCraftingLogic} (before B's logic saw the cancel) or the crafting service's end-of-tick catch-up,
 * B is cancelled before any job pushes: not one copy of B is pushed, its items go back, A runs to the end.
 */
public final class QuantumCancelFixture {
    private QuantumCancelFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        cancelled(false);
        cancelled(true);
        System.out.println("Quantum cancel fixture passed (a cancelled sub-CPU craft gets no push when another "
                + "sub-CPU's logic ticks first, nor through the end-of-tick catch-up; its items return)");
    }

    private static void cancelled(boolean viaCatchUp) {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World(ClusterJobs.quantum());
        StandardFrontFixture.Logic logicA = new StandardFrontFixture.Logic(world.cpu);
        StandardFrontFixture.Logic logicB = new StandardFrontFixture.Logic(world.cpu);
        CraftingLink[] linksA = submit(world, logicA);
        CraftingLink[] linksB = submit(world, logicB);
        List<UnifiedJob> jobs = world.slot.jobs();
        check(jobs.size() == 2, "two crafts on one quantum computer");
        UnifiedJob jobB = jobs.get(1);
        BigInteger[] untouched = remaining(jobB);
        linksB[1].cancel();
        world.deliver();
        if (viaCatchUp) {
            UnifiedTicker.catchUp(world.grid, 1L);
        } else {
            Fronts.tick(logicA.logic);
            UnifiedTicker.tickHost(world.cpu, 1L);
            Fronts.refresh(logicA.logic);
            Fronts.tick(logicB.logic);
            UnifiedTicker.tickHost(world.cpu, 1L);
            Fronts.refresh(logicB.logic);
        }
        String path = viaCatchUp ? "catch-up" : "sub-CPU A first";
        check(java.util.Arrays.equals(remaining(jobB), untouched), path + ": no copy of B was pushed");
        check(jobB.isCancelled() && linksB[0].isCanceled() && logicB.front[0] == null, path + ": B ended cancelled");
        check(world.pushes > 0 && world.slot.jobs().size() == 1, path + ": A pushed in the same tick");
        world.tickUntilIdle(500);
        check(linksA[0].isDone() && world.stock(world.top).intValue() == 10, path + ": A delivered its 10 top");
        check(world.stock(world.leaf).intValue() == 940 && world.stock(world.subB).intValue() == 90,
                path + ": B's items are back, only A's used");
    }

    /** A standard craft of 10 top fronted by {@code logic}, with a requester link that can cancel it (taking nothing: the output goes to storage). */
    private static CraftingLink[] submit(UnifiedJobFixture.World world, StandardFrontFixture.Logic logic) {
        int before = world.slot.jobs().size();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        UUID jobId = world.slot.jobs().get(before).meta().jobId();
        CraftingLink cpuLink = new CraftingLink(CraftingCpuHelper.generateLinkData(jobId, false, false),
                (ICraftingCPU) world.cpu);
        CraftingLink requesterLink = new CraftingLink(CraftingCpuHelper.generateLinkData(jobId, false, true),
                new StandardFrontFixture.Requester(0L).requester);
        CraftingLinkNexus nexus = new CraftingLinkNexus(jobId);
        cpuLink.setNexus(nexus);
        requesterLink.setNexus(nexus);
        StandardFront front = FrontProbe.front(logic.logic, cpuLink, new GenericStack(world.top, 10));
        FrontProbe.bind(world.cpu, front, jobId);
        logic.logic.aco$front(front);
        return new CraftingLink[] {cpuLink, requesterLink};
    }

    private static BigInteger[] remaining(UnifiedJob job) {
        return job.tasks().stream().map(TaskState::remainingExecutions).toArray(BigInteger[]::new);
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
