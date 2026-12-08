package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;

/**
 * The {@code insertIntoCpus} gate of one grid: returns 0 without visiting any CPU only when no
 * tracked CPU anywhere waits for the key and the grid has no CPU that accepts keys outside its exact
 * {@code waitingFor} list (unknown CPU types, pending overload claims, unknown foreign mixins).
 */
public final class GridWaiting {
    private static int censusEpoch;

    private final ReferenceArrayList<CpuWaitingHost> tracked = new ReferenceArrayList<>();
    private final CpuCensus census;
    private final Class<?> serviceType;
    private int specialWaiters;
    private int seenEpoch = -1;
    private long seenTick = -1;
    private boolean eligible;

    public GridWaiting(Object service, CpuCensus census) {
        this.serviceType = service.getClass();
        this.census = census;
    }

    /** A job started, finished or was restored somewhere: every grid recounts before its next skip. */
    public static void bumpEpoch() {
        censusEpoch++;
    }

    /** CPU membership of this grid may have changed. */
    public void markDirty() {
        seenEpoch = -1;
    }

    /** HEAD of {@code insertIntoCpus}: true when no CPU of this grid can take {@code what}. */
    public boolean bypass(AEKey what, long tick) {
        if (seenEpoch != censusEpoch || seenTick != tick) {
            recount(tick);
        }
        eligible = specialWaiters == 0 && !WaitingBitMask.isWaited(KeyIndex.GLOBAL.peek(what))
                && !anyOverloadPending();
        if (AcoFlags.ENABLE_DIAG) {
            Diag.waitingCall(eligible);
            return false;
        }
        return eligible;
    }

    /** RETURN of {@code insertIntoCpus} in diagnostics mode: a skip-eligible call that inserted is a false negative. */
    public void afterInsert(long inserted) {
        if (AcoFlags.ENABLE_DIAG && eligible && inserted > 0) {
            Diag.waitingFalseNegative();
        }
    }

    /** Special waiters seen by the last recount (fixtures). */
    public int specialWaiters() {
        return specialWaiters;
    }

    private void recount(long tick) {
        seenEpoch = censusEpoch;
        seenTick = tick;
        tracked.clear();
        specialWaiters = ForeignMixins.waitingVetoed(serviceType) ? 1 : 0;
        for (ICraftingCPU cpu : census.cpus()) {
            CpuWaitingHost host = trackable(cpu);
            if (host == null) {
                specialWaiters++;
            } else {
                tracked.add(host);
            }
        }
    }

    /** The CPU's logic when its {@code waitingFor} list is mirrored and no unknown mixin changes insert. */
    private static CpuWaitingHost trackable(ICraftingCPU cpu) {
        Object logic = cpu instanceof CpuLogicOwner owner ? owner.aco$craftingLogic() : null;
        return logic instanceof CpuWaitingHost host && !ForeignMixins.waitingVetoed(logic.getClass()) ? host : null;
    }

    private boolean anyOverloadPending() {
        if (!OverloadProbe.ACTIVE) {
            return false;
        }
        for (CpuWaitingHost host : tracked) {
            if (host.aco$hasJob() && OverloadProbe.pending(host)) {
                return true;
            }
        }
        return false;
    }

    /** The CPUs {@code insertIntoCpus} can reach, as listed by the grid's crafting service. */
    @FunctionalInterface
    public interface CpuCensus {
        Iterable<ICraftingCPU> cpus();
    }
}
