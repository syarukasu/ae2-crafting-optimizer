package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.Providers;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.StandardSubmit;
import com.syaru.ae2craftingoptimizer.unified.SubmitProbe;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import com.google.gson.internal.UnsafeAllocator;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.Map;

/**
 * Regression of a live-server defect: the network throws while a submit draws the plan's second key, after
 * the first key's items left the network. The submit is undone whole before the exception goes on:
 * <ul>
 *   <li>the first key's items (60 leaf or 10 subB) go back to the network, or, refused or thrown back, to the
 *       return store: not one item lost, none doubled;</li>
 *   <li>no job stays in the grid's runtime, the CPU's storage reservation is released, and the CPU takes the
 *       same order again and runs it to the end.</li>
 * </ul>
 */
public final class SubmitRollbackFixture {
    private SubmitRollbackFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        backToTheNetwork();
        refusedToTheReturnStore();
        thrownBackToTheReturnStore();
        takenBeforeTheJobGoesBack();
        standardDrawThrowsMidway();
        standardDrawThrowsMidwayToTheReturnStore();
        System.out.println("Submit rollback fixture passed (a draw that throws on its second key: every drawn item "
                + "back to the network or the return store, no orphan job, no reservation left, the CPU reusable; "
                + "a standard craft's up-front draw through StandardSubmit.submit likewise)");
    }

    private static void backToTheNetwork() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Throwable thrown = failedSubmit(world);
        check("storage extract failed".equals(thrown.getMessage()) && thrown.getSuppressed().length == 0,
                "the draw's own exception goes on: " + thrown);
        check(world.stock(world.leaf).intValue() == 1000 && world.stock(world.subB).intValue() == 100,
                "every drawn item is back in the network");
        noLeak(world);
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted again");
        world.tickUntilIdle(500);
        check(world.stock(world.top).intValue() == 10 && world.stock(world.leaf).intValue() == 940,
                "the CPU runs the same order to the end");
    }

    private static void refusedToTheReturnStore() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger[] pending = pending(world);
        world.acceptPerCall = 0L;
        failedSubmit(world);
        conserved(world, pending);
        noLeak(world);
    }

    private static void thrownBackToTheReturnStore() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger[] pending = pending(world);
        world.insertThrows = true;
        Throwable thrown = failedSubmit(world);
        check("storage extract failed".equals(thrown.getMessage()) && thrown.getSuppressed().length == 1
                && "storage insert failed".equals(thrown.getSuppressed()[0].getMessage()),
                "the return's failure is reported beside the draw's: " + thrown);
        conserved(world, pending);
        noLeak(world);
    }

    /**
     * Review item 5: a standard craft's items taken from the network before its job exists go back when the job cannot
     * be made: what the network takes back, the rest to the return store; the job's failure goes on, the undo's failure
     * beside it.
     */
    private static void takenBeforeTheJobGoesBack() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger[] pending = pending(world);
        KeyCounter taken = new KeyCounter();
        taken.add(world.leaf, 60);
        taken.add(world.subB, 10);
        world.stock.merge(world.leaf, BigInteger.valueOf(-60), BigInteger::add);
        world.stock.merge(world.subB, BigInteger.valueOf(-10), BigInteger::add);
        world.acceptPerCall = 25L;
        IllegalStateException failure = new IllegalStateException("job not made");
        SubmitProbe.giveBack(world.cpu, taken, failure);
        world.acceptPerCall = Long.MAX_VALUE;
        BigInteger leaf = stored(world, world.leaf, pending[0]);
        BigInteger subB = stored(world, world.subB, pending[1]);
        check(world.stock(world.leaf).add(leaf).intValue() == 1000 && world.stock(world.subB).add(subB).intValue() == 100,
                "nothing taken is lost: leaf " + world.stock(world.leaf) + "+" + leaf + ", subB " + world.stock(world.subB)
                        + "+" + subB);
        check(leaf.intValue() == 35 && failure.getSuppressed().length == 0, "the rest of the first key went to the store");
    }

    /**
     * Review 8.1 #3: a standard craft submitted through {@code StandardSubmit.submit}, whose network throws on the
     * second key of AE2's up-front draw ({@code tryExtractInitialItems}) after the first key's items left it: the
     * first key's items go back to the network, the draw's own exception goes on, no job is made, the CPU takes the
     * same order again.
     */
    private static void standardDrawThrowsMidway() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        Throwable thrown = failedStandard(world);
        check("storage extract failed".equals(thrown.getMessage()) && thrown.getSuppressed().length == 0,
                "the draw's own exception goes on: " + thrown);
        check(world.stock(world.leaf).intValue() == 1000 && world.stock(world.subB).intValue() == 100,
                "every item the standard draw took is back in the network: leaf " + world.stock(world.leaf) + ", subB "
                        + world.stock(world.subB));
        noLeak(world);
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted again");
    }

    /** The same, the network refusing the items back: what it does not take goes to the return store whole. */
    private static void standardDrawThrowsMidwayToTheReturnStore() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger[] pending = pending(world);
        world.acceptPerCall = 0L;
        failedStandard(world);
        world.acceptPerCall = Long.MAX_VALUE;
        conserved(world, pending);
        noLeak(world);
    }

    /**
     * {@code StandardSubmit.submit} of a plan using 60 leaf and 10 subB, on a grid whose crafting service is AE2's own
     * class (with the v3 runtime the crafting service mixin gives it), its network throwing on its second MODULATE
     * extract; returns what the submit threw.
     */
    private static Throwable failedStandard(UnifiedJobFixture.World world) {
        StandardFrontFixture.Logic logic = new StandardFrontFixture.Logic(world.cpu);
        StandardSubmit.Request request = new StandardSubmit.Request(standardGrid(world), standardPlan(world),
                world.cpu.aco$src(), null);
        world.throwOnExtract = 2;
        try {
            StandardSubmit.submit(logic.logic, request);
        } catch (IllegalStateException thrown) {
            world.throwOnExtract = 0;
            check(world.counters[UnifiedJobFixture.World.EXTRACTS] >= 2, "the draw reached its second key");
            return thrown;
        }
        throw new AssertionError("the standard submit did not throw");
    }

    /** {@code world}'s grid, with AE2's own crafting service class carrying the world's v3 runtime and providers. */
    private static IGrid standardGrid(UnifiedJobFixture.World world) {
        Service service;
        try {
            service = UnsafeAllocator.INSTANCE.newInstance(Service.class);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
        service.world = world;
        return (IGrid) Proxy.newProxyInstance(SubmitRollbackFixture.class.getClassLoader(), new Class<?>[] {IGrid.class},
                (p, m, a) -> switch (m.getName()) {
                    case "getCraftingService" -> service;
                    case "getStorageService" -> world.grid.getStorageService();
                    case "getEnergyService" -> world.grid.getEnergyService();
                    default -> throw new AssertionError(m.getName());
                });
    }

    /** AE2's plan of 10 top: one pattern run, 60 leaf and 10 subB taken from the network up front. */
    private static ICraftingPlan standardPlan(UnifiedJobFixture.World world) {
        IPatternDetails pattern = new BigWorld.Pattern("standard rollback",
                new GenericStack[] {new GenericStack(world.top, 10)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(world.leaf, 1)}, 60, null,
                        false), new BigWorld.Input(new GenericStack[] {new GenericStack(world.subB, 1)}, 10, null, false)});
        KeyCounter used = new KeyCounter();
        used.add(world.leaf, 60);
        used.add(world.subB, 10);
        return (ICraftingPlan) Proxy.newProxyInstance(SubmitRollbackFixture.class.getClassLoader(),
                new Class<?>[] {ICraftingPlan.class}, (p, m, a) -> switch (m.getName()) {
                    case "patternTimes" -> Map.of(pattern, 1L);
                    case "usedItems" -> used;
                    case "emittedItems", "missingItems" -> new KeyCounter();
                    case "finalOutput" -> new GenericStack(world.top, 10);
                    case "bytes" -> 0L;
                    case "simulation" -> false;
                    default -> throw new AssertionError(m.getName());
                });
    }

    /** AE2's crafting service class as the v3 runtime's mixin extends it (made without its constructor). */
    private static final class Service extends CraftingService implements RuntimeHost, Providers {
        private UnifiedJobFixture.World world;

        private Service() {
            super(null, null, null);
        }

        @Override
        public GridRuntime<AEKey> aco$runtime() {
            return world.runtime;
        }

        @Override
        public long aco$providerGeneration() {
            return 0L;
        }

        @Override
        public Iterable<ICraftingProvider> of(IGrid grid, IPatternDetails details) {
            return ((Providers) world.service).of(grid, details);
        }
    }

    /** A submit whose network throws on its second MODULATE extract; returns what it threw. */
    private static Throwable failedSubmit(UnifiedJobFixture.World world) {
        UnifiedPlan plan = world.plan(world.top, 10);
        world.throwOnExtract = 2;
        try {
            UnifiedSubmit.submit(world.grid, plan, -1, 0);
        } catch (IllegalStateException thrown) {
            world.throwOnExtract = 0;
            return thrown;
        }
        throw new AssertionError("the submit did not throw");
    }

    private static BigInteger[] pending(UnifiedJobFixture.World world) {
        return new BigInteger[] {ReturnStores.pending(world.leaf), ReturnStores.pending(world.subB)};
    }

    /** Network plus return store hold every leaf and subB the world started with; some went to the store. */
    private static void conserved(UnifiedJobFixture.World world, BigInteger[] before) {
        BigInteger leaf = stored(world, world.leaf, before[0]);
        BigInteger subB = stored(world, world.subB, before[1]);
        check(world.stock(world.leaf).add(leaf).intValue() == 1000 && world.stock(world.subB).add(subB).intValue() == 100,
                "nothing lost or doubled: leaf " + world.stock(world.leaf) + "+" + leaf + ", subB "
                        + world.stock(world.subB) + "+" + subB);
        check(leaf.intValue() == 60 || subB.intValue() == 10, "the first drawn key went to the return store whole");
    }

    private static BigInteger stored(UnifiedJobFixture.World world, AEKey key, BigInteger before) {
        return ReturnStores.pending(key).subtract(before);
    }

    private static void noLeak(UnifiedJobFixture.World world) {
        check(world.runtime.jobs().size() == 0, "no orphan job in the grid's runtime");
        check(!world.slot.busy() && world.slot.engine().activeJobCount() == 0, "the CPU holds no job");
        check(world.slot.engine().accounting().reservedTotal().signum() == 0, "no storage stays reserved");
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
