package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.TickOrderProbe;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * What the CPU logic mixins do for a fronted standard craft ({@link FrontLogic}): its tick, cancel and
 * saved state. The logic's getters answer from {@link FrontView}. Server thread only.
 */
public final class Fronts {
    private Fronts() {
    }

    /**
     * The logic's {@code tickCraftingLogic}: a link cancelled by its requester cancels the job, as AE2's
     * tick does; open menus hear of the job's changes. A front whose job its CPU has not restored yet meets
     * it, and one whose job its active CPU no longer holds (lost with its saved state) ends cancelled.
     */
    public static void tick(FrontLogic logic) {
        StandardFront front = logic.aco$front();
        UnifiedHost host = logic.aco$host();
        if (front == null || host == null) {
            return;
        }
        if (AcoFlags.ENABLE_DIAG) {
            TickOrderProbe.frontTick();
        }
        if (front.job() == null) {
            settle(logic, host, front);
        } else if (front.info().link().isCanceled()) {
            UnifiedJobs.cancel(host, front.jobId());
        } else {
            front.refreshMenus();
        }
    }

    private static void settle(FrontLogic logic, UnifiedHost host, StandardFront front) {
        UnifiedJobs.attachFronts(host);
        ClusterJobs jobs = host.aco$jobs();
        if (front.job() == null && logic.aco$cpuActive() && !jobs.hasSaved() && jobs.slot(front.jobId()) == null) {
            front.ended(false);
        }
    }

    /** The logic's {@code cancel} (terminal, requester, a quantum computer's sub-CPU killed): the job ends. */
    public static void cancel(FrontLogic logic) {
        StandardFront front = logic.aco$front();
        UnifiedHost host = logic.aco$host();
        if (front != null && host != null) {
            UnifiedJobs.cancel(host, front.jobId());
        }
    }

    /** The logic's {@code writeToNBT}: the front is saved beside AE2's data. */
    public static void save(FrontLogic logic, CompoundTag data) {
        StandardFront front = logic.aco$front();
        if (front != null) {
            data.put(FrontInfo.TAG, front.info().save());
        }
    }

    /** The logic's {@code readFromNBT}: the front saved with it, met by its job once the CPU restores it. */
    public static void load(FrontLogic logic, CompoundTag data) {
        FrontInfo info = data.contains(FrontInfo.TAG, Tag.TAG_COMPOUND)
                ? FrontInfo.load(data.getCompound(FrontInfo.TAG), logic.aco$cpu()) : null;
        logic.aco$front(info == null ? null : new StandardFront(logic, info));
    }

    /** The front of {@code logic} if it fronts the job {@code jobId}, else null. */
    public static StandardFront frontOf(Object logic, UUID jobId) {
        StandardFront front = logic instanceof FrontLogic fronting ? fronting.aco$front() : null;
        return front != null && front.jobId().equals(jobId) ? front : null;
    }

    /** The requested output, as AE2's {@code getFinalJobOutput}. */
    public static GenericStack output(FrontLogic logic) {
        return logic.aco$front().info().output();
    }

    /** The front's link, as AE2's {@code getLastLink} (the crafting service registers it again on load). */
    public static Object link(FrontLogic logic) {
        return logic.aco$front().info().link();
    }

    /** The front's elapsed-time tracker in AE2's saved form. */
    public static CompoundTag tracker(FrontLogic logic) {
        return logic.aco$front().trackerTag();
    }

    public static long stored(FrontLogic logic, AEKey key) {
        return FrontView.stored(logic.aco$front().job(), key);
    }

    public static long waiting(FrontLogic logic, AEKey key) {
        return FrontView.waiting(logic.aco$front().job(), key);
    }

    public static long pending(FrontLogic logic, AEKey key) {
        return FrontView.pending(logic.aco$front().job(), key);
    }

    public static void allItems(FrontLogic logic, KeyCounter out) {
        FrontView.addAll(logic.aco$front().job(), out);
    }

    public static void allWaiting(FrontLogic logic, Set<AEKey> out) {
        FrontView.addWaiting(logic.aco$front().job(), out);
    }
}
