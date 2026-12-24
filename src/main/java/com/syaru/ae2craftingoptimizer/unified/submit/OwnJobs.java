package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.stacks.AEKey;
import appeng.crafting.CraftingPlan;
import appeng.me.service.CraftingService;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.api.TaskProgressAccess;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoCrafting;
import com.syaru.ae2craftingoptimizer.runtime.audit.FrontMixins;
import com.syaru.ae2craftingoptimizer.runtime.bulk.PlainProviders;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.FrontInfo;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import com.syaru.ae2craftingoptimizer.unified.front.ShownJob;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedSlot;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import org.slf4j.Logger;

/**
 * A job an AE2 or Advanced AE CPU logic runs itself is moved to the v3 engine at the start of the logic's
 * tick, as if {@code trySubmitJob} had started it there: a job read from a save made before the v3 engine
 * ran standard crafts (or one left to the logic while the engine could not take it). Everything the job
 * holds moves at once: its remaining tasks, the CPU's items, the outputs it awaits (registered with the
 * grid's waiting mask, so their arrival reaches the v3 job), its crafting link (the requester's side
 * stays linked to it), its owner and its elapsed time. From that tick on it runs on the unified engine,
 * fast path and contract 3 batches included, and the logic only fronts it ({@link StandardFront}).
 *
 * <p>Jobs with supported CPU logic can move even while only waiting for their final output. The sink
 * chooses a lane for each provider after admission. A CPU that cannot take a v3 job now is asked again
 * next tick. Server thread only.</p>
 */
public final class OwnJobs {
    private static final Logger LOG = LogUtils.getLogger();
    private static final long NANOS_PER_TICK = 50_000_000L;
    private static final Set<Object> REPORTED = Collections.newSetFromMap(new WeakHashMap<>());

    private OwnJobs() {
    }

    /**
     * The logic's {@code tickCraftingLogic}: its own job, if any, moves to the v3 engine, the CPU's v3 jobs run, once per
     * server tick, and open menus hear of that tick's changes. Whether the logic then only shows its job and runs nothing.
     */
    public static boolean tick(FrontLogic logic) {
        adopt(logic);
        Fronts.tick(logic);
        UnifiedTicker.tickHost(logic.aco$host(), RuntimeHost.now());
        Fronts.refresh(logic);
        return logic instanceof FrontLogic.Shown shown && shown.aco$shows();
    }

    /** The logic's {@code tickCraftingLogic}: its own job, if any, moves to the v3 engine. */
    public static void adopt(FrontLogic logic) {
        adopt(logic, null);
    }

    /**
     * The end of the logic's {@code trySubmitJob}, where another mod looks at the logic: AE2's code started the craft of
     * {@code plan}, every hook on it included, and the v3 engine takes it over at once. One it does not take stays the
     * logic's for good, as the mod that hooks the logic may count on it from now on.
     */
    public static void submitted(FrontLogic logic, ICraftingPlan plan, ICraftingSubmitResult result) {
        if (ShownJob.wanted(logic) && result != null && result.successful() && logic.aco$front() == null) {
            adopt(logic, plan);
            FrontLogic.OwnJob.keep(logic);
        }
    }

    private static void adopt(FrontLogic logic, ICraftingPlan plan) {
        FrontLogic.OwnJob own = pending(logic);
        UnifiedHost host = own == null ? null : logic.aco$host();
        GridRuntime<AEKey> runtime = host == null ? null : RuntimeHost.of(host.aco$grid());
        if (runtime == null) {
            return;
        }
        JobAccess job = own.job();
        if (!accepts(host, runtime)) {
            warnKept(job, "cluster has pending saved slots or no room");
            return;
        }
        String reason = rejection(logic, host.aco$grid(), job);
        if (reason != null) {
            warnKept(job, reason);
            FrontLogic.OwnJob.keep(job);
            return;
        }
        start(logic, host, runtime, own, plan);
    }

