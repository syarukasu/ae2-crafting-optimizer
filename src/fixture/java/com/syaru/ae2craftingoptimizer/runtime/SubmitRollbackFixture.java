package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.SubmitProbe;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;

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
        System.out.println("Submit rollback fixture passed (a draw that throws on its second key: every drawn item "
                + "back to the network or the return store, no orphan job, no reservation left, the CPU reusable)");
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
