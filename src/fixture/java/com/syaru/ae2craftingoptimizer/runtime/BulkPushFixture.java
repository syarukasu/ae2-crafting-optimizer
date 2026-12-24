package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderBulk;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.Items;

/**
 * Bulk pushes into a pattern provider ({@link ProviderBulk}) against AE2's own push, called once per
 * copy. Into one target a bulk push leaves exactly what the copies of AE2's push leave: the copies taken,
 * every key in the target, the remainder of the last copy in the send list; also when keys of one type
 * share the target's space, with a fraction of AE2's insertions. Over several targets every copy counted
 * is in a target or the send list, and the copies are dealt over the targets as AE2's push deals them, round
 * robin and send direction included ({@link FaceDealCases}). A busy provider is not asked at all, and a provider's
 * targets are resolved once per tick.
 */
public final class BulkPushFixture {
    private static final int CASES = 4_000;
    private static final long REFERENCE_COPIES = 40_000L;

    private BulkPushFixture() {
    }

    public static void main(String[] args) {
        long seed = Long.getLong("aco.bigSeed", 20_261_209L);
        Random random = new Random(seed);
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        AEKey[] items = keys("item", BigWorld.ITEMS, 6);
        // Real items batch beside the keys of their type by whole free stacks (CopyInputs.jointCopies).
        items[3] = AEItemKey.of(Items.STONE);
        items[4] = AEItemKey.of(Items.IRON_INGOT);
        items[5] = AEItemKey.of(Items.ENDER_PEARL);
        AEKey[] fluids = keys("fluid", BigWorld.FLUIDS, 3);
        long[] calls = equalsAe2OnOneTarget(random, items, fluids);
        // 3.0.2 Part B: a target with room per key declares it, so it batches again (#278 had put it one copy at a time).
        check(calls[0] < 200_000L, "bulk pushes call the targets about as often as before #278 (about 45,000), not 40 times "
                + "that: " + calls[0]);
        independentBuffer(fluids);
        severalTargets(items, fluids);
        long[] faces = FaceDealCases.run(random, items, fluids);
        busyAndTickCache(items);
        System.out.println("Bulk push fixture passed (seed " + seed + ", " + CASES + " cases equal to AE2's push per copy; "
                + calls[0] + " target calls against AE2's " + calls[1] + "; over several targets equal to AE2's deal, "
                + faces[0] + " target calls against AE2's " + faces[1] + "; targets resolved once per tick)");
    }

    private static AEKey[] keys(String name, appeng.api.stacks.AEKeyType type, int count) {
        AEKey[] keys = new AEKey[count];
        for (int i = 0; i < count; i++) {
            keys[i] = new BigWorld.Key(name + i, type, null, 0, 0);
            KeyIndex.GLOBAL.idOf(keys[i]);
        }
        return keys;
    }

    private static CopyInputs inputs(Random random, AEKey[] items, AEKey[] fluids) {
        CopyInputs copy = new CopyInputs();
        int count = 1 + random.nextInt(4);
        for (int i = 0; i < count; i++) {
            boolean fluid = random.nextInt(4) == 0;
            AEKey key = fluid ? fluids[random.nextInt(fluids.length)] : items[random.nextInt(items.length)];
            copy.add(key, fluid ? 250L * (1 + random.nextInt(8)) : 1 + random.nextInt(random.nextBoolean() ? 4 : 400));
        }
        return copy;
    }

    private static KeyCounter[] counters(CopyInputs copy) {
        KeyCounter[] slots = new KeyCounter[copy.size()];
        for (int i = 0; i < copy.size(); i++) {
            slots[i] = new KeyCounter();
            slots[i].add(copy.key(i), copy.amount(i));
        }
        return slots;
    }

    private static BulkWorld.Target target(Random random, CopyInputs copy) {
        BulkWorld.Target target = new BulkWorld.Target(random.nextBoolean());
        for (int i = 0; i < copy.size(); i++) {
            Object slot = target.slot(copy.key(i));
            long amount = copy.amount(i);
            long room = switch (random.nextInt(6)) {
                case 0 -> 0L;
                case 1 -> BulkWorld.INFINITE;
                case 2 -> amount * random.nextInt(2_000);
                case 3 -> random.nextInt(50);
                default -> random.nextInt(1_000_000);
            };
            target.room(slot, Math.max(room, target.room.getLong(slot)));
        }
        return target;
    }

    /** One target: a bulk push equals AE2's push per copy, copy for copy and key for key. */
    private static long[] equalsAe2OnOneTarget(Random random, AEKey[] items, AEKey[] fluids) {
        long ours = 0;
        long theirs = 0;
        for (int c = 0; c < CASES; c++) {
            CopyInputs copy = inputs(random, items, fluids);
            BulkWorld.Port bulk = new BulkWorld.Port().add(target(random, copy));
            BulkWorld.Port ae2 = bulk.copy();
            long copies = 1 + (long) random.nextInt((int) REFERENCE_COPIES);
            long pushed = new ProviderBulk(copy).push(bulk, copies, 1L);
            long reference = 0;
            KeyCounter[] slots = counters(copy);
            while (reference < copies && ae2.pushPattern(null, slots)) {
                reference++;
            }
            String where = "case " + c + " " + describe(copy) + " shared=" + bulk.targets.get(0).shared;
            check(pushed == reference, where + ": " + pushed + " copies pushed, AE2 pushes " + reference);
            check(bulk.targets.get(0).held.equals(ae2.targets.get(0).held), where + ": the target holds what AE2's would");
            check(bulk.sendList.equals(ae2.sendList), where + ": the send list holds what AE2's would "
                    + bulk.sendList + " vs " + ae2.sendList);
            check(pushed == 0 ? bulk.bulkPushes == 0 : bulk.bulkPushes == 1, where + ": one push ends, once");
            ours += bulk.inserts();
            theirs += ae2.inserts();
        }
        return new long[] {ours, theirs};
    }

