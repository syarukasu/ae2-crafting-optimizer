package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.exec.FastLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.SpiProbe;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * One booking contract for every push (3.0.1, 7.2): what a provider took is booked even when it throws
 * (inputs leave the job's inventory, energy is drawn, outputs are awaited, and the executor takes them
 * off the task), and the copy in flight leaves its inputs only, as AE2 took them out first; a draw the
 * network does not pay in full is counted and changes nothing else; an input gone before a push is
 * counted and the push does not go, as AE2 extracts a copy's inputs first; a pattern with exact inputs
 * that v2 does not flatten draws AE2's per-slot power; a contract 3 commit that throws is booked only
 * when its receipt shows it committed, and else the exception goes on and the job gives up its fast
 * lane (7.2b).
 */
public final class AccountingContractFixture {
    private AccountingContractFixture() {
    }

    public static void main(String[] args) {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true: the fixture reads the diagnostic counters");
        throwingProviderKeepsWhatItTook();
        shortfallsAreCounted();
        exactPowerIsPerSlot();
        ThrowingBatchTarget target = new ThrowingBatchTarget();
        AcoV5.registerBatchTarget(target);
        throwingCommitIsBookedOnlyByItsReceipt(target);
        throwingCommitGivesUpTheFastLane(target);
        committedBatchIsNeverGivenBack(target);
        System.out.println("Accounting contract fixture passed (a throwing push books what was taken, "
                + "short energy and stock counted, per-slot power, receipts after a throwing commit, "
                + "the fast lane given up when a commit throws on, a committed or unknown batch never given back)");
    }