    /** The job the logic of an active CPU runs itself and that was not kept on it before, or null. */
    private static FrontLogic.OwnJob pending(FrontLogic logic) {
        if (logic.aco$front() != null || !logic.aco$ownJob() || !logic.aco$cpuActive()) {
            return null;
        }
        FrontLogic.OwnJob own = logic.aco$ownJobParts();
        return own == null || FrontLogic.OwnJob.kept(own.job()) ? null : own;
    }

    private static boolean accepts(UnifiedHost host, GridRuntime<AEKey> runtime) {
        ClusterJobs jobs = host.aco$jobs();
        if (!jobs.accepts() && host.aco$cpuActive()) {
            UnifiedJobs.restorePending(host, runtime);
        }
        return jobs.accepts();
    }

    private static String rejection(FrontLogic logic, IGrid grid, JobAccess job) {
        if (!AcoFlags.ENABLE_STANDARD_V3) {
            return "standard v3 execution is disabled";
        }
        if (job.aco$finalOutput() == null || job.aco$remainingAmount() <= 0) {
            return "no remaining final output";
        }
        if (!(grid.getCraftingService() instanceof CraftingService)) {
            return "unsupported crafting service";
        }
        if (FrontMixins.vetoed(logic.getClass())) {
            return "incompatible CPU logic mixin";
        }
        String claim = Claims.reason(logic, grid, job.aco$tasks().keySet());
        return claim != null ? claim : taskRejection(job);
    }

    private static String taskRejection(JobAccess job) {
        Map<IPatternDetails, ?> tasks = job.aco$tasks();
        if (!StandardSubmit.standardProviders(tasks.keySet())) {
            return "missing pattern details";
        }
        for (Object task : tasks.values()) {
            if (!(task instanceof TaskProgressAccess)) {
                return "unreadable task progress";
            }
        }
        return tasks.isEmpty() && job.aco$waitingFor().list.get(job.aco$finalOutput().what()) <= 0
                ? "no tasks or final output in flight" : null;
    }

    private static void warnKept(JobAccess job, String reason) {
        if (REPORTED.add(job)) {
            LOG.warn("ACO kept job {} ({} x{} left, {} tasks) on legacy logic: {}",
                    job.aco$link().getCraftingID(), job.aco$finalOutput(), job.aco$remainingAmount(),
                    job.aco$tasks().size(), reason);
        }
    }

    private static void start(FrontLogic logic, UnifiedHost host, GridRuntime<AEKey> runtime, FrontLogic.OwnJob own,
            ICraftingPlan source) {
        ClusterJobs jobs = host.aco$jobs();
        JobAccess access = own.job();
        UUID craftId = access.aco$link().getCraftingID();
        long started = RuntimeHost.now() - own.tracker().getLong("elapsedTime") / NANOS_PER_TICK;
        UnifiedJob job = runtime.submitDirect(craftId, jobs.slotId(), plan(own, source), started);
        if (!jobs.engine().trySubmit(jobs.reservation(job, BigInteger.ZERO, true))) {
            runtime.jobs().remove(craftId);
            warnKept(access, "cluster rejected the reservation");
            return;
        }
        for (var waiting : access.aco$waitingFor().list) {
            if (waiting.getLongValue() > 0) {
                job.expectOutput(KeyIndex.GLOBAL.idOf(waiting.getKey()), BigInteger.valueOf(waiting.getLongValue()),
                        runtime.waitingMask());
            }
        }
        boolean paused = FrontLogic.Pausable.ownPaused(logic);
        if (ShownJob.wanted(logic)) {
            ShownJob.keep(logic, own);
        } else {
            logic.aco$dropOwnJob();
        }
        Integer player = access.aco$playerId();
        StandardFront front = new StandardFront(logic, new FrontInfo(access.aco$link(),
                player == null ? -1 : player, access.aco$finalOutput(), own.tracker().getCompound("startedWork"),
                source != null && !(source instanceof CraftingPlan)));
        front.attach(job);
        UnifiedSlot slot = new UnifiedSlot();
        slot.bind(job, runtime);
        slot.front(front);
        jobs.add(slot);
        logic.aco$front(front);
        FrontLogic.Pausable.began(logic, paused);
        host.aco$capacityChanged();
        UnifiedTicker.register(host);
        logic.aco$touch();
        if (source == null) {
            LOG.info("ACO moved the job {} ({} x{} left, {} tasks) of a {} to the unified engine", craftId,
                access.aco$finalOutput().what(), access.aco$remainingAmount(), job.tasks().size(),
                logic.getClass().getSimpleName());
        }
    }

