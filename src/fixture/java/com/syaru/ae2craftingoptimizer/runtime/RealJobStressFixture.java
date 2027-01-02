package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.front.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.plan.UnifiedPlanner;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import java.math.BigInteger;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Every plan ACO's planner makes on the random networks of {@link VmNetworks} and {@link BigPlannerFixture} (seeds 4001
 * to 12000 of each) runs to its end as a real job ({@code UnifiedJob} on the slow lane of {@link UnifiedJobFixture}'s
 * world, the machine giving its outputs back the next tick, the level emitters emitting what the job awaits): no job
 * stops with crafts left. A job stops where its plan counts on what the job will never hold in that slot: the order's own
 * key (the CPU hands it to the requester), a key another slot took first (AE2's CPU runs the crafts below first), or a
 * loop that crafts elsewhere drain before it comes round.
 */
public final class RealJobStressFixture {
    /** Ticks with no execution done after which a job counts as stopped. */
    private static final int IDLE = 40;
    /** Plans of this many crafts or more are left out (the run stays a few seconds). */
    private static final BigInteger MOST = BigInteger.valueOf(200_000);
    /**
     * Planner networks (outside 4001 to 12000) whose jobs stopped on worn tools: a slot holding two tools in one craft
     * planned for one, a tool slot taking the fresh tool another slot needed where a worn one would do, a tool worn into
     * the order's own key counted as going on.
     */
    private static final int[] WORN = {117, 966, 3333, 15855, 18067, 22341, 24425, 27664, 32949, 43553, 45483, 53428};
    /**
     * Planner networks whose jobs stopped as a slot that wears a tool took another item of its kind as the plan's tool uses,
     * or took the fresh tool another task was planned to take while a worn one would come back.
     */
    private static final int[] TOOL_SLOTS = {30567, 44597};
    /**
     * VM networks whose jobs stopped as a task of its own key took first what another task was planned to take as a
     * substitute (a process that takes back, as a substitute, the byproduct it gives).
     */
    private static final int[] BORROWED = {25899};

    private RealJobStressFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        sameKeySlots();
        endlessLoop();
        stopped(WORN, true, "of worn tools");
        stopped(TOOL_SLOTS, true, "of tool slots");
        stopped(BORROWED, false, "of borrowed keys");
        toolBatch();
        int vm = run(false);
        int big = run(true);
        System.out.println("Real job fixture passed: " + vm + " plans of the VM networks and " + big
                + " of the planner networks ran to their end as jobs, none stopped; two slots of one key on a loop, a "
                + "loop of 10^30 rounds given up, " + WORN.length + " networks of worn tools, " + TOOL_SLOTS.length
                + " of tool slots, " + BORROWED.length + " of borrowed keys, a tool recipe's copies pushed in batches");
    }

    /**
     * R takes K and C in two slots and gives 4 C back; K is made of A or of C; 3 A and 6 C are in stock. Five R need two K
     * of C, and each R what its two slots of C take together: a plan that counts each slot alone stops as a job.
     */
    private static void sameKeySlots() {
        BigWorld world = new BigWorld();
        AEKey r = RecipeVmFixture.key("slots r");
        AEKey k = RecipeVmFixture.key("slots k");
        AEKey a = RecipeVmFixture.key("slots a");
        AEKey c = RecipeVmFixture.key("slots c");
        GenericStack[] made = {new GenericStack(r, 1), new GenericStack(c, 4)};
        RecipeVmFixture.add(world, "slots r", made, RecipeVmFixture.in(k, 1), RecipeVmFixture.in(c, 1),
                RecipeVmFixture.in(c, 1));
        RecipeVmFixture.add(world, "slots k of a", RecipeVmFixture.out(k, 1), RecipeVmFixture.in(a, 1));
        RecipeVmFixture.add(world, "slots k of c", RecipeVmFixture.out(k, 1), RecipeVmFixture.in(c, 1));
        world.stock.add(a, 3);
        world.stock.add(c, 6);
        for (long amount = 1; amount <= 8; amount++) {
            BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), r)
                    .run(BigInteger.valueOf(amount), false);
            String stopped = plan.is(BigPlan.SIMULATION) ? null : job(world, plan);
            check(stopped == null, "two slots of one key, " + amount + " R: " + stopped);
        }
    }

    /**
     * M takes C and gives 2 C back beside it, R takes two M and gives 4 C: a few C go round for as many R as asked, a few
     * R a round, so the job's run of 10^30 R would go on for as many rounds. The planner gives it up and answers.
     */
    private static void endlessLoop() {
        BigWorld world = new BigWorld();
        AEKey r = RecipeVmFixture.key("endless r");
        AEKey m = RecipeVmFixture.key("endless m");
        AEKey c = RecipeVmFixture.key("endless c");
        RecipeVmFixture.add(world, "endless r", new GenericStack[] {new GenericStack(r, 1), new GenericStack(c, 4)},
                RecipeVmFixture.in(m, 2));
        RecipeVmFixture.add(world, "endless m", new GenericStack[] {new GenericStack(m, 1), new GenericStack(c, 2)},
                RecipeVmFixture.in(c, 2), RecipeVmFixture.in(c, 1), RecipeVmFixture.in(c, 1));
        RecipeVmFixture.add(world, "endless m again", new GenericStack[] {new GenericStack(m, 1), new GenericStack(c, 4)},
                RecipeVmFixture.in(c, 1), RecipeVmFixture.in(c, 1));
        world.stock.add(m, 6);
        world.stock.add(c, 7);
        BigCalculation order = new BigCalculation(world.service, null, BigStock.of(world.stock), r);
        BigPlan plan = CompletableFuture.supplyAsync(() -> order.run(BigInteger.TEN.pow(30), false))
                .orTimeout(30, TimeUnit.SECONDS).join();
        check(plan.known(), "10^30 R of the loop are answered");
    }

    /** The networks of {@code seeds} (the planner's where {@code big}, else the VM's), whose jobs stopped, run to their end. */
    private static void stopped(int[] seeds, boolean big, String what) {
        for (int seed : seeds) {
            Order order = order(new Random(seed), big);
            BigPlan plan = new BigCalculation(order.world().service, null, BigStock.of(order.world().stock),
                    order.what()).run(order.amount(), order.craftLess());
            String stopped = plan.is(BigPlan.SIMULATION) ? null : job(order.world(), plan);
            check(stopped == null, (big ? "planner" : "VM") + " network " + seed + " " + what + ": " + stopped);
        }
    }

    /**
     * 32 planks, each of a log and a saw that the craft leaves worn, 16 saws in stock: the job pushes the copies in batches,
     * as many as the saws held cover, not one choice per copy (no other slot wants the saws).
     */
    private static void toolBatch() {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true: the fixture counts the slow lane's choices");
        BigWorld world = new BigWorld();
        Object saws = new Object();
        AEKey saw = new BigWorld.Key("batch saw", BigWorld.ITEMS, saws, 0, 100);
        AEKey worn = new BigWorld.Key("batch saw worn", BigWorld.ITEMS, saws, 50, 100);
        AEKey log = RecipeVmFixture.key("batch log");
        AEKey plank = RecipeVmFixture.key("batch plank");
        RecipeVmFixture.add(world, "batch plank", RecipeVmFixture.out(plank, 1), RecipeVmFixture.in(log, 1),
                new BigWorld.Input(new GenericStack[] {new GenericStack(saw, 1)}, 1, worn, true));
        world.stock.add(log, 1_000);
        world.stock.add(saw, 16);
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), plank)
                .run(BigInteger.valueOf(32), false);
        long before = Diag.get(Diag.Counter.SLOW_RESOLVES);
        String stopped = job(world, plan);
        long choices = Diag.get(Diag.Counter.SLOW_RESOLVES) - before;
        check(stopped == null && choices <= 8, "32 planks of 16 saws: " + stopped + ", " + choices + " choices");
    }

    /** Runs every plan of one generator's networks; how many ran. */
    private static int run(boolean big) {
        int executed = 0;
        for (int seed = 4001; seed <= 12000; seed++) {
            Order order = order(new Random(seed), big);
            BigPlan plan = new BigCalculation(order.world().service, null, BigStock.of(order.world().stock),
                    order.what()).run(order.amount(), order.craftLess());
            if (!plan.is(BigPlan.SIMULATION) && crafts(plan).compareTo(MOST) < 0) {
                String stopped = job(order.world(), plan);
                check(stopped == null, (big ? "planner" : "VM") + " network " + seed + ": " + stopped);
                executed++;
            }
        }
        return executed;
    }

    private record Order(BigWorld world, AEKey what, BigInteger amount, boolean craftLess) {
    }

    /** The order the planner fixtures draw for a seed's network. */
    private static Order order(Random random, boolean big) {
        if (big) {
            BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
            AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
            BigInteger amount = BigInteger.valueOf(1 + random.nextInt(random.nextBoolean() ? 9 : 120));
            return new Order(network.world(), what, amount, random.nextBoolean());
        }
        VmNetworks.Generated network = VmNetworks.generate(random);
        AEKey what = network.keys().get(random.nextInt(Math.min(3, network.keys().size())));
        BigInteger amount = BigInteger.valueOf(1 + random.nextInt(200));
        return new Order(network.world(), what, amount, random.nextInt(4) == 0);
    }

    private static BigInteger crafts(BigPlan plan) {
        BigInteger total = BigInteger.ZERO;
        for (BigInteger count : plan.items().crafts().values()) {
            total = total.add(count);
        }
        return total;
    }

    /** Null when {@code plan} runs to its end on {@code network} and delivers its amount; else why not. */
    static String job(BigWorld network, BigPlan plan) {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World(network);
        BigInteger before = world.stock(plan.what());
        var submitted = UnifiedSubmit.submit(world.grid, UnifiedPlanner.convert(plan), -1, 0);
        if (!submitted.isAccepted()) {
            return "refused " + submitted.status();
        }
        int idle = 0;
        BigInteger last = null;
        for (int tick = 1; idle < IDLE && world.slot.busy(); tick++) {
            BigInteger left = left(world);
            idle = left.equals(last) ? idle + 1 : 0;
            last = left;
            world.deliver();
            emit(world, network);
            FixtureTicks.serverTick(tick);
        }
        world.deliver();
        if (world.slot.busy()) {
            String tasks = tasks(world);
            world.gone = true;
            FixtureTicks.serverTick(1);
            return "stopped with " + tasks;
        }
        BigInteger made = world.stock(plan.what()).subtract(before);
        return made.compareTo(plan.amount()) >= 0 ? null : "delivered " + made + " of " + plan.amount();
    }

    private static BigInteger left(UnifiedJobFixture.World world) {
        BigInteger left = BigInteger.ZERO;
        for (TaskState task : world.slot.job().tasks()) {
            left = left.add(task.remainingExecutions());
        }
        return left;
    }

    /** The level emitters give what the job awaits of their keys. */
    private static void emit(UnifiedJobFixture.World world, BigWorld network) {
        var job = world.slot.job();
        for (AEKey key : network.emitters) {
            int id = job == null ? -1 : KeyIndex.GLOBAL.lookup(key);
            long wanted = id < 0 ? 0L : job.waitingFor().getLongClamped(id);
            if (wanted > 0L) {
                world.insert(key, wanted, Actionable.MODULATE);
            }
        }
    }

    private static String tasks(UnifiedJobFixture.World world) {
        StringBuilder text = new StringBuilder();
        for (TaskState task : world.slot.job().tasks()) {
            if (!task.isDone()) {
                text.append(com.syaru.ae2craftingoptimizer.unified.exec.PatternIds.details(task.patternId())).append(" x")
                        .append(task.remainingExecutions()).append(' ');
            }
        }
        return text.toString().trim();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