    private static void throwingProviderKeepsWhatItTook() {
        Setup setup = new Setup("throwing", 10);
        double[] drawn = {0};
        int[] calls = {0};
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "pushPattern" -> {
                calls[0]++;
                if (calls[0] == 3) {
                    throw new IllegalStateException("provider failed");
                }
                yield true;
            }
            case "isBusy" -> false;
            default -> throw new AssertionError(m.getName());
        });
        JobSink sink = setup.sink(provider, energy(drawn, 1.0));
        ProviderBinding binding = sink.providersFor(setup.patternId).get(0);
        check(sink.slowInputsCover(setup.flat, 5L) == 5L, "five copies are covered");
        boolean threw = false;
        try {
            sink.pushSlowBatch(binding, setup.flat, 5L);
        } catch (IllegalStateException expected) {
            threw = expected.getMessage().equals("provider failed");
        }
        check(threw, "the provider's exception goes on");
        check(sink.slowPushedSoFar() == 2L, "the two copies taken before it are known");
        check(setup.held().getLongClamped(setup.in) == 7L,
                "they left the job's inventory, and so did the inputs of the copy in flight, as in AE2 (7.2b)");
        check(setup.job.waitingFor().getLongClamped(setup.out) == 2L, "their outputs are awaited");
        check(drawn[0] == 2.0 / setup.input.getAmountPerOperation(), "their energy was drawn");
    }

    private static void shortfallsAreCounted() {
        Setup setup = new Setup("short", 4);
        double[] drawn = {0};
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "pushPattern" -> true;
            case "isBusy" -> false;
            default -> throw new AssertionError(m.getName());
        });
        JobSink sink = setup.sink(provider, energy(drawn, 0.5));
        ProviderBinding binding = sink.providersFor(setup.patternId).get(0);
        long energyErrors = Diag.get(Diag.Counter.BATCH_ENERGY_ERRORS);
        long stockErrors = Diag.get(Diag.Counter.BATCH_STOCK_ERRORS);
        check(sink.slowInputsCover(setup.flat, 1L) == 1L, "one copy is covered");
        setup.held().subtractUpToLong(setup.in, 4L);
        check(sink.pushSlowBatch(binding, setup.flat, 1L) == 0L && drawn[0] == 0.0,
                "an input gone before the push: nothing goes and nothing is drawn, as AE2 extracts first (7.2b)");
        check(Diag.get(Diag.Counter.BATCH_STOCK_ERRORS) == stockErrors + 1, "the input short is counted");
        setup.held().addLong(setup.in, 1L);
        check(sink.pushSlowBatch(binding, setup.flat, 1L) == 1L, "the provider takes it");
        check(Diag.get(Diag.Counter.BATCH_ENERGY_ERRORS) == energyErrors + 1, "half the power drawn is counted");
        check(drawn[0] == 0.5 / setup.input.getAmountPerOperation() && setup.held().getLongClamped(setup.in) == 0L,
                "and nothing else changes");
    }

    private static void exactPowerIsPerSlot() {
        AEKey a = key("power_a");
        AEKey b = key("power_b");
        IPatternDetails details = new BigWorld.Pattern("power", new GenericStack[] {new GenericStack(key("p"), 1)},
                new BigWorld.Input[] {
                    new BigWorld.Input(new GenericStack[] {new GenericStack(a, 3), new GenericStack(b, 1)}, 2, null,
                            false),
                    new BigWorld.Input(new GenericStack[] {new GenericStack(b, 5)}, 1, null, false)});
        check(SlowLaneProbe.exactPower(details) == 6.0 / a.getAmountPerOperation() + 5.0 / b.getAmountPerOperation(),
                "each slot's first choice times its multiplier, over its amount per operation, in slot order");
    }

    private static void throwingCommitIsBookedOnlyByItsReceipt(ThrowingBatchTarget target) {
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> null);
        IPatternDetails pattern = pattern("spi_throw", key("spi_throw_out"), key("spi_throw_in"));
        target.answer(AcoBatchReceipt.State.READY);
        check(SpiProbe.push(provider, pattern, 8L) && target.acks() == 1,
                "a commit that threw but whose receipt shows it committed is booked and acknowledged");
        for (AcoBatchReceipt.State state : new AcoBatchReceipt.State[] {null, AcoBatchReceipt.State.CANCELLED}) {
            target.answer(state);
            boolean threw = false;
            try {
                SpiProbe.push(provider, pattern, 8L);
            } catch (IllegalStateException expected) {
                threw = true;
            }
            check(threw && target.acks() == 1, "with no committed receipt nothing is booked and the exception goes on");
        }
    }

    /** 7.2b: a commit whose receipt shows it committed keeps the fast lane; one that throws on gives it up. */
    private static void throwingCommitGivesUpTheFastLane(ThrowingBatchTarget target) {
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> null);
        AEKey input = key("spi_lane_in");
        IPatternDetails pattern = pattern("spi_lane", key("spi_lane_out"), input);
        FastLaneProbe lane = FastLaneProbe.of(new Setup("spi_lane_job", 1L).job);
        target.answer(AcoBatchReceipt.State.READY);
        check(lane.spiPush(provider, pattern, 8L) && !lane.demoted(), "a commit its receipt shows committed keeps the lane");
        int in = KeyIndex.GLOBAL.lookup(input);
        check(in >= 0 && lane.held(in) == 0L, "committed inputs stay out of the inventory");
        target.answer(null);
        boolean threw = false;
        try {
            lane.spiPush(provider, pattern, 8L);
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw && lane.demoted(), "a commit that throws on, its state unknown, gives up the fast lane");
        check(lane.held(in) == 8L, "nothing was handed over: the inputs taken out for it come back");
    }

    /**
     * Review fix: a committed batch is never handed back. An acknowledgement that throws after the commit leaves
     * it booked with its inputs out; a commit that throws with an unreadable receipt may have committed, so its
     * inputs stay out as stranded and the lane is given up, the exception going on.
     */
    private static void committedBatchIsNeverGivenBack(ThrowingBatchTarget target) {
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> null);
        AEKey input = key("spi_ack_in");
        IPatternDetails pattern = pattern("spi_ack", key("spi_ack_out"), input);
        FastLaneProbe lane = FastLaneProbe.of(new Setup("spi_ack_job", 1L).job);
        int in = KeyIndex.GLOBAL.idOf(input);
        target.behave(true, true, false);
        int acks = target.acks();
        check(lane.spiPush(provider, pattern, 8L) && target.acks() == acks + 1 && !lane.demoted(),
                "an acknowledgement that throws after the commit: booked, the lane kept");
        check(lane.held(in) == 0L, "the committed batch's inputs stay out: nothing handed back twice");
        target.behave(false, false, true);
        long stranded = Diag.get(Diag.Counter.BATCH_STRANDED);
        boolean threw = false;
        try {
            lane.spiPush(provider, pattern, 8L);
        } catch (RuntimeException expected) {
            threw = expected.getCause() instanceof IllegalStateException
                    && expected.getCause().getSuppressed().length == 1;
        }
        check(threw && lane.demoted(), "an unreadable receipt: the exception goes on, the lane is given up");
        check(lane.held(in) == 0L && Diag.get(Diag.Counter.BATCH_STRANDED) == stranded + 1,
                "the batch may have committed: its inputs stay out as stranded, never handed back");
        target.behave(false, false, false);
    }

    private static IEnergyService energy(double[] drawn, double paid) {
        return BigWorld.proxy(IEnergyService.class, (m, a) -> {
            double amount = (Double) a[0];
            if (a[1] == Actionable.MODULATE) {
                drawn[0] += amount * paid;
                return amount * paid;
            }
            return amount;
        });
    }

    private static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    private static IPatternDetails pattern(String name, AEKey out, AEKey in) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(out, 1)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(in, 1)}, 1, null, false)});
    }

    /** A job of {@code copies} copies of one input to one output, its inventory holding every input. */
    private static final class Setup {
        private final int in;
        private final int out;
        private final int patternId;
        private final FlatPattern flat;
        private final UnifiedJob job;
        private final AEKey input;

        Setup(String name, long copies) {
            input = key(name + "_in");
            AEKey output = key(name + "_out");
            in = KeyIndex.GLOBAL.idOf(input);
            out = KeyIndex.GLOBAL.idOf(output);
            patternId = PatternIds.id(pattern(name, output, input));
            flat = PatternIds.flat(patternId);
            job = new UnifiedJob(UUID.randomUUID(), 1, new UnifiedPlanBuilder(out, BigInteger.valueOf(copies))
                    .addTask(patternId, BigInteger.valueOf(copies)).build(BigInteger.ONE, false), 0L);
            held().addLong(in, copies);
        }

        BigCountTable held() {
            return job.cpuInventory();
        }

        JobSink sink(ICraftingProvider provider, IEnergyService energy) {
            IGrid grid = BigWorld.proxy(IGrid.class, (m, a) -> switch (m.getName()) {
                case "getEnergyService" -> energy;
                case "getCraftingService", "getStorageService" -> null;
                default -> throw new AssertionError(m.getName());
            });
            return SlowLaneProbe.sink(job, grid, List.of(provider), new WaitingBitMask());
        }
    }
}
