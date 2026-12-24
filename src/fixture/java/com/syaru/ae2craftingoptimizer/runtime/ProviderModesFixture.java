package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderBulk;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The pattern provider's modes in a bulk push ({@link ProviderBulk}) against AE2's {@code pushPattern} called once per
 * copy ({@link BulkWorld.Port#pushPattern}): blocking mode, the crafting lock modes and the crafting machines beside the
 * provider. In random worlds of one to six faces, some of them AE2's molecular assembler accepting plans or busy, with
 * blocking mode on or off and each lock mode, the copies, every target, the send list, the send direction, the round
 * robin index, the lock and {@code onPushPatternSuccess} are AE2's. Two faces into one inventory in blocking mode take
 * one copy between them: the second face holds the first face's copy when it is asked. A machine other than AE2's assembler may take copies, or start taking them once another face
 * holds some (a multiblock whose controller waits for its input hatch): a bulk push that asked it only once would deal
 * those copies to the other faces, so such a provider keeps AE2's push per copy.
 */
public final class ProviderModesFixture {
    private static final int WORLDS = 3_000;
    private static final String[] LOCKS = {"NONE", "LOCK_WHILE_HIGH (low signal)", "LOCK_UNTIL_RESULT",
        "LOCK_UNTIL_PULSE", "locked"};

    private ProviderModesFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        AEKey[] keys = new AEKey[5];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new BigWorld.Key("modes" + i, i < 3 ? BigWorld.ITEMS : BigWorld.FLUIDS, null, 0, 0);
            KeyIndex.GLOBAL.idOf(keys[i]);
        }
        int[] seen = new int[4];
        long seed = Long.getLong("aco.bigSeed", 20_261_221L);
        Random random = new Random(seed);
        for (int w = 0; w < WORLDS; w++) {
            long world = random.nextLong();
            CopyInputs copy = inputs(new Random(world), keys);
            long copies = 1L + random.nextInt(random.nextBoolean() ? 12 : 3_000);
            randomWorld("world " + w + " (seed " + world + ")", () -> world(new Random(~world), copy, keys), copy, copies,
                    seen);
        }
        check(seen[0] > 200 && seen[1] > 200 && seen[2] > 200 && seen[3] > 200, "the worlds cover blocking mode, a lock "
                + "on push, an assembler accepting plans and a busy one: " + java.util.Arrays.toString(seen));
        sharedInventoryInBlockingMode(keys);
        assemblerChangesItsAnswer(keys);
        foreignMachineCounterexample(keys);
        System.out.println("Provider modes fixture passed (seed " + seed + ", " + WORLDS + " worlds equal to AE2's push "
                + "per copy: " + seen[0] + " in blocking mode, " + seen[1] + " locking on a push, " + seen[2]
                + " with an assembler accepting plans, " + seen[3] + " with a busy one; two faces into one inventory "
                + "in blocking mode; an assembler's new answer resolved again; a foreign machine keeps AE2's push)");
    }

    private static CopyInputs inputs(Random random, AEKey[] keys) {
        CopyInputs copy = new CopyInputs();
        int count = 1 + random.nextInt(3);
        for (int i = 0; i < count; i++) {
            int k = random.nextInt(keys.length);
            copy.add(keys[k], k < 3 ? 1 + random.nextInt(8) : 250L * (1 + random.nextInt(4)));
        }
        return copy;
    }

    /** A provider with one to six faces in random modes, the same for the same random. */
    private static BulkWorld.Port world(Random random, CopyInputs copy, AEKey[] keys) {
        BulkWorld.Port port = new BulkWorld.Port();
        port.rotation = random.nextInt(9);
        port.blocking = random.nextInt(3) == 0;
        int lock = random.nextInt(LOCKS.length);
        port.lockAfterPush = lock == 2 || lock == 3;
        port.locked = lock == 4;
        port.patternInputs = keys(copy);
        Object2LongOpenHashMap<Object> shared = new Object2LongOpenHashMap<>();
        int faces = 1 + random.nextInt(6);
        for (int f = 0; f < faces; f++) {
            BulkWorld.Target target = target(random, copy, shared);
            if (port.blocking && random.nextInt(4) == 0) {
                target.held.put(copy.key(0), 1L);
            }
            switch (random.nextInt(5)) {
                case 0 -> port.add(new BulkWorld.Machine(() -> true, false), target);
                case 1 -> port.add(new BulkWorld.Machine(() -> false, false), target);
                default -> port.add(target);
            }
        }
        return port;
    }

    private static Set<AEKey> keys(CopyInputs copy) {
        Set<AEKey> keys = new HashSet<>();
        for (int i = 0; i < copy.size(); i++) {
            keys.add(copy.key(i));
        }
        return keys;
    }

    private static BulkWorld.Target target(Random random, CopyInputs copy, Object2LongOpenHashMap<Object> shared) {
        boolean intoShared = random.nextInt(4) == 0;
        BulkWorld.Target target = intoShared ? new BulkWorld.Target(true, shared) : new BulkWorld.Target(random.nextBoolean());
        for (int i = 0; i < copy.size(); i++) {
            Object slot = target.slot(copy.key(i));
            long amount = copy.amount(i);
            long room = switch (random.nextInt(5)) {
                case 0 -> 0L;
                case 1 -> BulkWorld.INFINITE;
                case 2 -> amount * random.nextInt(400);
                default -> random.nextInt(5_000);
            };
            target.room(slot, Math.max(room, target.room.getLong(slot)));
        }
        return target;
    }

    private static void randomWorld(String name, Supplier<BulkWorld.Port> world, CopyInputs copy, long copies, int[] seen) {
        BulkWorld.Port bulk = world.get();
        BulkWorld.Port ae2 = world.get();
        count(bulk, seen);
        if (!bulk.aco$bulkReady(null, 1L)) {
            check(bulk.aco$bulkTargets(1L).count() == 0, name + ": only a provider with no target left keeps AE2's push");
            return;
        }
        long pushed = new ProviderBulk(copy).push(bulk, copies, 1L);
        KeyCounter[] slots = slots(copy);
        long reference = 0;
        while (reference < copies && ae2.pushPattern(null, slots)) {
            reference++;
        }
        same(name, bulk, ae2, pushed, reference);
    }

    private static void count(BulkWorld.Port port, int[] seen) {
        seen[0] += port.blocking ? 1 : 0;
        seen[1] += port.lockAfterPush ? 1 : 0;
        boolean accepting = false;
        boolean busy = false;
        for (BulkWorld.Machine machine : port.machines) {
            accepting |= machine != null && machine.acceptsPlans();
            busy |= machine != null && !machine.acceptsPlans();
        }
        seen[2] += accepting ? 1 : 0;
        seen[3] += busy ? 1 : 0;
    }

    private static void same(String name, BulkWorld.Port bulk, BulkWorld.Port ae2, long pushed, long reference) {
        check(pushed == reference, name + ": " + pushed + " copies pushed, AE2 pushes " + reference);
        for (int t = 0; t < bulk.targets.size(); t++) {
            check(bulk.targets.get(t).held.equals(ae2.targets.get(t).held), name + ": target " + t + " holds "
                    + bulk.targets.get(t).held + ", AE2's " + ae2.targets.get(t).held);
        }
        check(bulk.sendList.equals(ae2.sendList), name + ": the send list " + bulk.sendList + ", AE2's " + ae2.sendList);
        check(bulk.sendDirection == ae2.sendDirection, name + ": send direction " + bulk.sendDirection + ", AE2's "
                + ae2.sendDirection);
        check(bulk.rotation == ae2.rotation, name + ": round robin index " + bulk.rotation + ", AE2's " + ae2.rotation);
        check(bulk.locked == ae2.locked, name + ": locked " + bulk.locked + ", AE2's " + ae2.locked);
        check(bulk.successes > 0 == ae2.successes > 0, name + ": onPushPatternSuccess called " + bulk.successes
                + " times, AE2 " + ae2.successes);
    }

    private static KeyCounter[] slots(CopyInputs copy) {
        KeyCounter[] slots = new KeyCounter[copy.size()];
        for (int i = 0; i < copy.size(); i++) {
            slots[i] = new KeyCounter();
            slots[i].add(copy.key(i), copy.amount(i));
        }
        return slots;
    }

    /**
     * Blocking mode, two faces into one inventory: the first copy goes into it through the first face, and then the
     * second face sees the pattern input too. Asked before each copy, as AE2 asks, it is passed over.
     */
    private static void sharedInventoryInBlockingMode(AEKey[] keys) {
        CopyInputs copy = new CopyInputs();
        copy.add(keys[0], 2);
        Supplier<BulkWorld.Port> world = () -> {
            BulkWorld.Port port = new BulkWorld.Port();
            port.blocking = true;
            port.patternInputs = Set.of(keys[0]);
            Object2LongOpenHashMap<Object> room = new Object2LongOpenHashMap<>();
            room.put(keys[0], 1_000L);
            Object2LongOpenHashMap<AEKey> content = new Object2LongOpenHashMap<>();
            port.add(new BulkWorld.Target(false, room, content)).add(new BulkWorld.Target(false, room, content))
                    .add(new BulkWorld.Target(false).room(keys[0], 1_000L));
            return port;
        };
        BulkWorld.Port bulk = world.get();
        BulkWorld.Port ae2 = world.get();
        long pushed = new ProviderBulk(copy).push(bulk, 10, 1L);
        long reference = 0;
        while (reference < 10 && ae2.pushPattern(null, slots(copy))) {
            reference++;
        }
        check(pushed == 2 && reference == 2, "three faces in blocking mode, two into one inventory, take two copies: "
                + pushed + ", AE2 " + reference);
        same("two faces into one inventory", bulk, ae2, pushed, reference);
        check(bulk.aco$bulkHolds(bulk.targets.get(1)), "the second face holds the input the first face put in");
    }

    /** An assembler that stops accepting plans between two pushes of one tick: the targets are resolved again. */
    private static void assemblerChangesItsAnswer(AEKey[] keys) {
        CopyInputs copy = new CopyInputs();
        copy.add(keys[1], 1);
        boolean[] accepting = {true};
        BulkWorld.Port port = new BulkWorld.Port()
                .add(new BulkWorld.Machine(() -> accepting[0], false), new BulkWorld.Target(false).room(keys[1], 100))
                .add(new BulkWorld.Target(false).room(keys[1], 100));
        ProviderBulk bulk = new ProviderBulk(copy);
        check(bulk.push(port, 4, 5L) == 4 && port.targets.get(0).held.isEmpty(),
                "an assembler accepting plans is passed over for a processing pattern");
        accepting[0] = false;
        check(bulk.push(port, 4, 5L) == 4 && port.resolutions == 2 && port.targets.get(0).held.getLong(keys[1]) > 0,
                "once busy, its inventory is a target in the same tick, as AE2's push finds it");
    }

    /**
     * The counterexample: a machine that accepts plans once the other face holds something (a multiblock's controller
     * and its input hatch). AE2 gives it the third copy on; a bulk push that asked it once, before the first copy, deals
     * every copy to the two faces. Such a machine keeps the provider on AE2's push per copy.
     */
    private static void foreignMachineCounterexample(AEKey[] keys) {
        CopyInputs copy = new CopyInputs();
        copy.add(keys[2], 1);
        Supplier<BulkWorld.Port> world = () -> {
            BulkWorld.Target hatch = new BulkWorld.Target(false).room(keys[2], 100);
            return new BulkWorld.Port()
                    .add(new BulkWorld.Machine(() -> !hatch.held.isEmpty(), true),
                            new BulkWorld.Target(false).room(keys[2], 100))
                    .add(hatch);
        };
        BulkWorld.Port naive = world.get();
        naive.trustMachines = true;
        BulkWorld.Port ae2 = world.get();
        long pushed = new ProviderBulk(copy).push(naive, 6, 1L);
        long reference = 0;
        while (reference < 6 && ae2.pushPattern(null, slots(copy))) {
            reference++;
        }
        check(pushed == 6 && reference == 6 && naive.machines.get(0).copies == 0 && ae2.machines.get(0).copies == 4,
                "AE2 gives the machine 4 of 6 copies, a bulk push asking it once gives it none: "
                        + ae2.machines.get(0).copies + " against " + naive.machines.get(0).copies);
        BulkWorld.Port guarded = world.get();
        check(!guarded.aco$bulkReady(null, 1L) && guarded.cache.hasForeignMachine(),
                "a machine other than AE2's assembler keeps the provider on AE2's push per copy");
    }
}
