package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.PushProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 3.0.1 item 3: the push step ({@code PushStep}) and its reusable receipt ({@code PushReceipt}) keep the job's
 * inventory exact when a provider throws.
 * <ul>
 *   <li>AE2's push per copy, throwing at every position of a batch: the copies taken before are booked, the copy
 *       in flight leaves all its inputs (AE2 puts none back), the copies never handed over come back.</li>
 *   <li>The same step pushes again after a throw: its receipt starts empty, the rest of the choice goes on, and
 *       the job ends holding exactly what it never pushed.</li>
 *   <li>A bulk push that throws mid-insert: its stranded copies keep out only the keys it began to hand over,
 *       in key order; the others come back.</li>
 * </ul>
 */
public final class PushStepFixture {
    private static final long COPIES = 6L;
    private static final Map<String, AEKey> KEYS = new HashMap<>();

    private PushStepFixture() {
    }

    public static void main(String[] args) {
        receipts();
        for (int failAt = 1; failAt <= COPIES; failAt++) {
            perCopyThrow(failAt);
        }
        bulkThrow();
        hookedEdges();
        System.out.println("Push step fixture passed (a throw at each of " + COPIES + " copies books what went and "
                + "returns what never left; a hooked provider's own push at both ends of a batch; the reused receipt starts empty; a bulk throw strands only the keys "
                + "begun)");
    }

    private static void receipts() {
        PushProbe probe = new PushProbe();
        check(probe.taken() == 0L && probe.stranded() == 0L && probe.strandedAt(0) == 0L, "a fresh receipt is empty");
        probe.perCopy(3, true);
        check(probe.taken() == 3L && probe.stranded() == 1L && probe.strandedAt(5) == 1L,
                "a copy in flight is stranded with every key");
        probe.reset();
        check(probe.taken() == 0L && probe.stranded() == 0L, "reset empties it for the next push");
        probe.bulk(4L, 2L, 1);
        check(probe.taken() == 4L && probe.strandedAt(0) == 2L && probe.strandedAt(1) == 0L,
                "a bulk throw strands the keys it began only");
    }

    private static void perCopyThrow(int failAt) {
        Setup setup = new Setup("push_step_" + failAt, COPIES);
        int[] calls = {0};
        ICraftingProvider throwing = provider(() -> {
            calls[0]++;
            if (calls[0] == failAt) {
                throw new IllegalStateException("provider failed");
            }
            return true;
        });
        JobSink sink = setup.sink(List.of(throwing));
        ProviderBinding binding = sink.providersFor(setup.patternId).get(0);
        check(sink.slowInputsCover(setup.flat, COPIES) == COPIES, "every copy is covered");
        boolean threw = false;
        try {
            sink.pushSlowBatch(binding, setup.flat, COPIES);
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw && sink.slowPushedSoFar() == failAt - 1, "the copies before the throw are known: " + failAt);
        check(setup.held() == COPIES - failAt, "taken and in-flight copies left, the rest came back: " + failAt);
        check(setup.awaited() == failAt - 1, "only the taken copies are awaited");
        calls[0] = Integer.MIN_VALUE;
        long rest = COPIES - failAt;
        if (rest > 0L) {
            check(sink.pushSlowBatch(binding, setup.flat, rest) == rest && sink.slowPushedSoFar() == rest,
                    "the reused receipt counts the new push only: " + failAt);
        }
        check(setup.held() == 0L && setup.awaited() == COPIES - 1L,
                "nothing lost or doubled: one copy stranded, the rest pushed");
    }

    private static void bulkThrow() {
        AEKey a = key("push_step_bulk_a");
        AEKey b = key("push_step_bulk_b");
        AEKey c = key("push_step_bulk_c");
        int[] ids = {KeyIndex.GLOBAL.idOf(a), KeyIndex.GLOBAL.idOf(b), KeyIndex.GLOBAL.idOf(c)};
        long[] amounts = {3L, 2L, 1L};
        BigCountTable table = new BigCountTable();
        for (int i = 0; i < ids.length; i++) {
            table.addLong(ids[i], 100L);
        }
        PushProbe probe = new PushProbe().bulk(5L, 2L, 2);
        check(probe.book(table, new AEKey[] {a, b, c}, ids, amounts, 10L), "ten copies taken");
        check(table.getLongClamped(ids[0]) == 100L - 3L * 7L && table.getLongClamped(ids[1]) == 100L - 2L * 7L
                && table.getLongClamped(ids[2]) == 100L - 5L, "pushed and begun keys out, unbegun keys back");
    }

