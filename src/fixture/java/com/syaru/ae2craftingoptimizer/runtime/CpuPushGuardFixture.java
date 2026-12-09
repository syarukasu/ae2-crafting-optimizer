package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import java.util.ArrayList;
import java.util.List;

/**
 * The v3 TickGuardState on AE2's own CPUs ({@link CpuPushGuard}) without any redirect and without any
 * cap on pushes: within one tick a refused (provider, pattern) pair is asked once (answered at its own
 * {@code pushPattern} head) while the provider's other patterns are still asked, a busy provider is
 * skipped by AE2's own check, a pass that pushes nothing ends the tick, and the next tick starts
 * afresh. A CPU pushes exactly what AE2 pushes, beyond any former per-tick budget (100 slow-path
 * pushes a tick into 100 assembler-like machines, as AE2). The CPU runs AE2's loop as compiled
 * ({@link CpuWorld}): its task {@code next()} and {@code pushPattern} call are never replaced.
 */
public final class CpuPushGuardFixture {
    private static final AEKeyType ITEMS = FixtureSupport.type("items", 1);
    private static final AEKey X = new FixtureSupport.Key("x", ITEMS);
    private static final AEKey Y = new FixtureSupport.Key("y", ITEMS);
    private static final AEKey Q = new FixtureSupport.Key("q", ITEMS);
    private static final AEKey BUCKET = new FixtureSupport.Key("bucket", ITEMS);

    private CpuPushGuardFixture() {
    }

    public static void main(String[] args) {
        stalledPairs();
        refusalIsPerPattern();
        slowPathMatchesAe2BeyondAnyBudget();
        stalledTargetOnHugeOps();
        busyProviderSkippedByAe2();
        System.out.println("CpuPushGuard fixture passed (TickGuardState on AE2 and Advanced AE CPUs, no redirect,"
                + " no push cap)");
    }

    /** The provider-side hooks: 1,000,000 attempts against 4 stalled pairs cost 4 real calls a tick. */
    private static void stalledPairs() {
        Object pattern = new Object();
        Object[] providers = {new Object(), new Object(), new Object(), new Object()};
        CpuPushGuard guard = new CpuPushGuard();
        guard.begin(1_000_000, 7L);
        int calls = 0;
        for (int attempt = 0; attempt < 1_000_000; attempt++) {
            Object provider = providers[attempt % 4];
            if (!guard.refuses(provider, pattern)) {
                calls++;
                guard.refused(provider, pattern);
            }
        }
        check(calls == 4, "stalled pairs asked once per tick: " + calls);
        check(guard.requested() == 1_000_000, "maxPatterns is AE2's own, never lowered");
        guard.begin(5, 8L);
        check(!guard.refuses(providers[0], pattern), "next tick asks again");
    }

    /** A refusal of one pattern does not touch the provider's other patterns (Issue #262 review). */
    private static void refusalIsPerPattern() {
        Object provider = new Object();
        Object full = new Object();
        Object other = new Object();
        CpuPushGuard guard = new CpuPushGuard();
        guard.begin(10, 1L);
        guard.refused(provider, full);
        check(guard.refuses(provider, full) && guard.isRejected(provider, full), "the refused pair is skipped");
        check(!guard.refuses(provider, other) && !guard.isRejected(provider, other),
                "the same provider's other pattern is still asked");
        CpuWorld world = new CpuWorld(true);
        world.inventory.insert(X, 1000, Actionable.MODULATE);
        world.inventory.insert(Q, 1000, Actionable.MODULATE);
        CpuWorld.Machine machine = new CpuWorld.Machine();
        machine.capacity.put(X, 0L);
        CpuWorld.Provider shared = world.provider(3, machine);
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, null)), 10, shared);
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(Q, 1), 1, null)), 10, shared);
        world.tick(1000);
        check(machine.contents.getLong(Q) == 10 && machine.contents.getLong(X) == 0,
                "a full x slot does not stop the q pattern on the same provider: " + machine.contents);
    }

    /**
     * Molecular-assembler-like targets on the slow lane (a container item keeps the pattern off the
     * fast lane): each machine takes one craft at a time. 100 of them take 100 pushes a tick under AE2,
     * and under ACO too: nothing caps the pushes (the former budget was 64).
     */
    private static void slowPathMatchesAe2BeyondAnyBudget() {
        int machines = 100;
        CpuWorld vanilla = assemblers(false, machines);
        CpuWorld batched = assemblers(true, machines);
        for (int tick = 0; tick < 3; tick++) {
            vanilla.tick(100_000);
            batched.tick(100_000);
            craft(vanilla);
            craft(batched);
        }
        CpuWorld.assertSame(vanilla, batched, "100 assemblers, slow lane");
        check(batched.opsPerTick.equals(List.of(machines, machines, machines)),
                "100 slow-path pushes a tick, as AE2: " + batched.opsPerTick);
        System.out.println("  slow lane: " + machines + " pushes a tick as AE2, passes " + vanilla.passes + " -> "
                + batched.passes);
    }

    private static CpuWorld assemblers(boolean aco, int machines) {
        CpuWorld world = new CpuWorld(aco);
        world.inventory.insert(X, 1_000_000, Actionable.MODULATE);
        List<CpuWorld.Provider> providers = new ArrayList<>();
        for (int i = 0; i < machines; i++) {
            CpuWorld.Machine assembler = new CpuWorld.Machine();
            assembler.capacity.put(X, 1L);
            providers.add(world.provider(100 + i, assembler));
        }
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, BUCKET)), 1_000_000,
                providers.toArray(new CpuWorld.Provider[0]));
        return world;
    }

    /** The assemblers craft between ticks: their slot is free again. */
    private static void craft(CpuWorld world) {
        for (CpuWorld.Provider provider : world.allProviders) {
            provider.machine.contents.clear();
        }
    }

    /** A full target on a huge operation budget: one refused call per pair and tick, no busy loop. */
    private static void stalledTargetOnHugeOps() {
        CpuWorld world = new CpuWorld(true);
        world.inventory.insert(X, 1000, Actionable.MODULATE);
        CpuWorld.Machine full = new CpuWorld.Machine();
        full.capacity.put(X, 0L);
        CpuWorld.Provider provider = world.provider(2, full);
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, null)), 1000, provider);
        world.tick(2_000_000);
        check(provider.pushCalls == 1 && world.passes == 1, "a full target is asked once a tick, one pass: "
                + provider.pushCalls + " calls, " + world.passes + " passes");
        world.tick(2_000_000);
        check(provider.pushCalls == 2, "and again next tick: " + provider.pushCalls);
    }

    /** A provider with items in its send list is busy: AE2 skips it for every pattern, before any push. */
    private static void busyProviderSkippedByAe2() {
        CpuWorld world = new CpuWorld(true);
        world.inventory.insert(X, 1000, Actionable.MODULATE);
        world.inventory.insert(Q, 1000, Actionable.MODULATE);
        CpuWorld.Provider busy = world.provider(4);
        busy.sendList.put(Y, 1L);
        busy.sendDirection = busy.side;
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, null)), 10, busy);
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(Q, 1), 1, null)), 10, busy);
        world.tick(2_000_000);
        check(busy.pushCalls == 0 && world.passes == 1, "a busy provider is not asked for any pattern");
    }

    private static GenericStack[] out(AEKey key) {
        return new GenericStack[] {new GenericStack(key, 1)};
    }
}