    /**
     * The job as a v3 plan: what is left of its output, the CPU's items held, its tasks in its order; those of the plan
     * {@code source} it was just submitted with in that plan's order, with what ACO's planner chose for their slots.
     */
    private static UnifiedPlan plan(FrontLogic.OwnJob own, ICraftingPlan source) {
        JobAccess access = own.job();
        UnifiedPlanBuilder builder = new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(access.aco$finalOutput().what()),
                BigInteger.valueOf(access.aco$remainingAmount()));
        held(own, builder);
        if (source == null) {
            tasks(access, builder);
        } else {
            StandardSubmit.tasks(source, builder);
        }
        return builder.build(BigInteger.ZERO, false);
    }

    /** The CPU's items: the job holds them, as a new job holds what it took from the network. */
    private static void held(FrontLogic.OwnJob own, UnifiedPlanBuilder builder) {
        for (var held : own.inventory().list) {
            if (held.getLongValue() > 0) {
                builder.addExtracted(KeyIndex.GLOBAL.idOf(held.getKey()), BigInteger.valueOf(held.getLongValue()));
            }
        }
    }

    /** The executions each task of the job still has to push, in the job's order. */
    private static void tasks(JobAccess access, UnifiedPlanBuilder builder) {
        for (Map.Entry<IPatternDetails, ?> task : access.aco$tasks().entrySet()) {
            long left = task.getValue() instanceof TaskProgressAccess progress ? progress.aco$value() : 0L;
            if (left > 0) {
                builder.addTask(PatternIds.id(task.getKey()), BigInteger.valueOf(left));
            }
        }
    }

    /**
     * Which standard crafts belong to an unknown mod's own way of running them, on a CPU logic such a mod hooks ({@link
     * FrontMixins#watched}): one with a pattern the providers of a mod serve that drives the push loop itself ({@link
     * FrontMixins#loopOwners}), whose pushes into its own machines ACO does not know. They stay on the logic, where that mod
     * runs them; every other craft is the v3 engine's, whatever kind of plan it came as. NeoECOAE's providers are known: ACO
     * hands them the batches its own loop would ({@link EcoCrafting}).
     */
    private static final class Claims {
        private Claims() {
        }

        /** Why the craft with {@code patterns} stays on {@code logic}, or null. */
        static String reason(FrontLogic logic, IGrid grid, Iterable<IPatternDetails> patterns) {
            Set<String> owners = ShownJob.wanted(logic) ? FrontMixins.loopOwners(logic.getClass()) : Set.of();
            if (owners.isEmpty()) {
                return null;
            }
            for (IPatternDetails details : patterns) {
                String owner = server(grid, details, owners);
                if (owner != null) {
                    return "a provider of a mod that runs its crafts itself (" + owner + ")";
                }
            }
            return null;
        }

        /** Every provider is asked for, so that AE2's round robin over them ends where it was. */
        private static String server(IGrid grid, IPatternDetails details, Set<String> owners) {
            String found = null;
            for (ICraftingProvider provider : JobSink.Providers.AE2.of(grid, details)) {
                String name = provider.getClass().getName();
                found = owners.contains(FrontMixins.root(name)) && runsItself(provider) ? name : found;
            }
            return found;
        }

        /**
         * Whether its mod's push loop may hand {@code provider} crafts by a way of its own. One of AE2's providers with
         * more slots or another look takes them by AE2's {@code pushPattern} alone, whoever pushes.
         */
        private static boolean runsItself(ICraftingProvider provider) {
            return !EcoCrafting.knows(provider) && !PlainProviders.pushedByAe2(provider.getClass());
        }
    }
}
