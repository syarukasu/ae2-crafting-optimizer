package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderBulk;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Bulk pushes over several targets of one provider ({@link ProviderBulk}, {@code FaceRounds}) against AE2's push
 * called once per copy ({@link BulkWorld.Port#pushPattern}): every target holds what AE2's would, the send list,
 * the send direction and the round robin index (its value, not only modulo the targets) are AE2's, and so is the
 * count of copies. Ten copies over three free targets go 4, 3, 3; over room for 100, 1 and 100 copies they go 5, 1,
 * 4; targets that share one room (faces into one storage) never take more than it holds; a target that takes some of
 * every key but not a whole copy gets AE2's partial copy and ends the push; and random worlds of two to six targets.
 */
final class FaceDealCases {
    private static final int WORLDS = 2_000;

    private FaceDealCases() {
    }

    /** Runs the cases; the target calls of the bulk pushes and of AE2's pushes. */
    static long[] run(Random random, AEKey[] items, AEKey[] fluids) {
        long[] calls = new long[2];
        CopyInputs one = new CopyInputs();
        one.add(items[0], 1);
        deal("10 copies over three free targets", () -> free(0, items[0], 3), one, 10, new long[] {4, 3, 3}, calls);
        deal("room 100, 1, 100", () -> port(0, items[0], 100, 1, 100), one, 10, new long[] {5, 1, 4}, calls);
        deal("from round robin index 4", () -> free(4, items[0], 3), one, 10, new long[] {3, 4, 3}, calls);
        deal("three faces into one room of 9", () -> sharedRoom(items[0], 9), one, 10, new long[] {3, 3, 3}, calls);
        CopyInputs pair = new CopyInputs();
        pair.add(items[1], 2);
        pair.add(fluids[0], 1000);
        deal("a part of a copy where a whole one does not fit", () -> partial(items[1], fluids[0]), pair, 20, null, calls);
        for (int w = 0; w < WORLDS; w++) {
            long seed = random.nextLong();
            CopyInputs copy = inputs(new Random(seed), items, fluids);
            long copies = 1L + random.nextInt(random.nextBoolean() ? 40 : 5_000);
            deal("world " + w + " (seed " + seed + ")", () -> world(new Random(~seed), copy), copy, copies, null, calls);
        }
        check(calls[0] * 10 < calls[1], "the bulk pushes call the targets a fraction as often as AE2's push per copy: "
                + calls[0] + " against " + calls[1]);
        return calls;
    }

    private static void deal(String name, Supplier<BulkWorld.Port> world, CopyInputs copy, long copies, long[] shares,
            long[] calls) {
        BulkWorld.Port bulk = world.get();
        BulkWorld.Port ae2 = world.get();
        long pushed = new ProviderBulk(copy).push(bulk, copies, 1L);
        KeyCounter[] slots = slots(copy);
        long reference = 0;
        while (reference < copies && ae2.pushPattern(null, slots)) {
            reference++;
        }
        check(pushed == reference, name + ": " + pushed + " copies pushed, AE2 pushes " + reference);
        for (int t = 0; t < bulk.targets.size(); t++) {
            check(bulk.targets.get(t).held.equals(ae2.targets.get(t).held), name + ": target " + t + " holds "
                    + bulk.targets.get(t).held + ", AE2's " + ae2.targets.get(t).held);
            if (shares != null) {
                check(bulk.targets.get(t).held.getLong(copy.key(0)) == shares[t] * copy.amount(0),
                        name + ": target " + t + " takes " + shares[t] + " copies");
            }
        }
        check(bulk.sendList.equals(ae2.sendList), name + ": the send list " + bulk.sendList + ", AE2's " + ae2.sendList);
        check(bulk.sendDirection == ae2.sendDirection, name + ": send direction " + bulk.sendDirection + ", AE2's "
                + ae2.sendDirection);
        check(bulk.rotation == ae2.rotation, name + ": round robin index " + bulk.rotation + ", AE2's " + ae2.rotation);
        calls[0] += bulk.inserts();
        calls[1] += ae2.inserts();
    }

    private static KeyCounter[] slots(CopyInputs copy) {
        KeyCounter[] slots = new KeyCounter[copy.size()];
        for (int i = 0; i < copy.size(); i++) {
            slots[i] = new KeyCounter();
            slots[i].add(copy.key(i), copy.amount(i));
        }
        return slots;
    }

    private static BulkWorld.Port free(int rotation, AEKey key, int targets) {
        long[] rooms = new long[targets];
        java.util.Arrays.fill(rooms, BulkWorld.INFINITE);
        return port(rotation, key, rooms);
    }

    private static BulkWorld.Port port(int rotation, AEKey key, long... rooms) {
        BulkWorld.Port port = new BulkWorld.Port();
        port.rotation = rotation;
        for (long room : rooms) {
            port.add(new BulkWorld.Target(false).room(key, room));
        }
        return port;
    }

    /** Fluid room for 3.5, 2.5 and 1 copies beside free item room, from index 1: AE2 ends on a part of a copy. */
    private static BulkWorld.Port partial(AEKey item, AEKey fluid) {
        BulkWorld.Port port = new BulkWorld.Port();
        port.rotation = 1;
        for (long room : new long[] {3500, 2500, 1000}) {
            port.add(new BulkWorld.Target(false).room(item, BulkWorld.INFINITE).room(fluid, room));
        }
        return port;
    }

    private static BulkWorld.Port sharedRoom(AEKey key, long room) {
        Object2LongOpenHashMap<Object> shared = new Object2LongOpenHashMap<>();
        shared.put(key, room);
        BulkWorld.Port port = new BulkWorld.Port();
        for (int t = 0; t < 3; t++) {
            port.add(new BulkWorld.Target(false, shared));
        }
        return port;
    }

    private static CopyInputs inputs(Random random, AEKey[] items, AEKey[] fluids) {
        CopyInputs copy = new CopyInputs();
        int count = 1 + random.nextInt(3);
        for (int i = 0; i < count; i++) {
            boolean fluid = random.nextInt(4) == 0;
            AEKey key = fluid ? fluids[random.nextInt(fluids.length)] : items[random.nextInt(items.length)];
            copy.add(key, fluid ? 250L * (1 + random.nextInt(4)) : 1 + random.nextInt(random.nextBoolean() ? 3 : 70));
        }
        return copy;
    }

    /** Two to six targets, a quarter of them drawing on one shared room, from a random round robin index. */
    private static BulkWorld.Port world(Random random, CopyInputs copy) {
        BulkWorld.Port port = new BulkWorld.Port();
        port.rotation = random.nextInt(12);
        Object2LongOpenHashMap<Object> shared = new Object2LongOpenHashMap<>();
        int targets = 2 + random.nextInt(5);
        for (int t = 0; t < targets; t++) {
            boolean byType = random.nextBoolean();
            BulkWorld.Target target = random.nextInt(4) == 0 ? new BulkWorld.Target(byType, shared)
                    : new BulkWorld.Target(byType);
            for (int i = 0; i < copy.size(); i++) {
                Object slot = target.slot(copy.key(i));
                long room = room(random, copy.amount(i));
                target.room(slot, Math.max(room, target.room.getLong(slot)));
            }
            port.add(target);
        }
        return port;
    }

    private static long room(Random random, long amount) {
        return switch (random.nextInt(6)) {
            case 0 -> 0L;
            case 1 -> BulkWorld.INFINITE;
            case 2 -> amount * random.nextInt(300);
            case 3 -> random.nextInt(50);
            default -> random.nextInt(20_000);
        };
    }
}
