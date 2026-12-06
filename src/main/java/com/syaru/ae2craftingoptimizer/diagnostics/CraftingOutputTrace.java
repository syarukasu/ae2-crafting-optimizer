package com.syaru.ae2craftingoptimizer.diagnostics;

import com.syaru.ae2craftingoptimizer.optimization.ServerTickClock;
import java.util.UUID;
import jdk.jfr.Enabled;
import jdk.jfr.Event;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;

/** Records the requester delivery result separately from the CPU's reported completion. */
public final class CraftingOutputTrace {
    private CraftingOutputTrace() {}

    @Name("aco.CraftingFinalOutput")
    @Enabled(true)
    @StackTrace(false)
    public static final class Delivery extends Event {
        public long tick;
        public String job;
        public long offered;
        public long accepted;
    }

    @Name("aco.CraftingJobOutcome")
    @Enabled(true)
    @StackTrace(false)
    public static final class Outcome extends Event {
        public long tick;
        public String job;
        public boolean completed;
    }

    public static void delivery(UUID jobId, long offered, long accepted) {
        var event = new Delivery();
        if (!event.isEnabled()) return;
        event.tick = ServerTickClock.currentTick();
        event.job = jobId.toString();
        event.offered = offered;
        event.accepted = accepted;
        event.commit();
    }

    public static void outcome(UUID jobId, boolean completed) {
        var event = new Outcome();
        if (!event.isEnabled()) return;
        event.tick = ServerTickClock.currentTick();
        event.job = jobId.toString();
        event.completed = completed;
        event.commit();
    }
}
