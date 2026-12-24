package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * What the v3 jobs of an AE2 crafting CPU await, as the CPU's own logic reports it to AE2's crafting service
 * ({@code getWaitingFor}, {@code getAllWaitingFor}, and the tick of its last change that makes the service recount what
 * is being crafted): a standard craft's through its front ({@link Fronts}), an ACO order's (no front) here. Level
 * emitters in crafting mode thus see an order's awaited items, its emitted items included, as AE2's own job's, and
 * hear of every change of them in the tick it happens, as AE2's {@code postChange} marks the logic modified.
 */
public final class OrderWaits {
    /** The CPU's jobs await nothing AE2's own job does not report: AE2 answers. */
    public static final long AE2 = -1L;

    private OrderWaits() {
    }

    /** What the CPU's v3 jobs await of {@code key}, or {@link #AE2} when no v3 job runs on it. */
    public static long waiting(FrontLogic logic, AEKey key) {
        StandardFront front = logic.aco$front();
        if (front != null) {
            return Fronts.waiting(logic, key);
        }
        long sum = AE2;
        for (UnifiedSlot slot : slots(logic)) {
            if (slot.front() == null) {
                long held = Math.max(sum, 0L);
                long more = FrontView.waiting(slot.job(), key);
                sum = held > Long.MAX_VALUE - more ? Long.MAX_VALUE : held + more;
            }
        }
        return sum;
    }

    /** Adds every key the CPU's v3 jobs await; whether they answer for the CPU (AE2's own job then holds none). */
    public static boolean addAll(FrontLogic logic, Set<AEKey> out) {
        if (logic.aco$front() != null) {
            Fronts.allWaiting(logic, out);
            return true;
        }
        boolean any = false;
        for (UnifiedSlot slot : slots(logic)) {
            if (slot.front() == null) {
                FrontView.addWaiting(slot.job(), out);
                any = true;
            }
        }
        return any;
    }

    /** Whether what the CPU's v3 jobs await changed since the crafting service last read the logic's last change. */
    public static boolean changed(FrontLogic logic) {
        UnifiedHost host = logic.aco$host();
        return host != null && host.aco$waitsChanged(stamp(logic));
    }

    /** A stamp of what the CPU's v3 jobs await: it changes whenever any of it changes, or a job comes or goes. */
    static long stamp(FrontLogic logic) {
        UnifiedHost host = logic.aco$host();
        return host == null ? 0L : stamp(host);
    }

    /** {@link #stamp(FrontLogic)} of a CPU: 0 while it runs no v3 job. */
    static long stamp(UnifiedHost host) {
        long stamp = 0L;
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            stamp = stamp * 31L + slot.job().waitingFor().version() + 1L;
        }
        return stamp;
    }

    /**
     * What the CPU's ACO orders (its v3 jobs no logic fronts) await of {@code key}, up to a long: what a quantum
     * computer's orders add to the crafting service's count ({@link QuantumWaits}).
     */
    static long orders(UnifiedHost host, AEKey key) {
        long sum = 0L;
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            long more = slot.front() == null ? FrontView.waiting(slot.job(), key) : 0L;
            sum = sum > Long.MAX_VALUE - more ? Long.MAX_VALUE : sum + more;
        }
        return sum;
    }

    /** Adds every key the CPU's ACO orders (its v3 jobs no logic fronts) await. */
    static void addOrders(UnifiedHost host, Set<AEKey> out) {
        IntConsumer adder = FrontView.adder(out);
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            if (slot.front() == null) {
                slot.job().waitingFor().forEachNonZero(adder);
            }
        }
    }

    private static Iterable<UnifiedSlot> slots(FrontLogic logic) {
        UnifiedHost host = logic.aco$host();
        return host == null ? List.of() : host.aco$jobs().liveSlots();
    }
}
