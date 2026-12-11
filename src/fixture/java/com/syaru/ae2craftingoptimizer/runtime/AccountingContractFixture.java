package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.JobSink;
import com.syaru.ae2craftingoptimizer.unified.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.SpiProbe;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchAccountingMode;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchPreparation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchRequest;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One booking contract for every push (3.0.1, 7.2): what a provider took is booked even when it throws
 * (inputs leave the job's inventory, energy is drawn, outputs are awaited, and the executor takes them
 * off the task); a draw the network does not pay in full and an inventory short of a booked input are
 * counted and change nothing else; a pattern with exact inputs that v2 does not flatten draws AE2's
 * per-slot power; a contract 3 commit that throws is booked only when its receipt shows it committed.
 */
public final class AccountingContractFixture {
    private AccountingContractFixture() {
    }

    public static void main(String[] args) {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true: the fixture reads the diagnostic counters");
        throwingProviderKeepsWhatItTook();
        shortfallsAreCounted();
        exactPowerIsPerSlot();
        throwingCommitIsBookedOnlyByItsReceipt();
        System.out.println("Accounting contract fixture passed (a throwing push books what was taken, "
                + "short energy and stock counted, per-slot power, receipts after a throwing commit)");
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
        check(setup.held().getLongClamped(setup.in) == 8L, "and they left the job's inventory");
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
        check(sink.pushSlowBatch(binding, setup.flat, 1L) == 1L, "the provider takes it");
        check(Diag.get(Diag.Counter.BATCH_ENERGY_ERRORS) == energyErrors + 1, "half the power drawn is counted");
        check(Diag.get(Diag.Counter.BATCH_STOCK_ERRORS) == stockErrors + 1, "an input short is counted");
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

    private static void throwingCommitIsBookedOnlyByItsReceipt() {
        ThrowingTarget target = new ThrowingTarget();
        AcoV5.registerBatchTarget(target);
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> null);
        IPatternDetails pattern = pattern("spi_throw", key("spi_throw_out"), key("spi_throw_in"));
        target.receipt = AcoBatchReceipt.State.READY;
        check(SpiProbe.push(provider, pattern, 8L) && target.acks == 1,
                "a commit that threw but whose receipt shows it committed is booked and acknowledged");
        for (AcoBatchReceipt.State state : new AcoBatchReceipt.State[] {null, AcoBatchReceipt.State.CANCELLED}) {
            target.receipt = state;
            boolean threw = false;
            try {
                SpiProbe.push(provider, pattern, 8L);
            } catch (IllegalStateException expected) {
                threw = true;
            }
            check(threw && target.acks == 1, "with no committed receipt nothing is booked and the exception goes on");
        }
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
            in = KeyIndex.GLOBAL.id(input);
            out = KeyIndex.GLOBAL.id(output);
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

    /** A contract 3 target whose commit throws; its receipt answers {@code receipt}, or nothing when null. */
    private static final class ThrowingTarget implements AcoBatchTargetSpi {
        private AcoBatchReceipt.State receipt;
        private int acks;

        @Override
        public String id() {
            return "throwing";
        }

        @Override
        public int priority() {
            return 100;
        }

        @Override
        public AcoBatchAccountingMode accountingMode() {
            return AcoBatchAccountingMode.PER_LOGICAL_EXECUTION;
        }

        @Override
        public boolean supports(Object provider, Object pattern, Object target) {
            return provider != null && pattern != null;
        }

        @Override
        public BigInteger limitExecutions(AcoBatchRequest request) {
            return request.offeredExecutions();
        }

        @Override
        public Optional<AcoBatchPreparation> prepare(AcoBatchRequest request) {
            return Optional.of(new AcoBatchPreparation(request.transactionId(), request.offeredExecutions(),
                    "digest", Map.of(), Map.of(), null));
        }

        @Override
        public AcoBatchReceipt commit(AcoBatchRequest request, AcoBatchPreparation preparation) {
            throw new IllegalStateException("commit failed");
        }

        @Override
        public Optional<AcoBatchReceipt> queryReceipt(Object target, UUID transactionId, String payloadDigest) {
            return receipt == null ? Optional.empty()
                    : Optional.of(new AcoBatchReceipt(transactionId, payloadDigest, receipt, Map.of(), null));
        }

        @Override
        public boolean acknowledgeReceipt(Object target, UUID transactionId, String payloadDigest) {
            acks++;
            return true;
        }
    }
}