    /**
     * A provider another mod hooks: a run's first and last copy go through its own push, a bulk push stands for those
     * between, and the provider ends as after AE2's push per copy.
     */
    private static void hookedEdges() {
        Random random = new Random(20_261_223L);
        for (int c = 0; c < 400; c++) {
            long copies = 1L + random.nextInt(3_000);
            Setup setup = new Setup("push_step_edged_" + c, copies);
            BulkWorld.Port port = new BulkWorld.Port();
            for (int faces = 1 + random.nextInt(3); faces > 0; faces--) {
                port.add(new BulkWorld.Target(false).room(setup.input, random.nextInt(2_000)));
            }
            BulkWorld.Port ae2 = port.copy();
            port.edged = true;
            ae2.bulk = false;
            long taken = push(setup, port, copies);
            long reference = push(new Setup("push_step_edged_" + c, copies), ae2, copies);
            String where = "hooked provider, case " + c + ": ";
            check(taken == reference, where + taken + " copies, AE2 pushes " + reference);
            for (int i = 0; i < port.targets.size(); i++) {
                check(port.targets.get(i).held.equals(ae2.targets.get(i).held), where + "target " + i);
            }
            check(setup.held() == copies - taken && setup.awaited() == taken, where + "booked exactly");
            check(taken < copies || port.lastPushOwn, where + "the last copy goes through the provider's own push");
            check(port.patternPushes <= 3, where + "a push per copy at the edges only: " + port.patternPushes);
        }
    }

    private static long push(Setup setup, BulkWorld.Port port, long copies) {
        JobSink sink = setup.sink(List.of(port));
        check(sink.slowInputsCover(setup.flat, copies) == copies, "every copy is covered");
        return sink.pushSlowBatch(sink.providersFor(setup.patternId).get(0), setup.flat, copies);
    }

    private static ICraftingProvider provider(java.util.function.BooleanSupplier push) {
        return BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "pushPattern" -> push.getAsBoolean();
            case "isBusy" -> false;
            default -> throw new AssertionError(m.getName());
        });
    }

    private static AEKey key(String name) {
        return KEYS.computeIfAbsent(name, one -> new BigWorld.Key(one, BigWorld.ITEMS, null, 0, 0));
    }

    /** A job of {@code copies} copies of one input to one output, its inventory holding every input. */
    private static final class Setup {
        private final AEKey input;
        private final int in;
        private final int out;
        private final int patternId;
        private final FlatPattern flat;
        private final UnifiedJob job;

        Setup(String name, long copies) {
            input = key(name + "_in");
            AEKey output = key(name + "_out");
            in = KeyIndex.GLOBAL.idOf(input);
            out = KeyIndex.GLOBAL.idOf(output);
            IPatternDetails pattern = new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(output, 1)},
                    new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(input, 1)}, 1, null,
                            false)});
            patternId = PatternIds.id(pattern);
            flat = PatternIds.flat(patternId);
            job = new UnifiedJob(UUID.randomUUID(), 1, new UnifiedPlanBuilder(out, BigInteger.valueOf(copies))
                    .addTask(patternId, BigInteger.valueOf(copies)).build(BigInteger.ONE, false), 0L);
            job.cpuInventory().addLong(in, copies);
        }

        long held() {
            return job.cpuInventory().getLongClamped(in);
        }

        long awaited() {
            return job.waitingFor().getLongClamped(out);
        }

        JobSink sink(List<ICraftingProvider> providers) {
            IEnergyService energy = BigWorld.proxy(IEnergyService.class,
                    (m, a) -> a[1] == Actionable.MODULATE ? a[0] : a[0]);
            IGrid grid = BigWorld.proxy(IGrid.class, (m, a) -> switch (m.getName()) {
                case "getEnergyService" -> energy;
                case "getCraftingService", "getStorageService" -> null;
                default -> throw new AssertionError(m.getName());
            });
            return SlowLaneProbe.sink(job, grid, providers, new WaitingBitMask());
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
