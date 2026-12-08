package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.big.BigOrder;
import com.syaru.ae2craftingoptimizer.big.OrderStack;
import com.syaru.ae2craftingoptimizer.big.WindowHost;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import net.minecraft.world.level.Level;

/**
 * S1-b: big orders on a simulated CPU. A window is accepted as AE2 does (bytes, initial extraction)
 * and finishing it puts its output into the network. Orders beyond a long finish exactly, one craft
 * beyond a long is staged, missing items wait, and the CPU's cancel and lost jobs behave.
 */
public final class BigOrderFixture {
    private BigOrderFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        beyondLongFinishesExactly();
        oneCraftBeyondLongIsStaged();
        missingItemsWait();
        cancelAndLostJobs();
        tooComplexStops();
        System.out.println("S1-b big order fixture passed");
    }

    /** A CPU on a {@link BigWorld}: windows extract their used items, finishing adds the output. */
    static class Cpu implements WindowHost {
        final BigWorld world;
        final OrderStack orders = new OrderStack(Runnable::run, 400_000);
        final long freeBytes;
        ICraftingPlan job;
        long windows;
        long tick;

        Cpu(BigWorld world, long freeBytes) {
            this.world = world;
            this.freeBytes = freeBytes;
        }

        /** Ticks until the orders are done or blocked; finishes each window on the next tick. */
        void run(long maxTicks) {
            for (long end = tick + maxTicks; tick < end && !orders.isEmpty(); tick++) {
                if (job != null) {
                    world.stock.add(job.finalOutput().what(), job.finalOutput().amount());
                    job = null;
                    orders.windowFinished();
                }
                orders.tick(this, tick);
            }
        }

        @Override
        public boolean windowCpuGone() {
            return false;
        }

        @Override
        public boolean windowCpuActive() {
            return true;
        }

        @Override
        public boolean windowJobRunning() {
            return job != null;
        }

        @Override
        public long windowFreeBytes() {
            return freeBytes;
        }

        @Override
        public KeyCounter windowStock() {
            return world.stock;
        }

        @Override
        public ICraftingService windowCrafting() {
            return world.service;
        }

        @Override
        public Level windowLevel() {
            return null;
        }

        @Override
        public boolean windowSubmit(ICraftingPlan plan) {
            check(job == null && plan.bytes() <= freeBytes && !plan.simulation(), "AE2 accepts the window");
            for (Object2LongMap.Entry<AEKey> used : plan.usedItems()) {
                if (world.stock.get(used.getKey()) < used.getLongValue()) {
                    return false;
                }
            }
            for (Object2LongMap.Entry<AEKey> used : plan.usedItems()) {
                world.stock.remove(used.getKey(), used.getLongValue());
            }
            job = plan;
            windows++;
            return true;
        }
    }

    private static BigWorld.Key key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    private static BigWorld.Pattern pattern(AEKey out, AEKey in, long multiplier) {
        return new BigWorld.Pattern(out + "<-" + in, new GenericStack[] {new GenericStack(out, 1)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(in, 1)}, multiplier,
                        null, false)});
    }

    /** 2^70 tops from an emitted leaf: windows of at most a long each, the total exact. */
    private static void beyondLongFinishesExactly() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey mid = key("mid");
        AEKey leaf = key("leaf");
        world.add(pattern(top, mid, 2));
        world.add(pattern(mid, leaf, 3));
        world.emitters.add(leaf);
        Cpu cpu = new Cpu(world, Long.MAX_VALUE / 4);
        BigInteger amount = BigInteger.TWO.pow(70);
        cpu.orders.add(top, amount);
        cpu.run(1_000_000);
        check(cpu.orders.isEmpty(), "the order finished");
        BigInteger made = BigInteger.valueOf(world.stock.get(top));
        check(cpu.windows > 1 && made.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) <= 0,
                "every window fits a long (the fixture's stock saturates otherwise)");
        System.out.println("  2^70 in " + cpu.windows + " windows");
        check(sumOfWindows(world, top, amount), "the windows add up to exactly 2^70");
    }

    /** Runs the same order again, counting window outputs instead of stock, to check the exact total. */
    private static boolean sumOfWindows(BigWorld world, AEKey top, BigInteger amount) {
        BigInteger[] total = {BigInteger.ZERO};
        Cpu cpu = new Cpu(world, Long.MAX_VALUE / 4) {
            @Override
            public boolean windowSubmit(ICraftingPlan plan) {
                total[0] = total[0].add(BigInteger.valueOf(plan.finalOutput().amount()));
                return super.windowSubmit(plan);
            }
        };
        world.stock.remove(top, world.stock.get(top));
        cpu.orders.add(top, amount);
        cpu.run(1_000_000);
        return cpu.orders.isEmpty() && total[0].equals(amount);
    }

    /** One top takes 1e18 mid and so 1e20 leaf: mid is staged as a child order first. */
    private static void oneCraftBeyondLongIsStaged() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey mid = key("mid");
        AEKey leaf = key("leaf");
        world.add(pattern(top, mid, 1_000_000_000_000_000_000L));
        world.add(pattern(mid, leaf, 100));
        world.emitters.add(leaf);
        Cpu cpu = new Cpu(world, Long.MAX_VALUE);
        cpu.orders.add(top, BigInteger.valueOf(3));
        cpu.orders.tick(cpu, cpu.tick++);
        cpu.orders.tick(cpu, cpu.tick++);
        check(cpu.orders.orders().size() == 2 && cpu.orders.orders().get(1).what() == mid
                && cpu.orders.orders().get(1).remaining().equals(BigInteger.TEN.pow(18)),
                "the direct input is staged on top: 1e18 mid");
        cpu.run(100_000);
        check(cpu.orders.isEmpty() && world.stock.get(top) == 3, "all 3 tops are made");
        check(world.stock.get(mid) < 1_000_000_000_000_000_000L, "the staged mid was used");
        System.out.println("  one craft beyond a long: staged, 3 tops in " + cpu.windows + " windows");
    }

    private static void missingItemsWait() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey leaf = key("leaf");
        world.add(pattern(top, leaf, 2));
        Cpu cpu = new Cpu(world, Long.MAX_VALUE);
        cpu.orders.add(top, BigInteger.valueOf(5));
        cpu.run(3);
        check(cpu.orders.orders().get(0).status() == BigOrder.WAITING_MISSING, "missing leaves: the order waits");
        world.stock.add(leaf, 10);
        cpu.run(500);
        check(cpu.orders.isEmpty() && world.stock.get(top) == 5, "with the leaves the order finishes");
        System.out.println("  missing items: wait, then finish");
    }

    private static void cancelAndLostJobs() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey leaf = key("leaf");
        world.add(pattern(top, leaf, 1));
        world.stock.add(leaf, 1000);
        Cpu cpu = new Cpu(world, 100);
        cpu.orders.add(top, BigInteger.valueOf(1000));
        cpu.orders.tick(cpu, 0);
        cpu.orders.tick(cpu, 0);
        BigOrder order = cpu.orders.orders().get(0);
        check(order.status() == BigOrder.RUNNING && order.window() < 1000, "a window limited by the CPU's bytes runs");
        cpu.job = null;
        cpu.orders.tick(cpu, 1);
        check(order.status() == BigOrder.READY && order.remaining().longValue() == 1000, "a lost job counts nothing");
        cpu.orders.cpuCancelled(true);
        check(!cpu.orders.isEmpty(), "cancelling a job that is not a window keeps the orders");
        cpu.orders.cpuCancelled(false);
        check(cpu.orders.isEmpty(), "cancelling the idle CPU cancels its orders");
        System.out.println("  cancel and lost jobs");
    }

    private static void tooComplexStops() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey leaf = key("leaf");
        world.add(pattern(top, leaf, 1));
        world.emitters.add(leaf);
        Cpu cpu = new Cpu(world, Long.MAX_VALUE);
        OrderStack tight = new OrderStack(Runnable::run, 1);
        tight.add(top, BigInteger.TEN);
        tight.tick(cpu, 0);
        tight.tick(cpu, 1);
        check(tight.orders().get(0).status() == BigOrder.ERROR_TOO_COMPLEX && tight.orders().get(0).failed(),
                "a plan beyond the step budget stops the order");
        System.out.println("  too complex: stopped");
    }
}
