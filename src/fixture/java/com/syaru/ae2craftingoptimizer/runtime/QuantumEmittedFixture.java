package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.QuantumWaits;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * An ACO order that awaits emitted items runs on an Advanced AE quantum computer, and the level emitters see it as they
 * see a sub-CPU's job ({@link QuantumWaits}). The crafting service is modelled as AE2 15.4.10's {@code onServerEndTick}
 * with Advanced AE's {@code CraftingService} mixin and ACO's hooks at their places: the quantum computer's jobs run where
 * Advanced AE ticks its sub-CPUs, a change of what they await makes the service recount what is being crafted, and its
 * watchers (the level emitters in crafting mode) hear of every key that started or stopped being crafted. In every tick,
 * what the service counts as being crafted is exactly what the order awaits after that tick's work, as AE2's service
 * counts a sub-CPU's job:
 * <ol>
 *   <li>the order is taken by the quantum computer only while its awaited items reach the service;</li>
 *   <li>in the tick it is submitted, the emitted item is requested, with its amount;</li>
 *   <li>a tick with no change makes no recount;</li>
 *   <li>the tick the level emitter's item arrives, it is no longer requested;</li>
 *   <li>the order runs on to its end, and in the tick it ends, nothing is requested any more.</li>
 * </ol>
 * The service's count of a key plus what the orders await of it is held at {@code Long.MAX_VALUE} where it would not
 * fit a long ({@link QuantumWaits#plus}), so a level emitter never sees it wrap round to a negative count.
 */
public final class QuantumEmittedFixture {
    private QuantumEmittedFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        emittedOrderSeenToTheEnd();
        countHeldAtLongMax();
        System.out.println("Quantum emitted fixture passed (an order awaiting emitted items runs on the quantum computer;"
                + " the service counts what it awaits in the tick each change happens, the emitted item until it"
                + " arrives, and nothing once the order ends; no recount without a change; a count past a long is held at"
                + " Long.MAX_VALUE)");
    }

    private static void emittedOrderSeenToTheEnd() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World(ClusterJobs.quantum());
        world.onCluster = true;
        world.stock.remove(world.subB);
        world.planner.emitters.add(world.subA);
        UnifiedPlan plan = world.plan(world.top, 4);
        int sub = KeyIndex.GLOBAL.idOf(world.subA);
        check(plan.isComplete() && plan.emitted().getBig(sub).intValue() == 4, "the plan emits 4 subA: " + plan);
        Service service = new Service(world);
        service.tick(1);
        world.reportsWaits = false;
        check(UnifiedSubmit.submit(world.grid, plan, -1, 2).status() == AcoSubmitResult.Status.NO_AVAILABLE_CPU,
                "a quantum computer whose orders' awaited items do not reach the service does not take it");
        world.reportsWaits = true;
        check(UnifiedSubmit.submit(world.grid, plan, -1, 2).isAccepted(), "the quantum computer takes the order");
        UnifiedJob job = world.slot.job();
        service.tick(2);
        check(service.crafting.contains(world.subA) && service.heard.contains(world.subA),
                "in the tick it is submitted, the level emitter hears that subA is requested");
        check(QuantumWaits.requested(world.grid, world.subA) == 4, "4 subA requested");
        int recounts = service.recounts;
        world.refusePushes = true;
        service.tick(3);
        world.refusePushes = false;
        check(service.recounts == recounts, "a tick with no change makes no recount");
        check(RuntimeHost.take(world.runtime, world.subA, 4, Actionable.MODULATE) == 4,
                "the level emitter's craft brings the 4 subA into the order");
        service.tick(4);
        check(!service.crafting.contains(world.subA) && QuantumWaits.requested(world.grid, world.subA) == 0,
                "in the tick subA arrives, it is no longer requested");
        BigInteger before = world.stock(world.top);
        long tick = 5;
        do {
            world.deliver();
            service.tick(tick++);
        } while (world.slot.busy() && tick < 200);
        check(!world.slot.busy() && job.waitingFor().nonZeroCount() == 0, "the order ran to its end");
        check(world.stock(world.top).subtract(before).intValue() == 4, "4 top made: " + world.stock(world.top));
        check(service.crafting.isEmpty() && !UnifiedTicker.isRegistered(world.cpu),
                "in the tick it ends, nothing is requested any more: " + service.crafting);
        recounts = service.recounts;
        service.tick(201);
        check(service.recounts == recounts, "and the ended order is not read again");
        ReturnStores.detach();
    }

    private static void countHeldAtLongMax() {
        check(QuantumWaits.plus(3L, 4L) == 7L, "a count that fits a long is the plain sum");
        check(QuantumWaits.plus(Long.MAX_VALUE - 4L, 4L) == Long.MAX_VALUE, "a sum of exactly Long.MAX_VALUE");
        check(QuantumWaits.plus(Long.MAX_VALUE - 3L, 4L) == Long.MAX_VALUE,
                "base + orders one past Long.MAX_VALUE is held at Long.MAX_VALUE");
        check(QuantumWaits.plus(Long.MAX_VALUE, Long.MAX_VALUE) == Long.MAX_VALUE,
                "Long.MAX_VALUE + Long.MAX_VALUE is held at Long.MAX_VALUE");
        check(QuantumWaits.plus(Long.MAX_VALUE, 0L) == Long.MAX_VALUE, "nothing awaited adds nothing");
    }

    /**
     * AE2's crafting service tick ({@code onServerEndTick}) on a grid with no AE2 CPU, with Advanced AE's and ACO's
     * hooks: the latest change of AE2's CPUs is 0; ACO's hook may force a recount; the recount collects what is
     * awaited and tells the watchers what changed. After every tick, what it counts is what the order awaits.
     */
    private static final class Service {
        final Set<AEKey> crafting = new HashSet<>();
        final List<AEKey> heard = new ArrayList<>();
        private final UnifiedJobFixture.World world;
        private long lastProcessed;
        int recounts;

        Service(UnifiedJobFixture.World world) {
            this.world = world;
        }

        void tick(long serverTick) {
            long latestChange = 0L;
            if (QuantumWaits.tick(world.grid, serverTick)) {
                lastProcessed = -1L;
            }
            if (latestChange != lastProcessed) {
                lastProcessed = latestChange;
                recount();
            }
            check(crafting.equals(awaited()), "tick " + serverTick + ": the service counts " + crafting
                    + ", the order awaits " + awaited());
        }

        private void recount() {
            recounts++;
            Set<AEKey> previously = new HashSet<>(crafting);
            crafting.clear();
            QuantumWaits.addAll(world.grid, crafting);
            for (AEKey key : previously) {
                if (!crafting.contains(key)) {
                    heard.add(key);
                }
            }
            for (AEKey key : crafting) {
                if (!previously.contains(key)) {
                    heard.add(key);
                }
            }
        }

        private Set<AEKey> awaited() {
            Set<AEKey> keys = new HashSet<>();
            UnifiedJob job = world.slot.busy() ? world.slot.job() : null;
            if (job != null) {
                job.waitingFor().forEachNonZero(id -> keys.add(KeyIndex.GLOBAL.keyOf(id)));
            }
            return keys;
        }
    }
}
