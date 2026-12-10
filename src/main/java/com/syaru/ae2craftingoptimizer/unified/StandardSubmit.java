package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.core.sync.packets.CraftingJobStatusPacket;
import appeng.crafting.CraftingLink;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.runtime.FrontMixins;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * A standard craft (terminal, export bus, interface, any requester) submitted to a CPU logic runs as a
 * v3 job on the CPU's {@link ClusterJobs}, exactly as AE2's {@code trySubmitJob} starts its own: the same
 * checks in the same order, the plan's items taken from the network up front (all or nothing), the
 * crafting links made and registered, the CPU's output shown and the owner told.
 *
 * <p>The logic keeps the job itself (AE2's own execution, which other mods' hooks reach) when its class
 * carries a foreign mixin beyond the execution loop ({@link FrontMixins}), when the plan has no pattern to
 * run (another mod drives such a job itself, as Advanced Quantum Engineering's exact jobs), when the plan
 * relies on emitted items, or when a pattern of the plan is served by anything but a pattern provider of AE2,
 * Advanced AE or InsaneAE, or a provider an add-on claims through contract 3 ({@code AcoBatchTargetSpi}, which
 * then takes the job's whole batches): these jobs (overload providers of other mods, for example) are the slow
 * path, left to the CPU's own logic as they are. A provider that does not push exactly as AE2's does is pushed
 * one copy at a time through its own {@code pushPattern} by the engine's slow lane.</p>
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
     * {@code trySubmitJob} of {@code logic}: AE2's result, or null to leave the job to the logic itself.
     */
    public static ICraftingSubmitResult submit(FrontLogic logic, Request request) {
        UnifiedHost host = logic.aco$host();
        GridRuntime<AEKey> runtime = RuntimeHost.of(request.grid());
        if (host == null || runtime == null || !eligible(logic, request)) {
            return null;
        }
        ICraftingSubmitResult refused = refusal(logic, host, request);
        if (refused != null) {
            return refused;
        }
        ListCraftingInventory taken = new ListCraftingInventory(key -> { });
        GenericStack missing = CraftingCpuHelper.tryExtractInitialItems(request.plan(), request.grid(), taken,
                request.src());
        if (missing != null) {
            return CraftingSubmitResult.missingIngredient(missing);
        }
        return start(logic, runtime, request, taken);
    }

    /** AE2's CPU checks in {@code trySubmitJob}'s order: busy, offline, too small; null if none fails. */
    private static ICraftingSubmitResult refusal(FrontLogic logic, UnifiedHost host, Request request) {
        if (logic.aco$front() != null || logic.aco$ownJob() || !host.aco$jobs().accepts()) {
            return CraftingSubmitResult.CPU_BUSY;
        }
        if (!logic.aco$cpuActive()) {
            return CraftingSubmitResult.CPU_OFFLINE;
        }
        return logic.aco$freeBytes() < request.plan().bytes() ? CraftingSubmitResult.CPU_TOO_SMALL : null;
    }

    /** Whether the v3 engine may run the plan for {@code logic}. */
    static boolean eligible(FrontLogic logic, Request request) {
        return AcoFlags.ENABLE_STANDARD_V3 && !request.plan().patternTimes().isEmpty()
                && request.plan().emittedItems().isEmpty()
                && request.grid().getCraftingService() instanceof CraftingService crafting
                && !FrontMixins.vetoed(logic.getClass())
                && standardProviders(crafting, request.plan().patternTimes().keySet());
    }

    /** Whether every provider of every one of {@code patterns} can run on the v3 engine. */
    static boolean standardProviders(CraftingService crafting, Iterable<IPatternDetails> patterns) {
        for (IPatternDetails details : patterns) {
            for (ICraftingProvider provider : crafting.getProviders(details)) {
                if (!standard(provider, details)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** AE2's, Advanced AE's or InsaneAE's pattern provider, or a provider an add-on's batch target claims. */
    static boolean standard(ICraftingProvider provider, IPatternDetails details) {
        Class<?> type = provider.getClass();
        String name = type.getName();
        return type == PatternProviderLogic.class || AAE_PROVIDER.equals(name) || INSANE_PROVIDER.equals(name)
                || AcoV5.registry().findBatchTarget(provider, details, null).isPresent();
    }

    private static ICraftingSubmitResult start(FrontLogic logic, GridRuntime<AEKey> runtime, Request request,
            ListCraftingInventory taken) {
        UnifiedHost host = logic.aco$host();
        ClusterJobs jobs = host.aco$jobs();
        UUID craftId = UUID.randomUUID();
        UnifiedJob job = runtime.submitDirect(craftId, jobs.slotId(), convert(request.plan(), taken),
                AeUnifiedApi.now());
        if (!jobs.engine().trySubmit(jobs.reservation(job, BigInteger.ZERO, true))) {
            runtime.jobs().remove(craftId);
            giveBack(request, taken);
            return CraftingSubmitResult.CPU_BUSY;
        }
        CraftingLink cpuLink = new CraftingLink(
                CraftingCpuHelper.generateLinkData(craftId, request.requester() == null, false), logic.aco$cpu());
        StandardFront front = new StandardFront(logic,
                new FrontInfo(cpuLink, playerId(request.src()), request.plan().finalOutput(), started(request.plan())));
        front.attach(job);
        UnifiedSlot slot = new UnifiedSlot();
        slot.bind(job, runtime);
        slot.front(front);
        jobs.add(slot);
        logic.aco$front(front);
        host.aco$capacityChanged();
        UnifiedTicker.register(host);
        logic.aco$updateOutput(request.plan().finalOutput());
        logic.aco$touch();
        front.notifyOwner(CraftingJobStatusPacket.Status.STARTED);
        return link(request, craftId, cpuLink);
    }

    /** The requester's link, both links registered with the grid's crafting service; none if standalone. */
    private static ICraftingSubmitResult link(Request request, UUID craftId, CraftingLink cpuLink) {
        if (request.requester() == null) {
            return CraftingSubmitResult.successful(null);
        }
        CraftingLink requesterLink = new CraftingLink(CraftingCpuHelper.generateLinkData(craftId, false, true),
                request.requester());
        CraftingService crafting = (CraftingService) request.grid().getCraftingService();
        crafting.addLink(cpuLink);
        crafting.addLink(requesterLink);
        return CraftingSubmitResult.successful(requesterLink);
    }

    /** The plan as a v3 plan: the items taken up front are held, the tasks in AE2's order. */
    static UnifiedPlan convert(ICraftingPlan plan, ListCraftingInventory taken) {
        GenericStack output = plan.finalOutput();
        UnifiedPlanBuilder builder = new UnifiedPlanBuilder(KeyIndex.GLOBAL.id(output.what()),
                BigInteger.valueOf(output.amount()));
        for (var held : taken.list) {
            builder.addExtracted(KeyIndex.GLOBAL.id(held.getKey()), BigInteger.valueOf(held.getLongValue()));
        }
        for (Map.Entry<IPatternDetails, Long> task : plan.patternTimes().entrySet()) {
            builder.addTask(PatternIds.id(task.getKey()), BigInteger.valueOf(task.getValue()));
        }
        return builder.build(BigInteger.valueOf(plan.bytes()), false);
    }

    /** AE2's elapsed-time tracker start: each pattern's outputs times its executions, per key type. */
    static CompoundTag started(ICraftingPlan plan) {
        CompoundTag work = new CompoundTag();
        for (Map.Entry<IPatternDetails, Long> task : plan.patternTimes().entrySet()) {
            for (GenericStack output : task.getKey().getOutputs()) {
                String type = output.what().getType().getId().toString();
                long added = saturatedProduct(output.amount(), task.getValue());
                long sum = work.getLong(type) + added;
                work.putLong(type, sum < 0 ? Long.MAX_VALUE : sum);
            }
        }
        return work;
    }

    private static long saturatedProduct(long a, long b) {
        long high = Math.multiplyHigh(a, b);
        long low = a * b;
        return high != 0 || low < 0 ? Long.MAX_VALUE : low;
    }

    private static int playerId(IActionSource src) {
        Player player = src.player().orElse(null);
        return player instanceof ServerPlayer serverPlayer ? IPlayerRegistry.getPlayerId(serverPlayer) : -1;
    }

    /** A job the engine refused after its items were taken: they go back to the network. */
    private static void giveBack(Request request, ListCraftingInventory taken) {
        var storage = request.grid().getStorageService().getInventory();
        for (var held : taken.list) {
            storage.insert(held.getKey(), held.getLongValue(), Actionable.MODULATE, request.src());
        }
    }
}
