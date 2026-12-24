package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.front.FrontProbe;
import com.syaru.ae2craftingoptimizer.unified.submit.SubmitProbe;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.CraftingLinkNexus;
import appeng.crafting.execution.CraftingCpuHelper;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * A standard craft (terminal, export bus, interface) running as a v3 job behind its CPU logic, as AE2 runs
 * its own: the final output goes to the requester through the crafting link as it arrives and what the
 * requester does not take goes on into storage; the end marks the link done (the requester hears of it)
 * and frees the logic; a requester cancelling its link cancels the job, every item back; a job saved
 * with its CPU meets its logic's front again once the CPU restores it, and delivers to the requester.
 */
public final class StandardFrontFixture {
    private StandardFrontFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        requesterTakesWhatItCan();
        standaloneGoesToStorage();
        requesterCancelReturnsEverything();
        savedJobMeetsItsFront();
        planWithoutPatternsStaysOnTheLogic();
        System.out.println("Standard front fixture passed (requester delivery, the rest to storage, done link, "
                + "cancel by link, reattach after save, pattern-less plans left to the logic)");
    }

    /** The CPU logic as the mixins make it, recording what the front tells it. */
    static final class Logic {
        final StandardFront[] front = new StandardFront[1];
        final GenericStack[] output = new GenericStack[1];
        final int[] changed = new int[2];
        final FrontLogic logic;

        Logic(UnifiedHost host) {
            logic = (FrontLogic) Proxy.newProxyInstance(Logic.class.getClassLoader(),
                    new Class<?>[] {FrontLogic.class}, (p, m, a) -> switch (m.getName()) {
                        case "aco$front" -> {
                            if (a == null) {
                                yield front[0];
                            }
                            front[0] = (StandardFront) a[0];
                            yield null;
                        }
                        case "aco$ownJob" -> false;
                        case "aco$host" -> host;
                        case "aco$cpu" -> (ICraftingCPU) host;
                        case "aco$cpuActive" -> true;
                        case "aco$freeBytes" -> Long.MAX_VALUE;
                        case "aco$level" -> null;
                        case "aco$updateOutput" -> {
                            output[0] = (GenericStack) a[0];
                            yield null;
                        }
                        case "aco$watched" -> true;
                        case "aco$changed" -> {
                            changed[0]++;
                            yield null;
                        }
                        case "aco$touch" -> {
                            changed[1]++;
                            yield null;
                        }
                        default -> throw new AssertionError(m.getName());
                    });
        }
    }

    /** A requester (an interface, an export bus) taking at most {@code capacity} of the final output. */
    static final class Requester {
        final long[] taken = new long[1];
        final int[] stateChanges = new int[1];
        final ICraftingRequester requester;

        Requester(long capacity) {
            requester = (ICraftingRequester) Proxy.newProxyInstance(Requester.class.getClassLoader(),
                    new Class<?>[] {ICraftingRequester.class}, (p, m, a) -> switch (m.getName()) {
                        case "insertCraftedItems" -> {
                            long accepted = Math.min((Long) a[2], capacity - taken[0]);
                            if (a[3] == Actionable.MODULATE) {
                                taken[0] += accepted;
                            }
                            yield accepted;
                        }
                        case "jobStateChange" -> {
                            stateChanges[0]++;
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> throw new AssertionError(m.getName());
                    });
        }
    }

    /** The job's links as AE2's {@code trySubmitJob} makes them, tied as {@code CraftingService.addLink} ties them. */
    private static CraftingLink[] links(UUID craftId, ICraftingCPU cpu, Requester requester) {
        CraftingLink cpuLink = new CraftingLink(CraftingCpuHelper.generateLinkData(craftId, requester == null, false),
                cpu);
        if (requester == null) {
            return new CraftingLink[] {cpuLink, null};
        }
        CraftingLink requesterLink = new CraftingLink(CraftingCpuHelper.generateLinkData(craftId, false, true),
                requester.requester);
        CraftingLinkNexus nexus = new CraftingLinkNexus(craftId);
        cpuLink.setNexus(nexus);
        requesterLink.setNexus(nexus);
        return new CraftingLink[] {cpuLink, requesterLink};
    }

    /** A standard craft of 10 top on the world's CPU, fronted by {@code logic} over {@code link}. */
    private static StandardFront submit(UnifiedJobFixture.World world, Logic logic, Requester requester,
            CraftingLink[][] links) {
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        UUID jobId = world.slot.job().meta().jobId();
        links[0] = links(jobId, (ICraftingCPU) world.cpu, requester);
        StandardFront front = FrontProbe.front(logic.logic, links[0][0], new GenericStack(world.top, 10));
        FrontProbe.bind(world.cpu, front, jobId);
        logic.logic.aco$front(front);
        check(logic.output[0] != null && logic.output[0].amount() == 10, "the CPU shows 10 top to make");
        return front;
    }

    private static void requesterTakesWhatItCan() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Logic logic = new Logic(world.cpu);
        Requester requester = new Requester(4);
        CraftingLink[][] links = new CraftingLink[1][];
        submit(world, logic, requester, links);
        world.tickUntilIdle(500);
        check(!world.slot.busy() && world.runtime.jobs().size() == 0, "the job ends and the CPU is free");
        check(requester.taken[0] == 4, "the requester got 4 top: " + requester.taken[0]);
        check(world.stock(world.top).intValue() == 6, "the other 6 went into storage: " + world.stock(world.top));
        check(links[0][0].isDone() && !links[0][0].isCanceled() && links[0][1].isDone(), "the link is done");
        check(requester.stateChanges[0] == 1, "the requester heard of the end once");
        check(logic.front[0] == null && logic.output[0] == null, "the logic is free and shows nothing");
        check(logic.changed[0] > 0 && logic.changed[1] > 0, "menus and the CPU's save heard of the changes");
        check(world.stock(world.leaf).intValue() == 940 && world.stock(world.bucket).intValue() == 60
                && world.pushes == 30, "exactly the plan's items used");
    }

    private static void standaloneGoesToStorage() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Logic logic = new Logic(world.cpu);
        CraftingLink[][] links = new CraftingLink[1][];
        submit(world, logic, null, links);
        world.tickUntilIdle(500);
        check(world.stock(world.top).intValue() == 10, "a terminal's craft goes into storage: "
                + world.stock(world.top));
        check(links[0][0].isStandalone() && !links[0][0].isCanceled(), "its standalone link (untied, as AE2's) ends uncancelled");
        check(logic.front[0] == null, "the logic is free");
    }

    private static void requesterCancelReturnsEverything() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Map<AEKey, BigInteger> initial = new HashMap<>(world.stock);
        Logic logic = new Logic(world.cpu);
        Requester requester = new Requester(Long.MAX_VALUE);
        CraftingLink[][] links = new CraftingLink[1][];
        submit(world, logic, requester, links);
        Fronts.tick(logic.logic);
        check(world.slot.busy(), "a live link keeps the job");
        links[0][1].cancel();
        Fronts.tick(logic.logic);
        check(!world.slot.busy() && world.runtime.jobs().size() == 0, "the requester's cancel ends the job");
        check(links[0][0].isCanceled() && logic.front[0] == null, "the CPU's link is cancelled, the logic free");
        world.stock.values().removeIf(value -> value.signum() == 0);
        check(world.stock.equals(initial) && requester.taken[0] == 0, "every item back: " + world.stock);
    }

    private static void savedJobMeetsItsFront() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Logic logic = new Logic(world.cpu);
        Requester requester = new Requester(3);
        CraftingLink[][] links = new CraftingLink[1][];
        StandardFront first = submit(world, logic, requester, links);
        FixtureTicks.serverTick(1);
        CompoundTag chunk = new CompoundTag();
        world.slot.write(chunk, new UnifiedJobFixture.Codecs(world));
        UnifiedJobs.onChunkUnloaded(world.cpu, true);
        check(world.slot.job() == null && first.job() != null, "the unload drops the job, the front keeps its link");
        ClusterJobs reloaded = ClusterJobs.cpu();
        UnifiedHost reformed = world.reformed(reloaded);
        Logic again = new Logic(reformed);
        StandardFront front = FrontProbe.front(again.logic, links[0][0], new GenericStack(world.top, 10));
        again.logic.aco$front(front);
        world.fronts = id -> front.jobId().equals(id) ? front : null;
        check(reloaded.read(chunk) && front.job() == null, "the re-formed CPU reads its jobs; the front waits");
        UnifiedTicker.register(reformed);
        FixtureTicks.serverTick(2);
        check(front.job() != null && front.job() == reloaded.job(), "the restored job meets its logic's front");
        for (int tick = 3; tick <= 500 && reloaded.busy(); tick++) {
            world.deliver();
            FixtureTicks.serverTick(tick);
        }
        world.deliver();
        check(!reloaded.busy() && requester.taken[0] == 3 && world.stock(world.top).intValue() == 7,
                "the reloaded job delivers 3 to the requester, 7 to storage");
        check(links[0][0].isDone() && again.front[0] == null, "its link is done and the logic free");
        ReturnStores.detach();
    }

    /**
     * A plan with no pattern to run (Advanced Quantum Engineering submits its exact jobs so, and drives them
     * itself) is left to the CPU logic.
     */
    private static void planWithoutPatternsStaysOnTheLogic() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Logic logic = new Logic(world.cpu);
        appeng.api.networking.crafting.ICraftingPlan facade = (appeng.api.networking.crafting.ICraftingPlan)
                Proxy.newProxyInstance(StandardFrontFixture.class.getClassLoader(),
                        new Class<?>[] {appeng.api.networking.crafting.ICraftingPlan.class}, (p, m, a) -> switch (m.getName()) {
                            case "patternTimes" -> Map.of();
                            default -> throw new AssertionError(m.getName());
                        });
        check(!SubmitProbe.eligible(logic.logic, facade), "a plan with no patterns stays on the logic");
    }
}
