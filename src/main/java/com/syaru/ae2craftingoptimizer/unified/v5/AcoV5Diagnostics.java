package com.syaru.ae2craftingoptimizer.unified.v5;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderProbe.Answer;
import com.syaru.ae2craftingoptimizer.unified.exec.JobProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedSlot;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBlockTarget;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallDiagnostic;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallReason;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Why jobs do not go on ({@code AcoUnifiedApi#diagnoseGrid}), found when asked: each step left is taken through what a push
 * of it would meet, its inputs, its providers, the power, the machines. The executor records nothing for this and never
 * comes here; nothing is taken, pushed or changed. Server thread only.
 */
final class AcoV5Diagnostics {
    private final int slotId;
    private final UnifiedJob job;
    private final JobProbe probe;
    private final ProviderPlaces places;
    private final List<AcoStallDiagnostic<AEKey>> blocked = new ObjectArrayList<>();
    private final List<AcoStallDiagnostic<AEKey>> waiting = new ObjectArrayList<>();

    private AcoV5Diagnostics(UnifiedHost host, UnifiedSlot slot, ProviderPlaces places) {
        this.slotId = host.aco$jobs().slotId();
        this.job = slot.job();
        this.probe = new JobProbe(job, slot.tables().owed(), host);
        this.places = places;
    }

    /** The entries of every job of {@code grid} on a CPU {@code hosts} takes and with an id {@code jobs} takes. */
    static List<AcoStallDiagnostic<AEKey>> of(IGrid grid, Predicate<UnifiedHost> hosts, Predicate<UUID> jobs) {
        List<AcoStallDiagnostic<AEKey>> found = new ObjectArrayList<>();
        ProviderPlaces places = new ProviderPlaces(grid);
        for (UnifiedHost host : grid == null ? List.<UnifiedHost>of() : UnifiedSubmit.hosts(grid)) {
            if (host.aco$grid() == grid && hosts.test(host)) {
                add(host, jobs, places, found);
            }
        }
        return Collections.unmodifiableList(found);
    }

    private static void add(UnifiedHost host, Predicate<UUID> jobs, ProviderPlaces places,
            List<AcoStallDiagnostic<AEKey>> into) {
        for (UnifiedSlot slot : host.aco$jobs().liveSlots()) {
            if (slot.job() != null && jobs.test(slot.job().meta().jobId())) {
                add(host, slot, places, into);
            }
        }
    }

    private static void add(UnifiedHost host, UnifiedSlot slot, ProviderPlaces places,
            List<AcoStallDiagnostic<AEKey>> into) {
        AcoV5Diagnostics of = new AcoV5Diagnostics(host, slot, places);
        if (slot.paused() || !host.aco$cpuActive()) {
            of.whole(slot.paused() ? AcoStallReason.PAUSED : AcoStallReason.NO_ENERGY);
        } else {
            of.steps();
        }
        into.addAll(of.blocked);
        into.addAll(of.waiting);
    }

    private void whole(AcoStallReason reason) {
        blocked.add(entry(job.meta().targetKeyId(), job.meta().remainingTarget(), reason, List.of()));
    }

    /** Each step left; where none of them can go on, what is still out as well; the job itself where neither is left. */
    private void steps() {
        boolean runs = false;
        for (TaskState task : job.tasks()) {
            runs |= !task.isDone() && step(task);
        }
        if (!runs) {
            job.waitingFor().forEachNonZero(this::awaited);
            if (blocked.isEmpty() && waiting.isEmpty()) {
                whole(AcoStallReason.UNKNOWN);
            }
        }
    }

    /** Whether {@code task} can go on; an entry where it cannot. */
    private boolean step(TaskState task) {
        IPatternDetails details = PatternIds.details(task.patternId());
        FlatPattern flat = PatternIds.flat(task.patternId());
        BigInteger left = task.remainingExecutions();
        if (details == null || flat == null) {
            blocked.add(entry(job.meta().targetKeyId(), left, AcoStallReason.UNKNOWN, List.of()));
            return false;
        }
        int lacking = probe.lacking(flat, details);
        if (lacking != JobProbe.NOTHING) {
            waiting.add(entry(lacking, left, AcoStallReason.WAITING_INPUT, List.of()));
            return false;
        }
        List<AcoBlockTarget> locations = new ObjectArrayList<>();
        AcoStallReason reason = refusal(details, locations);
        if (reason != null) {
            blocked.add(entry(flat.primaryOutputKeyId(), left, reason, locations));
        }
        return reason == null;
    }

    /** Why no provider takes a craft of {@code details}, whose inputs are there, or null; the providers it is about. */
    private AcoStallReason refusal(IPatternDetails details, List<AcoBlockTarget> locations) {
        List<ICraftingProvider> providers = probe.providers(details);
        if (providers.isEmpty()) {
            return AcoStallReason.NO_PROVIDER;
        }
        if (!probe.powered(details)) {
            return AcoStallReason.NO_ENERGY;
        }
        List<Answer> answers = new ObjectArrayList<>(providers.size());
        for (ICraftingProvider provider : providers) {
            answers.add(probe.ask(provider, details));
        }
        if (answers.contains(Answer.TAKES)) {
            return null;
        }
        Answer why = telling(answers);
        for (int i = 0; i < answers.size(); i++) {
            if (answers.get(i) == why) {
                places.add(providers.get(i), locations);
            }
        }
        return reason(why);
    }

    /** Of providers that refuse for several reasons, the one that says most of what to look at. */
    private static Answer telling(List<Answer> answers) {
        for (Answer answer : List.of(Answer.FULL, Answer.BUSY, Answer.UNKNOWN)) {
            if (answers.contains(answer)) {
                return answer;
            }
        }
        return Answer.OFFLINE;
    }

    private static AcoStallReason reason(Answer why) {
        return switch (why) {
            case FULL -> AcoStallReason.TARGET_FULL;
            case BUSY -> AcoStallReason.PROVIDER_BUSY;
            case OFFLINE -> AcoStallReason.NO_PROVIDER;
            default -> AcoStallReason.UNKNOWN;
        };
    }

    /** Key {@code id} is out, with the providers of the job's patterns that make it. */
    private void awaited(int id) {
        List<AcoBlockTarget> locations = new ObjectArrayList<>();
        for (TaskState task : job.tasks()) {
            IPatternDetails details = PatternIds.details(task.patternId());
            if (details != null && makes(PatternIds.flat(task.patternId()), id)) {
                probe.providers(details).forEach(provider -> places.add(provider, locations));
            }
        }
        blocked.add(entry(id, job.waitingFor().getBig(id), AcoStallReason.WAITING_OUTPUT, locations));
    }

    private static boolean makes(FlatPattern flat, int id) {
        for (int i = 0; i < flat.outputCount(); i++) {
            if (flat.outputKeyId(i) == id) {
                return true;
            }
        }
        return false;
    }

    private AcoStallDiagnostic<AEKey> entry(int key, BigInteger remaining, AcoStallReason reason,
            List<AcoBlockTarget> locations) {
        return new AcoStallDiagnostic<>(job.meta().jobId(), slotId, KeyIndex.GLOBAL.keyOf(job.meta().targetKeyId()),
                KeyIndex.GLOBAL.keyOf(key), remaining, reason, locations);
    }
}
