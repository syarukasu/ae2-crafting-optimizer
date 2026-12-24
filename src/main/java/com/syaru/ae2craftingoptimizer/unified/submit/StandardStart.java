package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.crafting.IPatternDetails;
import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.core.sync.packets.CraftingJobStatusPacket;
import appeng.crafting.CraftingLink;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.unified.front.FrontInfo;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedSlot;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * The start of a standard craft's job once {@link StandardSubmit} took the plan's items into it, as AE2's
 * {@code trySubmitJob} ends: the CPU takes the job, the crafting links are made and registered, the CPU's output is
 * shown and the owner told.
 */
final class StandardStart {
    private StandardStart() {
    }

    /**
     * Starts {@code job}, which holds the plan's items: the CPU takes it or refuses it (the items then go back, as AE2
     * puts back a refused job's), and until the CPU's slot holds the job a failure undoes the submit whole
     * ({@link SubmitRollback}) instead of leaving the items in a job nothing runs.
     */
    static ICraftingSubmitResult start(FrontLogic logic, GridRuntime<AEKey> runtime, StandardSubmit.Request request,
            UnifiedJob job) {
        UnifiedHost host = logic.aco$host();
        StandardFront front;
        try {
            boolean taken = host.aco$jobs().engine().trySubmit(host.aco$jobs().reservation(job, BigInteger.ZERO, true));
            front = taken ? slotted(logic, runtime, request, job) : null;
        } catch (RuntimeException | Error failure) {
            Throwable undo = SubmitRollback.undo(host, runtime, job, new BigCountTable());
            if (undo != null) {
                failure.addSuppressed(undo);
            }
            throw failure;
        }
        if (front == null) {
            SubmitRollback.refuse(host, runtime, job, new BigCountTable());
            return CraftingSubmitResult.CPU_BUSY;
        }
        return shown(logic, request, job.meta().jobId(), front);
    }

    /** The job's awaited emitted items, its links and front, and the CPU slot that runs it. */
    private static StandardFront slotted(FrontLogic logic, GridRuntime<AEKey> runtime, StandardSubmit.Request request,
            UnifiedJob job) {
        for (var emitted : request.plan().emittedItems()) {
            job.expectOutput(KeyIndex.GLOBAL.idOf(emitted.getKey()), BigInteger.valueOf(emitted.getLongValue()),
                    runtime.waitingMask());
        }
        UUID craftId = job.meta().jobId();
        CraftingLink cpuLink = new CraftingLink(
                CraftingCpuHelper.generateLinkData(craftId, request.requester() == null, false), logic.aco$cpu());
        StandardFront front = new StandardFront(logic,
                new FrontInfo(cpuLink, playerId(request.src()), request.plan().finalOutput(), started(request.plan()),
                        false));
        front.attach(job);
        UnifiedSlot slot = new UnifiedSlot();
        slot.bind(job, runtime);
        slot.front(front);
        logic.aco$host().aco$jobs().add(slot);
        return front;
    }

    /** The CPU shows the job's output and tells its owner, as AE2's {@code trySubmitJob} ends. */
    private static ICraftingSubmitResult shown(FrontLogic logic, StandardSubmit.Request request, UUID craftId,
            StandardFront front) {
        UnifiedHost host = logic.aco$host();
        logic.aco$front(front);
        FrontLogic.Pausable.began(logic, false);
        host.aco$capacityChanged();
        UnifiedTicker.register(host);
        logic.aco$updateOutput(request.plan().finalOutput());
        logic.aco$touch();
        front.notifyOwner(CraftingJobStatusPacket.Status.STARTED);
        return link(request, craftId, front.info().link());
    }

    /** The requester's link, both links registered with the grid's crafting service; none if standalone. */
    private static ICraftingSubmitResult link(StandardSubmit.Request request, UUID craftId, CraftingLink cpuLink) {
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

    /**
     * AE2's elapsed-time tracker start: the emitted items, then each pattern's outputs times its executions, per key
     * type.
     */
    static CompoundTag started(ICraftingPlan plan) {
        CompoundTag work = new CompoundTag();
        for (var emitted : plan.emittedItems()) {
            addWork(work, emitted.getKey().getType().getId().toString(), emitted.getLongValue());
        }
        for (Map.Entry<IPatternDetails, Long> task : plan.patternTimes().entrySet()) {
            for (GenericStack output : task.getKey().getOutputs()) {
                addWork(work, output.what().getType().getId().toString(),
                        saturatedProduct(output.amount(), task.getValue()));
            }
        }
        return work;
    }

    private static void addWork(CompoundTag work, String type, long added) {
        long sum = work.getLong(type) + added;
        work.putLong(type, sum < 0 ? Long.MAX_VALUE : sum);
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
}
