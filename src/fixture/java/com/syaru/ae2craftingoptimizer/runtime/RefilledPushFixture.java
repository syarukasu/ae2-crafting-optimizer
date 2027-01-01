package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderBulk;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.Random;

/**
 * One provider filled tick after tick while its machines use what they hold: a full machine is asked first for the key it
 * took none of last, one just filled is asked for the key that filled it. In random worlds of one to six machines, some of
 * them sharing room, with one to three patterns taking turns and machines that stand still, run or run dry, every tick ends
 * as AE2's push per copy ends: the copies, each machine's contents, the send list, its direction and the round robin index.
 */
public final class RefilledPushFixture {
    private static final int WORLDS = 1_500;
    private static final int TICKS = 25;

    private RefilledPushFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        AEKey[] keys = new AEKey[6];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new BigWorld.Key("refilled" + i, i < 4 ? BigWorld.ITEMS : BigWorld.FLUIDS, null, 0, 0);
            KeyIndex.GLOBAL.idOf(keys[i]);
        }
        long seed = Long.getLong("aco.bigSeed", 20_270_101L);
        Random random = new Random(seed);
        long[] seen = new long[4];
        for (int w = 0; w < WORLDS; w++) {
            world("world " + w, new Random(random.nextLong()), keys, seen);
        }
        check(seen[1] > WORLDS && seen[2] < seen[3] / 4L, "full machines met, in fewer questions than AE2 asks: "
                + java.util.Arrays.toString(seen));
        System.out.println("Refilled push fixture passed (seed " + seed + ", " + WORLDS + " worlds of " + TICKS + " ticks equal "
                + "to AE2's push per copy: " + seen[0] + " copies, " + seen[1] + " pushes into full machines; " + seen[2]
                + " target calls against AE2's " + seen[3] + ")");
    }

    private static void world(String name, Random random, AEKey[] keys, long[] seen) {
        CopyInputs[] patterns = new CopyInputs[1 + random.nextInt(3)];
        for (int i = 0; i < patterns.length; i++) {
            patterns[i] = pattern(random, keys);
        }
        BulkWorld.Port bulk = new BulkWorld.Port();
        Object2LongOpenHashMap<Object> common = new Object2LongOpenHashMap<>();
        int faces = 1 + random.nextInt(6);
        long[] pace = new long[faces];
        for (int f = 0; f < faces; f++) {
            boolean joined = random.nextInt(5) == 0;
            BulkWorld.Target target = joined ? new BulkWorld.Target(true, common) : new BulkWorld.Target(random.nextBoolean());
            for (AEKey key : keys) {
                target.room(target.slot(key), random.nextInt(4) == 0 ? 0L : 1L + random.nextInt(3_000));
            }
            bulk.add(target);
            pace[f] = random.nextInt(3) == 0 ? 0L : random.nextInt(400);
        }
        bulk.rotation = random.nextInt(9);
        BulkWorld.Port ae2 = bulk.copy();
        for (int tick = 1; tick <= TICKS; tick++) {
            long use = random.nextLong();
            uses(bulk, pace, new Random(use));
            uses(ae2, pace, new Random(use));
            CopyInputs pattern = patterns[random.nextInt(patterns.length)];
            long copies = 1L + random.nextInt(random.nextBoolean() ? 6 : 900);
            long pushed = new ProviderBulk(pattern).push(bulk, copies, tick);
            long taken = 0L;
            while (taken < copies && ae2.pushPattern(null, counters(pattern))) {
                taken++;
            }
            same(name + " tick " + tick, bulk, ae2, pushed, taken);
            seen[0] += pushed;
            seen[1] += pushed == 0L ? 1L : 0L;
            bulk.sendList.clear();
            ae2.sendList.clear();
            bulk.sendDirection = null;
            ae2.sendDirection = null;
        }
        seen[2] += bulk.inserts();
        seen[3] += ae2.inserts();
    }

    private static void same(String where, BulkWorld.Port bulk, BulkWorld.Port ae2, long pushed, long taken) {
        check(pushed == taken, where + ": " + pushed + " copies, AE2 pushes " + taken);
        for (int i = 0; i < bulk.targets.size(); i++) {
            check(bulk.targets.get(i).held.equals(ae2.targets.get(i).held), where + ": machine " + i);
        }
        check(bulk.sendList.equals(ae2.sendList) && bulk.sendDirection == ae2.sendDirection, where + ": the send list");
        check(bulk.rotation == ae2.rotation, where + ": round robin " + bulk.rotation + ", AE2's " + ae2.rotation);
    }

    /** Each machine uses some of what it holds, at its own pace; one at none stands still. */
    private static void uses(BulkWorld.Port port, long[] pace, Random random) {
        for (int i = 0; i < pace.length; i++) {
            BulkWorld.Target target = port.targets.get(i);
            for (AEKey key : target.held.keySet().stream().sorted(java.util.Comparator.comparing(AEKey::toString)).toList()) {
                long used = Math.min(target.held.getLong(key), pace[i] == 0L ? 0L : random.nextInt((int) pace[i] + 1));
                target.held.addTo(key, -used);
                target.room.addTo(target.slot(key), used);
            }
        }
    }

    private static CopyInputs pattern(Random random, AEKey[] keys) {
        CopyInputs copy = new CopyInputs();
        int first = random.nextInt(keys.length);
        int count = 1 + random.nextInt(3);
        for (int i = 0; i < count; i++) {
            copy.add(keys[(first + i) % keys.length], 1L + random.nextInt(random.nextBoolean() ? 3 : 40));
        }
        return copy;
    }

    private static KeyCounter[] counters(CopyInputs copy) {
        KeyCounter[] counters = new KeyCounter[copy.size()];
        for (int i = 0; i < counters.length; i++) {
            counters[i] = new KeyCounter();
            counters[i].add(copy.key(i), copy.amount(i));
        }
        return counters;
    }
}
