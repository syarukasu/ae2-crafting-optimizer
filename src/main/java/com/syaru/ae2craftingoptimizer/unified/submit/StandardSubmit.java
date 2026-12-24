package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.runtime.audit.FrontMixins;
import com.syaru.ae2craftingoptimizer.unified.exec.AddOns;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.front.ShownJob;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;

/**
 * A standard craft (terminal, export bus, interface, any requester) submitted to a CPU logic runs as a
 * v3 job on the CPU's {@code ClusterJobs}, exactly as AE2's {@code trySubmitJob} starts its own: the same
 * checks in the same order, the plan's items taken from the network up front (all or nothing), the
 * crafting links made and registered, the CPU's output shown and the owner told.
 *
 * <p>The logic keeps the job itself (AE2's own execution, which other mods' hooks reach) when its class
 * carries a foreign mixin beyond the execution loop ({@link FrontMixins}), when the plan has no pattern to
 * run (another mod drives such a job itself, as Advanced Quantum Engineering's exact jobs), or when the
 * plan relies on emitted items. The engine chooses each provider's lane when the pattern runs.</p>
 */
public final class StandardSubmit {
    private static final String AAE_PROVIDER = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
    private static final String INSANE_PROVIDER = "jp.main.taikun.insaneae.provider.InsanePatternProviderLogic";

    private StandardSubmit() {
    }

    /** What AE2 passes to {@code trySubmitJob}. */
    public record Request(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester) {
    }

    /**
     * {@code trySubmitJob} of {@code logic}: AE2's result, or null to leave the job to the logic itself. Where another
     * mod looks at the logic, AE2's own code starts every job, and the v3 engine takes it over after it ({@link
     * OwnJobs#submitted}). A logic that fronts a craft already is busy, whatever the plan.
     */
    public static ICraftingSubmitResult submit(FrontLogic logic, Request request) {
        if (logic.aco$front() != null) {
            return CraftingSubmitResult.CPU_BUSY;
        }
        if (ShownJob.wanted(logic)) {
            return null;
        }
        UnifiedHost host = logic.aco$host();
        GridRuntime<AEKey> runtime = RuntimeHost.of(request.grid());
        if (host == null || runtime == null || !eligible(logic, request)) {
            return null;
        }
        ICraftingSubmitResult refused = refusal(logic, host, request);
        if (refused != null) {
            return refused;
        }
        UnifiedPlan plan = convert(request.plan());
        ListCraftingInventory taken = new ListCraftingInventory(key -> { });
        GenericStack missing = take(host, request, taken);
        if (missing != null) {
            return CraftingSubmitResult.missingIngredient(missing);
        }
        return StandardStart.start(logic, runtime, request, held(host, runtime, plan, taken));
    }

    /**
     * AE2's up-front draw ({@code tryExtractInitialItems}) into {@code taken}: the missing stack, or null when every item
     * was taken. Should the network throw in the middle of it (on a later key, with earlier keys already taken), the
     * items taken so far go back to the network and what it does not take to the {@code ReturnStore}, and the failure
     * goes on: nothing taken is lost, where AE2's CPU would put them back from its own inventory.
     */
    private static GenericStack take(UnifiedHost host, Request request, ListCraftingInventory taken) {
        try {
            return CraftingCpuHelper.tryExtractInitialItems(request.plan(), request.grid(), taken, request.src());
        } catch (RuntimeException | Error failure) {
            SubmitRollback.giveBack(host, taken.list, failure);
            throw failure;
        }
    }

    /**
     * The job that holds the items just taken, as AE2's {@code trySubmitJob} puts them straight into the CPU's inventory.
     * Should the job not come to be, the items go back to the network and what it does not take to the
     * {@code ReturnStore}: nothing taken is lost.
     */
    private static UnifiedJob held(UnifiedHost host, GridRuntime<AEKey> runtime, UnifiedPlan plan,
            ListCraftingInventory taken) {
        try {
            return runtime.submitDirect(UUID.randomUUID(), host.aco$jobs().slotId(), plan, RuntimeHost.now());
        } catch (RuntimeException | Error failure) {
            SubmitRollback.giveBack(host, taken.list, failure);
            throw failure;
        }
    }

