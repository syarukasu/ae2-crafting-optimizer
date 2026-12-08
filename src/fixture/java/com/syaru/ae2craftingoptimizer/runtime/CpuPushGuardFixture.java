package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;

/**
 * The v3 TickGuardState on AE2's own CPUs ({@link CpuPushGuard}) without any redirect: within one tick a
 * refusing provider is asked once (answered at its own {@code pushPattern} head), real pushes stop at the
 * slow-path budget however many operations the CPU has ({@code maxPatterns} is lowered, a spent budget
 * cancels the pass at its head), and the next tick starts afresh. The CPU runs AE2's loop as compiled
 * ({@link CpuWorld}): its task {@code next()} and {@code pushPattern} call are never replaced.
 */
public final class CpuPushGuardFixture {
    private static final int BUDGET = AcoFlags.SLOW_PATH_TICK_BUDGET;
    private static final AEKeyType ITEMS = FixtureSupport.type("items", 1);
    private static final AEKey X = new FixtureSupport.Key("x", ITEMS);
    private static final AEKey Y = new FixtureSupport.Key("y", ITEMS);

    private CpuPushGuardFixture() {
    }

    public static void main(String[] args) {
        stalledProviders();
        budgetCap();
        quantumComputerOps();
        stalledTargetOnHugeOps();
        System.out.println("CpuPushGuard fixture passed (TickGuardState on AE2 and Advanced AE CPUs, no redirect)");
    }

    /** The provider-side hooks: 1,000,000 attempts against 4 stalled providers cost 4 real calls a tick. */
    private static void stalledProviders() {
        Object[] providers = {new Object(), new Object(), new Object(), new Object()};
        CpuPushGuard guard = new CpuPushGuard();
        check(guard.allows(7L), "a fresh tick allows the pass");
        int calls = 0;
        for (int attempt = 0; attempt < 1_000_000; attempt++) {
            Object provider = providers[attempt % 4];
            if (!guard.refuses(provider)) {
                calls++;
                guard.refused(provider);
            }
        }
        check(calls == 4, "stalled providers asked once per tick: " + calls);
        check(guard.allows(8L) && !guard.refuses(providers[0]), "next tick asks again");
    }

    private static void budgetCap() {
        CpuPushGuard guard = new CpuPushGuard();
        check(guard.clamp(Integer.MAX_VALUE, 1L) == BUDGET && guard.requested() == Integer.MAX_VALUE,
                "maxPatterns lowered to the budget, the request kept for pass compression");
        guard.spent(BUDGET - 3);
        check(guard.clamp(1000, 1L) == 3, "the next pass gets what is left");
        guard.spent(3);
        check(!guard.allows(1L) && guard.exhausted(), "a spent budget cancels the next pass at its head");
        check(guard.refuses(new Object()), "a spent budget answers every push false");
        check(guard.allows(2L) && guard.clamp(5, 2L) == 5, "the budget resets next tick");
    }

    /** A quantum computer's millions of operations: at most the budget of real pushes per tick. */
    private static void quantumComputerOps() {
        CpuWorld world = new CpuWorld(true);
        AEKey x = X;
        AEKey y = Y;
        world.inventory.insert(x, 10_000_000, Actionable.MODULATE);
        CpuWorld.Provider provider = world.provider(1);
        world.task(world.pattern(new GenericStack[] {new GenericStack(y, 1)},
                new CpuWorld.Input(new GenericStack(x, 1), 1, null)), 5_000_000, provider);
        for (int tick = 0; tick < 3; tick++) {
            int before = provider.pushCalls;
            world.tick(2_000_000);
            int calls = provider.pushCalls - before;
            check(calls > 0 && calls <= BUDGET, "real pushes per tick within the budget: " + calls);
        }
        System.out.println("  quantum computer ops: real pushes per tick <= " + BUDGET + ", ops used "
                + world.opsPerTick);
    }

    /** A full target on a huge operation budget: one refused call per provider and tick, no busy loop. */
    private static void stalledTargetOnHugeOps() {
        CpuWorld world = new CpuWorld(true);
        AEKey x = X;
        AEKey y = Y;
        world.inventory.insert(x, 1000, Actionable.MODULATE);
        CpuWorld.Machine full = new CpuWorld.Machine();
        full.capacity.put(x, 0L);
        CpuWorld.Provider provider = world.provider(2, full);
        world.task(world.pattern(new GenericStack[] {new GenericStack(y, 1)},
                new CpuWorld.Input(new GenericStack(x, 1), 1, null)), 1000, provider);
        world.tick(2_000_000);
        check(provider.pushCalls == 1, "a full target is asked once a tick: " + provider.pushCalls);
        world.tick(2_000_000);
        check(provider.pushCalls == 2, "and again next tick: " + provider.pushCalls);
    }
}
