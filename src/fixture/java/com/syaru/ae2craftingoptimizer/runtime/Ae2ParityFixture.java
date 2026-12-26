package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.CpuSelectionMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.front.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallReason;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Where ACO has to do as AE2 does. The crafting storage of a plan: on random networks every plan that crafts and takes
 * what AE2's own {@code CraftingCalculation} does has AE2's byte count, wherever no pattern gives back what it takes
 * (with several patterns to try one after another and containers that go round between them, nearly always). An order
 * short of its amount with nothing left to do is not done: it stays until it is cancelled. An order on automatic leaves
 * alone a CPU set to take the other kind of orders.
 */
public final class Ae2ParityFixture {
    private static final int SEEDS = 9_000;

    private Ae2ParityFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        bytesEqualAe2();
        shortOrderStays();
        cpuSetToOthers();
        System.out.println("AE2 parity fixture passed");
    }

    private static void bytesEqualAe2() throws ReflectiveOperationException {
        int[] same = new int[2];
        int[] compared = new int[2];
        for (int seed = 1; seed <= SEEDS; seed++) {
            Random random = new Random(seed);
            BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
            AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
            long amount = 1 + random.nextInt(random.nextBoolean() ? 9 : 120);
            BigPlan ours = new BigCalculation(network.world().service, null, BigStock.of(network.world().stock), what)
                    .run(BigInteger.valueOf(amount), false);
            ICraftingPlan ae2 = network.world().ae2(what, amount, false);
            if (ae2.simulation() || ours.is(BigPlan.SIMULATION) || !samePlan(ae2, ours)) {
                continue;
            }
            int kind = givesBack(network.world()) ? 1 : 0;
            compared[kind]++;
            same[kind] += ae2.bytes() == ours.ae2Bytes() ? 1 : 0;
            check(kind == 1 || ae2.bytes() == ours.ae2Bytes(), "seed " + seed + ": " + ours.ae2Bytes() + " bytes, AE2's "
                    + ae2.bytes());
        }
        check(compared[0] > 200 && compared[1] > 1_500 && same[1] * 100L >= compared[1] * 97L,
                "the random orders cover the count: " + compared[0] + ", " + same[1] + " of " + compared[1]);
        System.out.println("  bytes: " + same[0] + " of " + compared[0] + " plans count as AE2 counts, " + same[1] + " of "
                + compared[1] + " where patterns give back what they take");
    }

    private static boolean samePlan(ICraftingPlan ae2, BigPlan ours) {
        Map<IPatternDetails, BigInteger> crafts = new HashMap<>();
        ae2.patternTimes().forEach((pattern, times) -> crafts.put(pattern, BigInteger.valueOf(times)));
        Map<AEKey, BigInteger> used = new HashMap<>();
        ours.items().used().entries().forEach(entry -> used.put(entry.getKey(), entry.getValue()));
        return crafts.equals(new HashMap<>(ours.items().crafts())) && used.equals(amounts(ae2.usedItems()));
    }

    private static Map<AEKey, BigInteger> amounts(KeyCounter counter) {
        Map<AEKey, BigInteger> amounts = new HashMap<>();
        for (Object2LongMap.Entry<AEKey> entry : counter) {
            if (entry.getLongValue() != 0) {
                amounts.put(entry.getKey(), BigInteger.valueOf(entry.getLongValue()));
            }
        }
        return amounts;
    }

    /** Whether a pattern of {@code world} leaves a container or makes what it takes. */
    private static boolean givesBack(BigWorld world) {
        for (List<IPatternDetails> patterns : world.patterns.values()) {
            for (IPatternDetails pattern : patterns) {
                for (IPatternDetails.IInput input : pattern.getInputs()) {
                    if (((BigWorld.Input) input).remaining() != null || makes(pattern, input)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean makes(IPatternDetails pattern, IPatternDetails.IInput input) {
        for (GenericStack output : pattern.getOutputs()) {
            if (output.what() == input.getPossibleInputs()[0].what()) {
                return true;
            }
        }
        return false;
    }

    /** An order of 10 whose plan crafts 5, as one reloaded without the pattern of the rest. */
    private static void shortOrderStays() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        world.plan(world.top, 5);
        UnifiedPlanBuilder builder = new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(world.top), BigInteger.TEN);
        world.lastPlan.items().used().entries().forEach(entry -> builder.addExtracted(
                KeyIndex.GLOBAL.idOf(entry.getKey()), entry.getValue()));
        world.lastPlan.items().crafts().forEach((pattern, times) -> builder.addTask(PatternIds.id(pattern), times));
        check(UnifiedSubmit.submit(world.grid, builder.build(BigInteger.TEN, false), -1, 0).isAccepted(), "submitted");
        for (int tick = 1; tick <= 200; tick++) {
            world.deliver();
            FixtureTicks.serverTick(tick);
        }
        check(world.slot.busy() && world.stock(world.top).intValue() == 5
                && world.slot.job().meta().remainingTarget().intValue() == 5, "5 of 10 made, the order stays");
        var held = AcoV5.api().diagnoseGrid(world.grid);
        check(held.size() == 1 && held.get(0).reason() == AcoStallReason.UNKNOWN
                && held.get(0).remaining().intValue() == 5, "what holds it up is said: " + held);
        check(UnifiedJobs.cancel(world.cpu) && !world.slot.busy(), "a cancel ends it");
        System.out.println("  an order short of its amount stays until it is cancelled");
    }

    private static void cpuSetToOthers() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        world.mode = CpuSelectionMode.PLAYER_ONLY;
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 1), -1, 0).status()
                == AcoSubmitResult.Status.NO_AVAILABLE_CPU, "a CPU for players takes no order of a machine by itself");
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 1), world.slot.slotId(), 0).isAccepted(),
                "chosen by hand it does");
        System.out.println("  a CPU set to players' orders is left alone on automatic");
    }
}