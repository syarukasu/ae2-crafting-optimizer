package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.plan.NormalOrders;
import com.syaru.ae2craftingoptimizer.unified.plan.VmPlans;
import java.math.BigInteger;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;

/**
 * Orders whose recipes wear tools out ({@link ToolPlanFixture}'s networks), planned by ACO and run by its engine on AE2's CPU:
 * the tools the plan took, given back worn after each craft, are enough for every one of them.
 */
public final class LiveTools {
    private static final int SEEDS = 4_000;
    private static final int MOST_TICKS = 4_000;
    private final LiveWorld world = new LiveWorld();
    private final ToolPlanFixture net;

    private LiveTools(ToolPlanFixture net) throws Exception {
        this.net = net;
        net.stock().forEach(entry -> world.stock.put(entry.getKey(), entry.getLongValue()));
        List<IPatternDetails> patterns = net.patterns();
        world.provide(BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> patterns;
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy" -> false;
            case "pushPattern" -> craft((IPatternDetails) a[0], (KeyCounter[]) a[1]);
            default -> throw new AssertionError(m.getName());
        }));
        world.service.onServerEndTick();
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        int ran = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            Random random = new Random(seed);
            ToolPlanFixture net = ToolPlanFixture.empty();
            String text = net.fill(random, true);
            ran += new LiveTools(net).order(1 + random.nextInt(40), random.nextInt(4), "seed " + seed + ": " + text) ? 1 : 0;
        }
        check(ran > SEEDS / 8, "orders enough: " + ran);
        ToolPlanFixture saws = ToolPlanFixture.empty();
        saws.tools("saw", 250);
        saws.recipe("1log saw*1>top");
        saws.stock().add(saws.key("log"), 100_000);
        saws.stock().add(saws.tool("saw", 0), 100);
        saws.stock().add(saws.tool("saw", 249), 40);
        check(new LiveTools(saws).order(25_040, 64, "140 saws to their last use"), "planned");
        System.out.println("LIVE tools: " + ran + " of " + SEEDS + " random orders made and run to their end");
    }

    /** A machine that gives back what it made and the tools it wore a tick later. */
    private boolean craft(IPatternDetails pattern, KeyCounter[] inputs) {
        for (int slot = 0; slot < inputs.length; slot++) {
            for (var entry : inputs[slot]) {
                AEKey left = entry.getLongValue() > 0 ? pattern.getInputs()[slot].getRemainingKey(entry.getKey()) : null;
                if (left != null) {
                    world.machine.add(new GenericStack(left, entry.getLongValue()));
                }
            }
        }
        return world.take(pattern, true);
    }

    /** Whether {@code amount} of the top are planned; they are made then. */
    private boolean order(long amount, int coprocessors, String what) throws Exception {
        AEKey top = net.key("top");
        BigPlan plan = new BigCalculation(world.service, world.level, BigStock.of(net.stock()), top)
                .run(BigInteger.valueOf(amount), false);
        if (!plan.known() || plan.is(BigPlan.SIMULATION)) {
            return false;
        }
        CraftingCPUCluster cpu = world.cpu(coprocessors);
        ICraftingSimulationRequester requester = BigWorld.proxy(ICraftingSimulationRequester.class,
                (m, a) -> "getGridNode".equals(m.getName()) ? world.node(this, null) : world.player);
        ICraftingPlan order = VmPlans.build(new NormalOrders.Request(world.grid, world.level, requester,
                new GenericStack(top, amount)), CalculationStrategy.REPORT_MISSING_ITEMS, plan);
        check(world.submit(order, null, cpu).successful(), what + " x" + amount + ": submitted");
        check(world.run(MOST_TICKS), what + " x" + amount + " stands still with " + world.stock + ", left "
                + plan.items().crafts() + " slots " + plan.items().used().entries());
        check(world.stock(top) == amount, what + ": made " + world.stock(top) + " of " + amount);
        return true;
    }
}