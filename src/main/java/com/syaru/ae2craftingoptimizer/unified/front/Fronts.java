package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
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
     * tick does. A front whose job its CPU has not restored yet meets it, and one whose job its active CPU
     * no longer holds (lost with its saved state) ends cancelled. Open menus hear of the job's changes after
     * the CPU's jobs ran ({@link #refresh}).
     */
    public static void tick(FrontLogic logic) {
        StandardFront front = logic.aco$front();
        UnifiedHost host = logic.aco$host();
        if (front == null || host == null) {
            return;
        }
        if (front.job() == null) {
            settle(logic, host, front);
        } else if (front.info().link().isCanceled()) {
            UnifiedJobs.cancel(host, front.jobId());
        }
    }

    /** After the CPU's jobs ran in the logic's tick: open menus hear of this tick's changes in this tick. */
    public static void refresh(FrontLogic logic) {
        StandardFront front = logic.aco$front();
        if (front != null && front.job() != null) {
            front.refreshMenus();
        }
    }

    /**
     * Before any job of {@code host} pushes in a tick: every standard craft whose link its requester
     * cancelled is cancelled first, whichever logic of the CPU (a quantum computer's sub-CPUs tick in
     * Advanced AE's order) or the end-of-tick catch-up runs the jobs, so no cancelled craft is pushed into.
     * The usual tick, with no cancelled link, allocates nothing.
     */
    static void cancelCanceled(UnifiedHost host) {
        int count = canceledLinks(host);
        if (count == 0) {
            return;
        }
        UUID[] ids = new UUID[count];
        int next = 0;
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            if (next < count && linkCanceled(slot)) {
                ids[next++] = slot.job().meta().jobId();
            }
        }
        for (UUID id : ids) {
            UnifiedJobs.cancel(host, id);
        }
    }

    /** How many of {@code host}'s live standard crafts have a cancelled link; allocates nothing. */
    private static int canceledLinks(UnifiedHost host) {
        int count = 0;
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            count += linkCanceled(slot) ? 1 : 0;
        }
        return count;
    }

    private static boolean linkCanceled(UnifiedSlot slot) {
        StandardFront front = slot.front();
        return front != null && slot.job() != null && front.info().link().isCanceled();
    }

    private static void settle(FrontLogic logic, UnifiedHost host, StandardFront front) {
        UnifiedJobs.attachFronts(host);
        ClusterJobs jobs = host.aco$jobs();
        if (front.job() == null && logic.aco$cpuActive() && !jobs.hasSaved() && jobs.slot(front.jobId()) == null) {
            front.ended(false);
        }
    }

    /**
     * Before any job of {@code host} pushes in a tick: every standard craft holds what other mods put into its logic's
     * inventory ({@link ShownJob#sweep}).
     */
    static void sweep(UnifiedHost host) {
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            if (slot.front() != null && slot.job() != null) {
                slot.front().sweep();
            }
        }
    }

    /**
     * The logic's own {@code insert}, called by another mod that brings a craft its outputs (NeoECOAE's workers): the v3
     * job takes what it awaits of it, as AE2's own job would. The crafting service calls it too, for what the jobs left of
     * an arrival they were offered: the job is not offered that again, or a final output would count twice.
     */
    public static long insert(FrontLogic logic, AEKey what, long amount, Actionable type) {
        StandardFront front = logic.aco$front();
        UnifiedJob job = front == null ? null : front.job();
        GridRuntime<AEKey> runtime = job == null ? null : RuntimeHost.unoffered(logic.aco$host().aco$grid(), what);
        int id = runtime == null || what == null ? -1 : KeyIndex.GLOBAL.lookup(what);
        if (id < 0 || amount <= 0L) {
            return 0L;
        }
        return type == Actionable.SIMULATE ? job.acceptableLong(id, amount)
                : job.acceptInsertedLong(id, amount, runtime.waitingMask());
    }

    /** Whether other mods' hooks on the logic may take items beside its v3 job ({@link FrontInfo#aside}). */
    public static boolean aside(FrontLogic logic) {
        return logic.aco$front() != null && logic.aco$front().aside();
    }

    /**
     * The logic's {@code cancel} (terminal, requester, a quantum computer's sub-CPU killed): the job ends,
     * its held items return, the front is cleared and the owner told. A second cancel, by the logic or by
     * its cluster, finds no front and does nothing.
     */
    public static void cancel(FrontLogic logic) {
        StandardFront front = logic.aco$front();
        UnifiedHost host = logic.aco$host();
        if (front != null && host != null) {
            UnifiedJobs.cancel(host, front.jobId());
        }
    }

    /**
     * The logic's {@code finishJob} called for the shown job by another mod (a card that completes a craft at its last
     * push): the v3 job ends with it, done or cancelled, its held items back in the network. Whether there was one; AE2's
     * own code then ends the shown job as the v3 job ends.
     */
    public static boolean finish(FrontLogic logic, boolean success) {
        StandardFront front = logic.aco$front();
        UnifiedHost host = logic.aco$host();
        if (front == null || host == null) {
            return false;
        }
        if (front.job() == null) {
            front.ended(success);
        } else {
            UnifiedJobs.finish(host, front.jobId(), success);
        }
        return true;
    }

    /** The logic's {@code writeToNBT}: the front is saved beside AE2's data. */
    public static void save(FrontLogic logic, CompoundTag data) {
        StandardFront front = logic.aco$front();
        if (front != null) {
            CompoundTag saved = front.info().save();
            ShownJob.save(logic, data, saved);
            data.put(FrontInfo.TAG, saved);
        }
    }

    /** Before the logic's {@code readFromNBT}: a job shown for a v3 job is read back as AE2 reads its own. */
    public static void beforeLoad(FrontLogic logic, CompoundTag data) {
        ShownJob.unpack(logic, data);
    }

    /**
     * The logic's {@code readFromNBT}: the front saved with it, met by its job once the CPU restores it. Where another mod
     * looks at the logic, a job AE2 read as the logic's own stays its own: it was left to it, or started before ACO ran.
     */
    public static void load(FrontLogic logic, CompoundTag data) {
        FrontInfo info = data.contains(FrontInfo.TAG, Tag.TAG_COMPOUND)
                ? FrontInfo.load(data.getCompound(FrontInfo.TAG), logic.aco$cpu()) : null;
        FrontInfo shown = ShownJob.read(logic, data, info);
        logic.aco$front(shown == null ? null : new StandardFront(logic, shown));
        if (shown == null && ShownJob.wanted(logic)) {
            FrontLogic.OwnJob.keep(logic);
        }
    }

    /** The logic's listeners (open menus) hear that {@code key} changed. */
    public static void tell(Iterable<Consumer<AEKey>> listeners, AEKey key) {
        for (Consumer<AEKey> listener : listeners) {
            listener.accept(key);
        }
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
        long awaited = FrontView.waiting(logic.aco$front().job(), key);
        KeyCounter aside = ShownJob.aside(logic);
        long more = aside == null ? 0L : aside.get(key);
        return awaited > Long.MAX_VALUE - more ? Long.MAX_VALUE : awaited + more;
    }

    public static long pending(FrontLogic logic, AEKey key) {
        return FrontView.pending(logic.aco$front().job(), key);
    }

    public static void allItems(FrontLogic logic, KeyCounter out) {
        FrontView.addAll(logic.aco$front().job(), out);
        KeyCounter aside = ShownJob.aside(logic);
        if (aside != null) {
            out.addAll(aside);
        }
    }

    public static void allWaiting(FrontLogic logic, Set<AEKey> out) {
        FrontView.addWaiting(logic.aco$front().job(), out);
        KeyCounter aside = ShownJob.aside(logic);
        if (aside != null) {
            aside.keySet().forEach(out::add);
        }
    }
}
