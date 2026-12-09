package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.SpiProbe;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoOutputLedger;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlanView;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoV5Registry;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
        batchesAreAllOrNothing();
        policySplitsDemand();
        ledgerDrainsExactly();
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
        BigPlan plan = calc.run(demand, false, 400_000);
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
}
