package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.SpiProbe;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBlockTarget;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallDiagnostic;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallReason;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchAccountingMode;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchPreparation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchRequest;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoOutputLedger;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlanView;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoV5Registry;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The v5 contracts on ACO's side: the registry orders adapters by priority and replaces them by id,
 * capacity providers answer in order, the fast lane hands an adapter whole batches all or nothing and
 * acknowledges what it committed, a planner policy splits a controlled output between its patterns
 * exactly, plans are inspected with exact bytes and crafts, and the output ledger drains exactly.
 */
public final class AcoV5ContractFixture {
    private static final BigInteger HUGE = BigInteger.TWO.pow(80);

    private AcoV5ContractFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        registryOrdersByPriority();
        capacityProvidersAnswerInOrder();
        spiInvalidatesWhenAdapterStopsSupporting();
        batchesAreAllOrNothing();
        policySplitsDemand();
        ledgerDrainsExactly();
        diagnosesByDefaultNothing();
        System.out.println("v5 contract fixture passed");
    }

    private static void registryOrdersByPriority() {
        AcoV5Registry registry = new AcoV5Registry();
        registry.registerBatchTarget(new FakeBatchTarget("low", 1, 1));
        registry.registerBatchTarget(new FakeBatchTarget("high", 5, 1));
        check("high".equals(registry.findBatchTarget("p", "x", null).orElseThrow().id()), "the higher priority wins");
        registry.registerBatchTarget(new FakeBatchTarget("high", 0, 1));
        check(registry.batchTargets().size() == 2, "an adapter is replaced by its id");
        check("low".equals(registry.findBatchTarget("p", "x", null).orElseThrow().id()), "a replaced adapter re-sorts");
        check(registry.findBatchTarget("p", null, null).isEmpty(), "an unsupported pattern finds no adapter");
        System.out.println("  registry: priority order, replacement by id");
    }

    private static void capacityProvidersAnswerInOrder() {
        AcoV5Registry registry = new AcoV5Registry();
        registry.registerCapacityProvider(cpu -> null);
        registry.registerCapacityProvider(cpu -> BigInteger.valueOf(-1));
        registry.registerCapacityProvider(cpu -> HUGE);
        check(HUGE.equals(registry.resolvePhysicalCapacity("cpu").orElseThrow()), "the first valid capacity answers");
        check(registry.resolvePhysicalCapacity(null).isEmpty(), "no cpu has no capacity");
        System.out.println("  capacity: null and negative answers skipped, exact beyond a long");
    }

    private static void spiInvalidatesWhenAdapterStopsSupporting() {
        AEKey in = key("spi_toggle_in");
        AEKey out = key("spi_toggle_out");
        BigWorld.Pattern details = pattern("spi_toggle", out, in);
        int patternId = PatternIds.id(details);
        FlatPattern flat = PatternIds.flat(patternId);
        boolean[] busy = {false};
        int[] slowPushes = {0};
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (method, args) -> switch (method.getName()) {
            case "isBusy" -> busy[0];
            case "pushPattern" -> {
                slowPushes[0]++;
                yield true;
            }
            default -> throw new AssertionError(method.getName());
        });
        ToggleBatchTarget adapter = new ToggleBatchTarget(provider, details, 8L);
        AcoV5.registerBatchTarget(adapter);
        UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 1,
                new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(out), BigInteger.TEN)
                        .addTask(patternId, BigInteger.TEN).build(BigInteger.ONE, false), 0L);
        job.cpuInventory().addLong(KeyIndex.GLOBAL.idOf(in), 10L);
        IEnergyService energy = BigWorld.proxy(IEnergyService.class, (method, args) -> args[0]);
        IGrid grid = BigWorld.proxy(IGrid.class, (method, args) -> switch (method.getName()) {
            case "getEnergyService" -> energy;
            case "getCraftingService", "getStorageService" -> null;
            default -> throw new AssertionError(method.getName());
        });
        JobSink sink = SlowLaneProbe.sink(job, grid, List.of(provider), new WaitingBitMask());
        List<ProviderBinding> first = sink.providersFor(patternId);
        check(first.size() == 1 && first.get(0).fastBatchCapable(), "SPI adapter claims the provider");
        check(sink.queryFastCapacity(first.get(0), flat, 16L) == 8L, "SPI limit answers while supported");
        busy[0] = true;
        check(sink.queryFastCapacity(first.get(0), flat, 16L) == 0L, "busy provider returns 0");
        check(sink.providersFor(patternId) == first, "a busy provider never invalidates its cached SPI binding");
        busy[0] = false;
        adapter.accept = BigInteger.ZERO;
        check(sink.queryFastCapacity(first.get(0), flat, 16L) == 0L, "full target returns 0");
        check(sink.providersFor(patternId) == first, "a full but still supported SPI target keeps its cache");
        adapter.supported = false;
        check(sink.queryFastCapacity(first.get(0), flat, 16L) == 0L, "unsupported SPI target returns 0");
        List<ProviderBinding> rebuilt = sink.providersFor(patternId);
        check(rebuilt != first && rebuilt.size() == 1 && !rebuilt.get(0).fastBatchCapable(),
                "stopping support invalidates the cache so the provider falls back to the slow lane");
        check(sink.pushSlowSingle(rebuilt.get(0), flat) && slowPushes[0] == 1,
                "the provider keeps pushing via pushPattern after SPI fallback");
        System.out.println("  spi fallback: busy/full kept cached, config change invalidates to slow pushPattern");
    }

    private static void batchesAreAllOrNothing() {
        FakeBatchTarget target = new FakeBatchTarget("fake", 10, 64);
        AcoV5.registerBatchTarget(target);
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (method, args) -> null);
        BigWorld.Pattern pattern = pattern("spi", key("spi_out"), key("spi_in"));
        check(SpiProbe.eligible(provider, pattern), "an adapter's provider takes whole batches");
        check(SpiProbe.limit(provider, pattern, 1000) == 64, "the limit is the adapter's");
        check(SpiProbe.limit(provider, pattern, 10) == 10, "the limit never exceeds the offer");
        check(SpiProbe.push(provider, pattern, 64), "a fully prepared batch is committed");
        check(target.commits() == 1 && target.acks() == 1, "a committed batch is acknowledged once");
        check(!SpiProbe.push(provider, pattern, 65), "a partly prepared batch is refused");
        check(target.commits() == 1, "a refused batch is never committed");
        target.answer(64, AcoBatchReceipt.State.QUARANTINED);
        check(!SpiProbe.push(provider, pattern, 8), "a quarantined receipt books nothing");
        check(target.commits() == 2 && target.acks() == 1, "a quarantined receipt is not acknowledged");
        target.answer(0, AcoBatchReceipt.State.RUNNING);
        check(SpiProbe.limit(provider, pattern, 8) == 0 && !SpiProbe.push(provider, pattern, 8), "a full target");
        System.out.println("  batches: limit, all-or-nothing push, acknowledgement");
    }

    private static void policySplitsDemand() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey leafA = key("leafA");
        AEKey leafB = key("leafB");
        BigWorld.Pattern first = pattern("viaA", top, leafA);
        BigWorld.Pattern second = pattern("viaB", top, leafB);
        world.add(first);
        world.add(second);
        BigCalculation calc = new BigCalculation(world.service, null, BigStock.of(world.stock), top);
        calc.attachPolicySessions(List.of(new Split(top, first, second)));
        BigInteger demand = HUGE.add(BigInteger.TEN);
        BigPlan plan = calc.run(demand, false);
        Map<?, BigInteger> crafts = plan.items().crafts();
        check(BigInteger.valueOf(3).equals(crafts.get(first)), "the policy's first share is crafted exactly");
        check(demand.subtract(BigInteger.valueOf(3)).equals(crafts.get(second)), "the rest goes to the second");
        AcoPlanView<?> view = AcoV5.inspectPlan(plan).orElseThrow();
        check(view.exactBytes().equals(plan.bytes()) && view.patternTimes().equals(crafts), "inspected exactly");
        check(AcoV5.inspectPlan("not a plan").isEmpty(), "anything else is not a plan");
        System.out.println("  planner policy: exact split beyond a long, plan inspected");
    }

    private static void ledgerDrainsExactly() {
        AcoOutputLedger<AEKey> ledger = AcoV5.createOutputLedger();
        AEKey item = key("ledger");
        ledger.add(item, HUGE);
        check(ledger.drain(item, 5) == 5, "a drain takes at most its maximum");
        check(HUGE.subtract(BigInteger.valueOf(5)).equals(ledger.snapshot().get(item)), "the rest stays exact");
        ledger.clear();
        check(ledger.isEmpty() && ledger.drain(item, 1) == 0, "a cleared ledger drains nothing");
        System.out.println("  output ledger: exact amounts, bounded drains");
    }

    private static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    private static BigWorld.Pattern pattern(String name, AEKey output, AEKey input) {
        BigWorld.Input in = new BigWorld.Input(new GenericStack[] {new GenericStack(input, 1)}, 1, null, false);
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(output, 1)}, new BigWorld.Input[] {in});
    }

    /** Scoped contract 3 adapter whose support and limit can be toggled during a job. */
    private static final class ToggleBatchTarget implements AcoBatchTargetSpi {
        private final Object owner;
        private final Object pattern;
        private boolean supported = true;
        private BigInteger accept;

        ToggleBatchTarget(Object owner, Object pattern, long accept) {
            this.owner = owner;
            this.pattern = pattern;
            this.accept = BigInteger.valueOf(accept);
        }

        @Override
        public String id() {
            return "fixture:toggle_spi";
        }

        @Override
        public int priority() {
            return 20;
        }

        @Override
        public AcoBatchAccountingMode accountingMode() {
            return AcoBatchAccountingMode.PER_LOGICAL_EXECUTION;
        }

        @Override
        public boolean supports(Object provider, Object candidate, Object target) {
            return supported && provider == owner && candidate == pattern;
        }

        @Override
        public BigInteger limitExecutions(AcoBatchRequest request) {
            return supported ? accept : BigInteger.ZERO;
        }

        @Override
        public Optional<AcoBatchPreparation> prepare(AcoBatchRequest request) {
            return Optional.empty();
        }

        @Override
        public AcoBatchReceipt commit(AcoBatchRequest request, AcoBatchPreparation preparation) {
            return new AcoBatchReceipt(preparation.transactionId(), preparation.payloadDigest(),
                    AcoBatchReceipt.State.CANCELLED, Map.of(), "");
        }
    }

    /** Controls {@code what}: 3 from the first pattern, the rest from the second. */
    private record Split(AEKey what, Object first, Object second) implements AcoPlannerSession {
        @Override
        public boolean blocksAggregate(Object pattern) {
            return false;
        }

        @Override
        public boolean isControlledOutput(Object outputKey) {
            return what.equals(outputKey);
        }

        @Override
        public Optional<AcoDistributionPlan> distributeDemand(Object outputKey, BigInteger demand,
                List<Object> candidatePatterns, StockReader availableStockReader) {
            BigInteger three = BigInteger.valueOf(3).min(demand);
            return Optional.of(new AcoDistributionPlan(Map.of(first, three, second, demand.subtract(three)), true));
        }
    }

    /** An implementation made before the diagnostics were added keeps working, and an entry keeps what it was given. */
    private static void diagnosesByDefaultNothing() {
        AcoUnifiedApi<Object, Object> old = new AcoUnifiedApi<>() {
            @Override
            public CompletableFuture<UnifiedPlan> plan(Object grid, Object key, BigInteger amount) {
                throw new AssertionError("not asked");
            }

            @Override
            public Optional<AcoPlanView<?>> inspectPlan(Object craftingPlan) {
                return Optional.empty();
            }

            @Override
            public AcoSubmitResult submit(Object grid, UnifiedPlan plan, int targetCpuSlotId) {
                throw new AssertionError("not asked");
            }

            @Override
            public List<AcoJobSnapshot> snapshotGrid(Object grid) {
                return List.of();
            }

            @Override
            public List<AcoJobSnapshot> snapshotCpu(Object grid, int cpuSlotId) {
                return List.of();
            }

            @Override
            public boolean cancel(Object grid, UUID jobId) {
                return false;
            }

            @Override
            public AcoOutputLedger<Object> createOutputLedger() {
                throw new AssertionError("not asked");
            }
        };
        UUID id = new UUID(1L, 2L);
        check(old.diagnoseGrid("grid").isEmpty() && old.diagnoseCpu("grid", 0).isEmpty() && old.diagnoseJob("grid", id).isEmpty(),
                "an older implementation knows no stalls");
        List<AcoBlockTarget> places = new ArrayList<>(List.of(new AcoBlockTarget("minecraft:overworld", 1, 2, 3, "up", true, 1, 3,
                3)));
        AcoStallDiagnostic<String> entry = new AcoStallDiagnostic<>(id, 4, "target", "key", BigInteger.TEN.pow(1024),
                AcoStallReason.TARGET_FULL, places);
        places.clear();
        check(entry.locations().size() == 1 && entry.remaining().equals(BigInteger.TEN.pow(1024)), "the entry is its own");
    }
}