    /** AE2's CPU checks in {@code trySubmitJob}'s order: busy, offline, too small; null if none fails. */
    private static ICraftingSubmitResult refusal(FrontLogic logic, UnifiedHost host, Request request) {
        if (logic.aco$ownJob() || !host.aco$jobs().accepts()) {
            return CraftingSubmitResult.CPU_BUSY;
        }
        if (!logic.aco$cpuActive()) {
            return CraftingSubmitResult.CPU_OFFLINE;
        }
        return logic.aco$freeBytes() < request.plan().bytes() ? CraftingSubmitResult.CPU_TOO_SMALL : null;
    }

    /**
     * Whether the v3 engine may run the plan for {@code logic}. A plan that awaits emitted items runs where the level
     * emitters that make them see what the CPU awaits ({@link UnifiedHost#aco$reportsOrderWaits}), as they see AE2's
     * job.
     */
    static boolean eligible(FrontLogic logic, Request request) {
        return AcoFlags.ENABLE_STANDARD_V3 && !request.plan().patternTimes().isEmpty()
                && emittedSeen(logic, request.plan())
                && request.grid().getCraftingService() instanceof CraftingService
                && !FrontMixins.vetoed(logic.getClass())
                && standardProviders(request.plan().patternTimes().keySet());
    }

    /** Whether the plan awaits no emitted items, or awaits them on a CPU whose awaited items the emitters see. */
    private static boolean emittedSeen(FrontLogic logic, ICraftingPlan plan) {
        return plan.emittedItems().isEmpty() || logic.aco$host().aco$reportsOrderWaits();
    }

    /** The sink selects the lane for each provider. Only missing pattern details prevent admission. */
    static boolean standardProviders(Iterable<IPatternDetails> patterns) {
        for (IPatternDetails details : patterns) {
            if (details == null) {
                return false;
            }
        }
        return true;
    }

    /** AE2's, Advanced AE's or InsaneAE's pattern provider, or a provider an add-on's batch target claims. */
    static boolean standard(ICraftingProvider provider, IPatternDetails details) {
        Class<?> type = provider.getClass();
        String name = type.getName();
        return provider instanceof PatternProviderLogic || AAE_PROVIDER.equals(name) || INSANE_PROVIDER.equals(name)
                || AddOns.registry().findBatchTarget(provider, details, null).isPresent();
    }

    /**
     * The plan as a v3 plan, made before anything is taken, so that a pattern a long cannot run throws with nothing
     * taken yet: the items AE2 takes up front ({@code usedItems}, all of them or none) are held, the emitted items
     * awaited (as AE2's job puts them in its {@code waitingFor}), the tasks in AE2's order, each with what ACO's planner
     * chose for its input slots where the plan is the one it made ({@link PlanSlots}).
     */
    static UnifiedPlan convert(ICraftingPlan plan) {
        GenericStack output = plan.finalOutput();
        UnifiedPlanBuilder builder = new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(output.what()),
                BigInteger.valueOf(output.amount()));
        for (var held : plan.usedItems()) {
            builder.addExtracted(KeyIndex.GLOBAL.idOf(held.getKey()), BigInteger.valueOf(held.getLongValue()));
        }
        for (var emitted : plan.emittedItems()) {
            builder.addEmitted(KeyIndex.GLOBAL.idOf(emitted.getKey()), BigInteger.valueOf(emitted.getLongValue()));
        }
        tasks(plan, builder);
        return builder.build(BigInteger.valueOf(plan.bytes()), false);
    }

    /** The plan's crafts, in its order, each with what ACO's planner chose for its slots. */
    static void tasks(ICraftingPlan plan, UnifiedPlanBuilder builder) {
        for (Map.Entry<IPatternDetails, Long> task : plan.patternTimes().entrySet()) {
            builder.addTask(PatternIds.id(task.getKey()), BigInteger.valueOf(task.getValue()),
                    PlanSlots.of(plan, task.getKey(), task.getValue()));
        }
    }
}