    /** A buffer declaring independent room per key: 500,000 copies of two fluids in a handful of calls. */
    private static void independentBuffer(AEKey[] fluids) {
        CopyInputs copy = new CopyInputs();
        copy.add(fluids[0], 100);
        copy.add(fluids[1], 250);
        BulkWorld.Target buffer = new BulkWorld.Target(false).room(fluids[0], 100L * 500_000L)
                .room(fluids[1], 250L * 500_000L);
        BulkWorld.Port port = new BulkWorld.Port().add(buffer);
        long pushed = new ProviderBulk(copy).push(port, 500_000L, 1L);
        check(pushed == 500_000L && port.sendList.isEmpty(), "the buffer takes all 500,000 copies: " + pushed);
        check(buffer.simulates + buffer.modulates < 50, "the buffer takes them in under 50 calls: "
                + (buffer.simulates + buffer.modulates));
    }

    private static String describe(CopyInputs copy) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < copy.size(); i++) {
            parts.add(copy.key(i) + "x" + copy.amount(i));
        }
        return parts.toString();
    }

    /** Several targets: conservation, even shares, a send list under one copy. */
    private static void severalTargets(AEKey[] items, AEKey[] fluids) {
        CopyInputs copy = new CopyInputs();
        copy.add(items[0], 2);
        copy.add(items[1], 3);
        copy.add(fluids[0], 1000);
        BulkWorld.Port port = new BulkWorld.Port();
        for (int i = 0; i < 3; i++) {
            port.add(new BulkWorld.Target(true).room(items[0].getType(), BulkWorld.INFINITE)
                    .room(fluids[0].getType(), BulkWorld.INFINITE));
        }
        ProviderBulk bulk = new ProviderBulk(copy);
        check(bulk.push(port, 300, 1L) == 300, "three free targets take 300 copies");
        for (BulkWorld.Target target : port.targets) {
            check(target.held.getLong(items[0]) == 200 && target.held.getLong(fluids[0]) == 100_000,
                    "each takes an even share of 100 copies: " + target.held);
        }
        check(port.rotation == 3, "the round robin moves on past the last target pushed: " + port.rotation);
        BulkWorld.Port mixed = new BulkWorld.Port()
                .add(new BulkWorld.Target(false).room(items[0], 0).room(items[1], 0).room(fluids[0], 0))
                .add(new BulkWorld.Target(true).room(items[0].getType(), 501).room(fluids[0].getType(), 1_000_000))
                .add(new BulkWorld.Target(false).room(items[0], 41).room(items[1], 1_000).room(fluids[0], 30_500));
        BulkWorld.Port ae2 = mixed.copy();
        long pushed = bulk.push(mixed, 1_000_000, 1L);
        long sent = 0;
        for (int i = 0; i < copy.size(); i++) {
            check(mixed.held(copy.key(i)) == pushed * copy.amount(i), "every key of every copy pushed is held or sent: "
                    + copy.key(i));
            sent += mixed.sendList.getLong(copy.key(i));
        }
        check(sent < 2 + 3 + 1000, "the send list holds less than one copy: " + mixed.sendList);
        long reference = 0;
        KeyCounter[] slots = counters(copy);
        while (reference < 1_000_000 && ae2.pushPattern(null, slots)) {
            reference++;
        }
        // Before 3.0.2's round robin batch this asked for 120 copies (the shared target's 100 first, then the third's
        // 20); AE2 alternates the two and stops at the third target's partial copy.
        check(pushed == reference && mixed.sendList.equals(ae2.sendList), "the copies and the send list are AE2's: "
                + pushed + " against " + reference);
        BulkWorld.Port full = new BulkWorld.Port().add(new BulkWorld.Target(false));
        check(bulk.push(full, 1_000, 2L) == 0 && full.sendList.isEmpty() && full.bulkPushes == 0,
                "a full provider takes nothing, queues nothing and is left as it was");
    }

    /** A busy provider is not asked; targets are resolved once per tick. */
    private static void busyAndTickCache(AEKey[] items) {
        CopyInputs copy = new CopyInputs();
        copy.add(items[2], 1);
        BulkWorld.Target target = new BulkWorld.Target(false).room(items[2], 10);
        BulkWorld.Port port = new BulkWorld.Port().add(target);
        ProviderBulk bulk = new ProviderBulk(copy);
        check(bulk.push(port, 4, 7L) == 4 && bulk.push(port, 4, 7L) == 4 && port.resolutions == 1,
                "two pushes in one tick resolve the targets once");
        check(bulk.push(port, 4, 8L) == 2 && port.resolutions == 2, "the next tick resolves them again (2 of 10 left)");
        port.sendList.put(items[2], 1);
        long calls = target.simulates + target.modulates;
        check(bulk.push(port, 4, 8L) == 0 && target.simulates + target.modulates == calls,
                "a busy provider is not asked at all");
    }
}
