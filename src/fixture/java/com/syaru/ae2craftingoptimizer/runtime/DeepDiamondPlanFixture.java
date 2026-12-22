package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.NormalOrders;
import com.syaru.ae2craftingoptimizer.unified.VmPlans;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 3.0.3 (the server freeze of a real pack): a diamond DAG so deep that AE2's tree has more than 2^63 paths (8 bytes per
 * tree node beyond a long) while every amount of the plan and its exact bytes fit a long. X(i) is made of A(i) and
 * B(i), each made of one X(i + 1), and X(i) beyond the top makes 2 per craft, so every level crafts 2 whatever the
 * depth. The DAG VM must plan it whole and long-safe (it fell back to the tree planner, then to AE2's paced calculation,
 * because the tree's path count overflowed a long), the plan built as AE2's must carry every field of the VM's plan,
 * and making AE2's calculation it is built on must ask the crafting service about the output key alone (O(1) in the
 * depth: AE2's tree nodes make their children only when requested). The same DAG at depth 14 equals AE2's own run.
 */
public final class DeepDiamondPlanFixture {
    private static final int DEPTH = 64;
    private static final int SMALL = 14;
    private static final long BUDGET = 400_000;
    private static final long ORDER = 2;

    private DeepDiamondPlanFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        smallEqualsAe2();
        deepPlansWholeOnTheVm(true);
        deepPlansWholeOnTheVm(false);
        System.out.println("Deep diamond plan fixture passed");
    }

    /** At depth 14 AE2 walks its 2^14 paths: the VM's plan built as AE2's equals AE2's run field by field. */
    private static void smallEqualsAe2() throws ReflectiveOperationException {
        Diamond diamond = diamond(SMALL, true);
        BigPlan vm = vm(diamond.world(), diamond.top(), false);
        check(vm.is(BigPlan.LONG_SAFE) && !vm.is(BigPlan.SIMULATION), "depth 14 plans long-safe on the VM");
        appeng.api.networking.crafting.ICraftingPlan ae2 = diamond.world().ae2(diamond.top(), ORDER, false);
        CraftingPlan ours = diamond.world().built(diamond.top(), ORDER, false, vm);
        check(ae2.finalOutput().equals(ours.finalOutput()) && ae2.simulation() == ours.simulation()
                && ae2.multiplePaths() == ours.multiplePaths(), "depth 14: output and flags equal AE2's");
        check(map(ae2.usedItems()).equals(map(ours.usedItems())) && map(ae2.emittedItems()).equals(
                map(ours.emittedItems())) && map(ae2.missingItems()).equals(map(ours.missingItems())),
                "depth 14: used, emitted and missing equal AE2's");
        check(new HashMap<IPatternDetails, Long>(ae2.patternTimes()).equals(new HashMap<>(ours.patternTimes())),
                "depth 14: crafts equal AE2's");
        System.out.println("  depth 14: the VM's plan built as AE2's equals AE2's run");
    }

    /**
     * Depth 64 (2^64 paths to the leaves): planned whole on the VM, long-safe, every craft 2; with {@code stocked}
     * the leaves are in stock (a plan that succeeds), else missing (a simulation); built as AE2's in O(1) service asks.
     */
    private static void deepPlansWholeOnTheVm(boolean stocked) {
        Diamond diamond = diamond(DEPTH, stocked);
        long[] plans = new long[1];
        BigPlan[] planned = new BigPlan[1];
        long started = System.nanoTime();
        plans[0] = VmCaseSupport.wholePlans(() -> planned[0] = vm(diamond.world(), diamond.top(), !stocked));
        long millis = (System.nanoTime() - started) / 1_000_000;
        BigPlan vm = planned[0];
        String label = stocked ? "depth 64 in stock" : "depth 64 missing";
        check(plans[0] == 1 && vm.known() && vm.is(BigPlan.LONG_SAFE), label + ": planned whole and long-safe on the VM, "
                + plans[0] + " " + vm.flags());
        check(vm.is(BigPlan.SIMULATION) != stocked && vm.amount().longValueExact() == ORDER, label + ": amount and kind");
        for (BigInteger crafts : vm.items().crafts().values()) {
            check(crafts.longValueExact() == ORDER, label + ": every level crafts 2, not " + crafts);
        }
        check(vm.items().crafts().size() == 3 * DEPTH, label + ": every pattern crafts");
        BigCounter leaves = stocked ? vm.items().used() : vm.items().missing();
        check(leaves.get(diamond.leaf()).longValueExact() == 2 * ORDER, label + ": the leaves give 4");
        BigPlan tree = new BigCalculation(diamond.world().service, null, BigStock.of(diamond.world().stock),
                diamond.top()).engines(0).run(BigInteger.valueOf(ORDER), !stocked, BUDGET);
        check(tree.known() && tree.flags() == vm.flags() && sameItems(tree.items(), vm.items()), label
                + ": every amount and flag equal the tree planner's (AE2's algorithm step for step), " + tree.flags());
        AtomicInteger asks = new AtomicInteger();
        CraftingPlan built = VmPlans.build(request(diamond, asks), stocked ? CalculationStrategy.REPORT_MISSING_ITEMS
                : CalculationStrategy.CRAFT_LESS, vm);
        check(asks.get() <= 3, label + ": AE2's calculation is made asking the crafting service " + asks.get()
                + " times (the output key alone)");
        sameAsVm(built, vm, label);
        System.out.println("  " + label + ": whole long-safe VM plan in " + millis + " ms, built as AE2's with "
                + asks.get() + " service asks");
    }

    /** The plan built as AE2's carries every field of the VM's plan. */
    private static void sameAsVm(CraftingPlan built, BigPlan vm, String label) {
        check(built.finalOutput().what().equals(vm.what()) && built.finalOutput().amount() == ORDER, label + ": output");
        check(built.bytes() == vm.ae2Bytes() && vm.bytes().equals(BigInteger.valueOf(vm.ae2Bytes())),
                label + ": bytes are the VM's " + vm.bytes() + " / " + built.bytes());
        check(built.simulation() == vm.is(BigPlan.SIMULATION), label + ": simulation");
        check(built.multiplePaths() == vm.is(BigPlan.MULTIPLE_PATHS), label + ": multiple paths");
        check(map(built.usedItems()).equals(longs(vm.items().used())), label + ": used");
        check(map(built.emittedItems()).equals(longs(vm.items().emitted())), label + ": emitted");
        check(map(built.missingItems()).equals(longs(vm.items().missing())), label + ": missing");
        Map<IPatternDetails, Long> crafts = new HashMap<>();
        vm.items().crafts().forEach((pattern, amount) -> crafts.put(pattern, amount.longValueExact()));
        check(new HashMap<IPatternDetails, Long>(built.patternTimes()).equals(crafts), label + ": crafts");
    }

    private static boolean sameItems(BigPlan.Items tree, BigPlan.Items vm) {
        return longs(tree.used()).equals(longs(vm.used())) && longs(tree.emitted()).equals(longs(vm.emitted()))
                && longs(tree.missing()).equals(longs(vm.missing())) && new HashMap<>(tree.crafts()).equals(
                new HashMap<>(vm.crafts()));
    }

    private static BigPlan vm(BigWorld world, AEKey what, boolean craftLess) {
        return new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                .run(BigInteger.valueOf(ORDER), craftLess, BUDGET);
    }

    /** The order as {@code beginCraftingCalculation} is asked it, its crafting service counting every question. */
    private static NormalOrders.Request request(Diamond diamond, AtomicInteger asks) {
        ICraftingService service = BigWorld.proxy(ICraftingService.class, (m, a) -> {
            asks.incrementAndGet();
            try {
                return m.invoke(diamond.world().service, a);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        IStorageService storage = BigWorld.proxy(IStorageService.class, (m, a) -> {
            throw new AssertionError("a VM plan's calculation reads no storage");
        });
        IGrid[] grid = new IGrid[1];
        IGridNode node = BigWorld.proxy(IGridNode.class, (m, a) -> grid[0]);
        grid[0] = BigWorld.proxy(IGrid.class, (m, a) -> "getStorageService".equals(m.getName()) ? storage : service);
        ICraftingSimulationRequester requester = BigWorld.proxy(ICraftingSimulationRequester.class,
                (m, a) -> "getGridNode".equals(m.getName()) ? node : null);
        return new NormalOrders.Request(grid[0], null, requester, new GenericStack(diamond.top(), ORDER));
    }

    private record Diamond(BigWorld world, AEKey top, AEKey leaf) {
    }

    /** X(0) made of A(0) and B(0), each of one X(1), and so on; X(i), i >= 1, makes 2 per craft. */
    private static Diamond diamond(int depth, boolean stocked) {
        BigWorld world = new BigWorld();
        AEKey[] levels = new AEKey[depth + 1];
        for (int i = 0; i <= depth; i++) {
            levels[i] = new BigWorld.Key("dx" + i, BigWorld.ITEMS, null, i, 0);
        }
        for (int i = 0; i < depth; i++) {
            AEKey left = new BigWorld.Key("da" + i, BigWorld.ITEMS, null, 1000 + i, 0);
            AEKey right = new BigWorld.Key("db" + i, BigWorld.ITEMS, null, 2000 + i, 0);
            world.add(pattern("dx" + i, levels[i], i == 0 ? 1 : 2, one(left), one(right)));
            world.add(pattern("da" + i, left, 1, one(levels[i + 1])));
            world.add(pattern("db" + i, right, 1, one(levels[i + 1])));
        }
        if (stocked) {
            world.stock.add(levels[depth], 2 * ORDER);
        }
        return new Diamond(world, levels[0], levels[depth]);
    }

    private static BigWorld.Input one(AEKey key) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, 1)}, 1, null, false);
    }

    private static BigWorld.Pattern pattern(String name, AEKey output, long amount, BigWorld.Input... inputs) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(output, amount)}, inputs);
    }

    private static Map<AEKey, Long> map(KeyCounter counter) {
        Map<AEKey, Long> amounts = new HashMap<>();
        for (Object2LongMap.Entry<AEKey> entry : counter) {
            if (entry.getLongValue() != 0) {
                amounts.put(entry.getKey(), entry.getLongValue());
            }
        }
        return amounts;
    }

    private static Map<AEKey, Long> longs(BigCounter counter) {
        Map<AEKey, Long> amounts = new HashMap<>();
        counter.entries().forEach(entry -> amounts.put(entry.getKey(), entry.getValue().longValueExact()));
        return amounts;
    }
}
