package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.api.TaskProgressAccess;
import com.syaru.ae2craftingoptimizer.runtime.FrontMixins;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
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
    /** Jobs that stay on their logic; weak, so a finished job is forgotten with it. */
    private static final Set<Object> KEPT = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<Object> REPORTED = Collections.newSetFromMap(new WeakHashMap<>());

    private OwnJobs() {
    }

    /** The logic's {@code tickCraftingLogic}: its own job, if any, moves to the v3 engine. */
    public static void adopt(FrontLogic logic) {
        OwnJob own = pending(logic);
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
            KEPT.add(job);
            return;
        }
        start(logic, host, runtime, own);
    }

    /** The job the logic of an active CPU runs itself and that was not kept on it before, or null. */
    private static OwnJob pending(FrontLogic logic) {
        if (logic.aco$front() != null || !logic.aco$ownJob() || !logic.aco$cpuActive()) {
            return null;
        }
        OwnJob own = logic.aco$ownJobParts();
        return own == null || KEPT.contains(own.job()) ? null : own;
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
        return taskRejection(job);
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

    private static void start(FrontLogic logic, UnifiedHost host, GridRuntime<AEKey> runtime, OwnJob own) {
        ClusterJobs jobs = host.aco$jobs();
        JobAccess access = own.job();
        UUID craftId = access.aco$link().getCraftingID();
        long started = AeUnifiedApi.now() - own.tracker().getLong("elapsedTime") / NANOS_PER_TICK;
        UnifiedJob job = runtime.submitDirect(craftId, jobs.slotId(), plan(own), started);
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
        logic.aco$dropOwnJob();
        Integer player = access.aco$playerId();
        StandardFront front = new StandardFront(logic, new FrontInfo(access.aco$link(),
                player == null ? -1 : player, access.aco$finalOutput(), own.tracker().getCompound("startedWork")));
        front.attach(job);
        UnifiedSlot slot = new UnifiedSlot();
        slot.bind(job, runtime);
        slot.front(front);
        jobs.add(slot);
        logic.aco$front(front);
        host.aco$capacityChanged();
        UnifiedTicker.register(host);
        logic.aco$touch();
        LOG.info("ACO moved the job {} ({} x{} left, {} tasks) of a {} to the unified engine", craftId,
                access.aco$finalOutput().what(), access.aco$remainingAmount(), job.tasks().size(),
                logic.getClass().getSimpleName());
    }

    /** The job as a v3 plan: what is left of its output, the CPU's items held, its tasks in its order. */
    private static UnifiedPlan plan(OwnJob own) {
        JobAccess access = own.job();
        UnifiedPlanBuilder builder = new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(access.aco$finalOutput().what()),
                BigInteger.valueOf(access.aco$remainingAmount()));
        held(own, builder);
        tasks(access, builder);
        return builder.build(BigInteger.ZERO, false);
    }

    /** The CPU's items: the job holds them, as a new job holds what it took from the network. */
    private static void held(OwnJob own, UnifiedPlanBuilder builder) {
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
}
