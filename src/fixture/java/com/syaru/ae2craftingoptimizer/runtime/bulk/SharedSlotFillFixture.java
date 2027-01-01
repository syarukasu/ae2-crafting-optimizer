package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRooms;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRoomsCases;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.items.IItemHandler;

/**
 * Bulk pushes ({@link ProviderBulk}, {@link TargetFill}) into targets whose space is in slots and tanks, as a
 * machine's inventory is: each item slot holds one key up to the item's stack size (or a lower slot limit),
 * each tank one fluid. A simulation sees each key alone, so two keys of one type may each see the same free
 * slot. A bulk push then never queues more than AE2's push per copy would: one empty slot and two items, or one
 * empty tank and two fluids, take one copy and queue its remainder, as AE2's push does; free slots enough for
 * every key take whole batches without a remainder; a key alone of its type still batches its whole fit. Over
 * random slotted targets a bulk push leaves exactly what AE2's push per copy leaves. A machine with one slot for each
 * ingredient takes a first copy, then the rest at once on top of it.
 */
public final class SharedSlotFillFixture {
    private static final int CASES = 3_000;
    private static AEKey stone;
    private static AEKey iron;
    private static AEKey pearl;
    private static AEKey sword;
    private static AEKey water;
    private static AEKey lava;

    private SharedSlotFillFixture() {
    }

    public static void main(String[] args) {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        stone = AEItemKey.of(Items.STONE);
        iron = AEItemKey.of(Items.IRON_INGOT);
        pearl = AEItemKey.of(Items.ENDER_PEARL);
        sword = AEItemKey.of(Items.DIAMOND_SWORD);
        water = AEFluidKey.of(Fluids.WATER);
        lava = AEFluidKey.of(Fluids.LAVA);
        check(((AEItemKey) pearl).getMaxStackSize() == 16 && ((AEItemKey) sword).getMaxStackSize() == 1,
                "the stack sizes the cases rely on");
        oneSlotTwoItems();
        fourSlotsTwoItems();
        smallStacks();
        deepSlots();
        slotForEachItem();
        SlotRoomsCases.run();
        oneTankTwoFluids();
        ownTanksOneEmpty();
        exclusiveTanksBatch();
        lyingTanksFailClosed();
        storageSharesBytes();
        typesShareOneBudget();
        keyAloneOfItsType();
        long seed = Long.getLong("aco.bigSeed", 20_261_217L);
        randomSlotsEqualAe2(new Random(seed));
        randomMachinesEqualAe2(new Random(seed));
        System.out.println("Shared slot fill fixture passed (seed " + seed + "; one slot or tank shared by two keys "
                + "takes one copy as AE2's push does; free slots enough batch without a remainder; stack sizes 16 and "
                + "1; a key alone of its type batches its whole fit; " + CASES + " random slotted targets equal to "
                + "AE2's push per copy)");
    }

    /** 1 empty slot of 64, two items: one copy, its second key queued, as AE2's push per copy. */
    private static void oneSlotTwoItems() {
        CopyInputs copy = copy(stone, 1, iron, 1);
        Slots target = new Slots(1, 64, 0, 0);
        check(chunk(copy, target, 64, false) == 1L, "one empty slot, two items: a chunk of one copy");
        Push push = Push.of(copy, new Slots(1, 64, 0, 0), 64);
        check(push.pushed == 1L, "one empty slot, two items: one copy pushed, not " + push.pushed);
        check(push.port.queued() == 1L && push.port.sendList.getLong(iron) == 1L,
                "only the second key of that one copy is queued: " + push.port.sendList);
        push.equalsAe2("one empty slot, two items");
    }

    /** 4 empty slots of 64, two items: 128 copies, every key whole in its own slots, nothing queued. */
    private static void fourSlotsTwoItems() {
        CopyInputs copy = copy(stone, 1, iron, 1);
        check(chunk(copy, new Slots(4, 64, 0, 0), 500, false) == 128L, "four slots, two items: 128 at once");
        Push push = Push.of(copy, new Slots(4, 64, 0, 0), 500);
        check(push.pushed == 128L && push.port.sendList.isEmpty(), "four slots take 128 copies, nothing queued: "
                + push.pushed + " " + push.port.sendList);
        check(push.target.held(stone) == 128L && push.target.held(iron) == 128L, "each key in its two slots");
        push.equalsAe2("four slots, two items");
        Push three = Push.of(copy, new Slots(3, 64, 0, 0), 500);
        check(three.port.queued() <= 1L, "three slots, two items: at most one copy's key queued: "
                + three.port.sendList);
        three.equalsAe2("three slots, two items");
    }

    /** Slots that hold more than a stack (a stack size mod's, a drawer): each key still in slots of its own, none queued. */
    private static void deepSlots() {
        CopyInputs copy = copy(stone, 1, iron, 1);
        for (int slots = 2; slots <= 9; slots++) {
            Slots deep = new Slots(slots, 1_000, 0, 0);
            deep.deep = true;
            Push push = Push.of(copy, deep, 100_000);
            check(push.port.queued() <= 1L, slots + " slots of 1000: at most one copy's key queued: " + push.port.sendList);
            push.equalsAe2(slots + " slots of 1000");
            check(push.target.modulates < 12, slots + " slots of 1000: still in batches: " + push.target.modulates);
        }
    }

    /**
     * A machine: one slot for each ingredient, holding far more than a stack. No item finds a free slot for every share, but
     * each goes on top of what it has: a batch after the first copy, not a call for each copy.
     */
    private static void slotForEachItem() {
        CopyInputs copy = copy(stone, 1, iron, 3);
        for (boolean only : new boolean[] {true, false}) {
            Slots machine = Slots.machine(2, 1_000_000);
            machine.slotOnly[0] = only ? iron : null;
            machine.slotOnly[1] = only ? stone : null;
            Push push = Push.of(copy, machine, 300_000);
            String where = "a slot for each item" + (only ? "" : ", either in either");
            check(push.pushed == 300_000L && push.port.sendList.isEmpty(), where + ": all go in: " + push.pushed);
            check(push.target.modulates <= 6, where + ": a copy, then the rest at once: " + push.target.modulates);
            push.equalsAe2(where);
            Push full = Push.of(copy, machine, 500_000);
            check(full.port.queued() <= 3L, where + ": at most one copy's key queued: " + full.port.sendList);
            check(full.target.modulates <= 12, where + ": in batches to the end: " + full.target.modulates);
            full.equalsAe2(where + ", filled up");
        }
    }

    /** Ender pearls (16 a stack) and diamond swords (1 a stack) beside stone. */
    private static void smallStacks() {
        CopyInputs pearls = copy(pearl, 4, stone, 1);
        check(chunk(pearls, new Slots(4, 64, 0, 0), 500, false) == 8L,
                "four slots, pearls by 4 and stone: two slots of 16 pearls each, 8 copies");
        Push push = Push.of(pearls, new Slots(4, 64, 0, 0), 500);
        check(push.port.queued() <= 4L, "pearls: at most one copy's key queued: " + push.port.sendList);
        push.equalsAe2("pearls and stone");
        CopyInputs swords = copy(sword, 1, stone, 1);
        check(chunk(swords, new Slots(6, 64, 0, 0), 500, false) == 3L, "six slots, swords: three swords");
        Push swordPush = Push.of(swords, new Slots(6, 64, 0, 0), 500);
        check(swordPush.port.queued() <= 1L, "swords: at most one copy's key queued: " + swordPush.port.sendList);
        swordPush.equalsAe2("swords and stone");
        Push limited = Push.of(copy(stone, 1, iron, 1), new Slots(5, 16, 0, 0), 500);
        check(limited.port.queued() <= 1L, "slots limited to 16: at most one copy's key queued");
        limited.equalsAe2("slots limited to 16");
    }

    /** 1 empty tank, two fluids: one copy, the second fluid queued, as AE2's push per copy. */
    private static void oneTankTwoFluids() {
        CopyInputs copy = copy(water, 1_000, lava, 1_000);
        check(chunk(copy, new Slots(0, 0, 1, 16_000), 64, false) == 1L, "one tank, two fluids: one copy");
        Push push = Push.of(copy, new Slots(0, 0, 1, 16_000), 64);
        check(push.pushed == 1L && push.port.sendList.getLong(lava) == 1_000L && push.port.queued() == 1_000L,
                "one tank, two fluids: one copy, its lava queued: " + push.pushed + " " + push.port.sendList);
        push.equalsAe2("one tank, two fluids");
        Push two = Push.of(copy, new Slots(0, 0, 2, 16_000), 64);
        check(two.pushed == 16L && two.port.sendList.isEmpty(), "two tanks, two fluids: 16 copies, nothing queued: "
                + two.pushed + " " + two.port.sendList);
        check(two.target.modulates < 2 * 16, "two tanks: one copy first, then batches, fewer inserts than per copy: "
                + two.target.modulates);
        two.equalsAe2("two tanks, two fluids");
        for (int tanks = 3; tanks <= 6; tanks++) {
            Push many = Push.of(copy, new Slots(0, 0, tanks, 16_000), 500);
            check(many.port.queued() <= 1_000L, tanks + " tanks, two fluids: at most one copy's fluid queued: "
                    + many.pushed + " " + many.port.sendList);
            check(many.target.modulates < 2 * many.pushed, tanks + " tanks: batches after the first copy: "
                    + many.target.modulates + " inserts for " + many.pushed);
            many.equalsAe2(tanks + " tanks, two fluids");
        }
        Slots probed = new Slots(0, 0, 2, 16_000);
        probed.insert(water, 1_000, Actionable.MODULATE);
        probed.insert(lava, 1_000, Actionable.MODULATE);
        check(chunk(copy, probed, 64, false) == 1L && chunk(copy, probed, 64, true) == 1L,
                "read tanks: the first copy goes alone to be checked, seated or not");
        Push read = Push.of(copy, probed, 64);
        check(read.pushed == 15L && read.port.sendList.isEmpty() && read.target.modulates <= 2 * 3,
                "each fluid in its own tank: the checked copy, then one batch of the other 14, then nothing fits: "
                        + read.pushed + " in " + read.target.modulates + " inserts");
        read.equalsAe2("two read tanks, each holding its fluid");
    }

    /**
     * Two fluids, each in a tank of its own with room for 10 copies, and one empty tank either can take: AE2's push per
     * copy takes 11 copies and queues one copy's lava. A growing batch (1, 2, 4, then 8 copies) would put 8 copies of
     * water in at once, spill 500 into the empty tank and queue 500 of lava (3.0.2fix item 2). With the tanks read
     * (3.0.2 Part B), each fluid's own room is 10 copies and the empty tank is shared: the first copy goes alone and is
     * checked, the other 9 go in one batch, then one copy goes into the shared tank and queues its lava, as AE2's.
     */
    private static void ownTanksOneEmpty() {
        CopyInputs copy = copy(water, 100, lava, 100);
        Slots target = new Slots(0, 0, 3, 16_000);
        target.tankKey[0] = water;
        target.tankAmount[0] = 15_000;
        target.tankKey[1] = lava;
        target.tankAmount[1] = 15_000;
        Push push = Push.of(copy, target, 64);
        check(push.pushed == 11L && push.port.sendList.getLong(lava) == 100L && push.port.queued() == 100L,
                "own tanks and one empty tank: 11 copies, one copy's lava queued: " + push.pushed + " " + push.port.sendList);
        check(push.target.modulates == 2 * 3, "own tanks and one empty tank: the checked copy, one batch of the 9 "
                + "after it, and the copy into the shared tank, two inserts each: " + push.target.modulates);
        push.equalsAe2("own tanks and one empty tank");
    }

    /**
     * A buffer whose tanks each take one fluid only (independent room per key, read from its tanks): 500,000 copies of
     * two fluids in a handful of calls (the checked first copy, then one batch), equal to AE2's push per copy.
     */
    private static void exclusiveTanksBatch() {
        CopyInputs copy = copy(water, 100, lava, 100);
        Slots buffer = new Slots(0, 0, 2, 100L * 500_000L);
        buffer.tankOnly[0] = water;
        buffer.tankOnly[1] = lava;
        Push push = Push.of(copy, buffer, 500_000L);
        check(push.pushed == 500_000L && push.port.sendList.isEmpty(), "an exclusive-tank buffer takes all 500,000 copies: "
                + push.pushed + " " + push.port.sendList);
        int calls = push.target.modulates + push.target.simulates;
        check(calls < 50, "an exclusive-tank buffer takes 500,000 copies in under 50 calls: " + calls);
        Slots small = new Slots(0, 0, 3, 16_000);
        small.tankOnly[0] = water;
        small.tankOnly[1] = lava;
        Push.of(copy, small, 1_000).equalsAe2("exclusive tanks and one shared tank");
    }

    /**
     * Tanks that lie: two tanks of 16,000 that seem to take one fluid each, but share one budget of 16,000 inside. The
     * checked first copy shows a key's room taken less than the tanks show (14,900 where 15,900 are shown free): the
     * target is distrusted and takes one copy at a time, ending where AE2's push per copy ends.
     */
    private static void lyingTanksFailClosed() {
        CopyInputs copy = copy(water, 100, lava, 100);
        Pooled liar = new Pooled(16_000);
        liar.tankOnly[0] = water;
        liar.tankOnly[1] = lava;
        Push push = Push.of(copy, liar, 500);
        check(push.pushed == 80L, "a shared budget of 16,000 takes 80 copies of 200: " + push.pushed);
        check(push.target.modulates >= 2 * 79, "a distrusted target takes one copy at a time: " + push.target.modulates);
        push.equalsAe2("tanks that share a hidden budget");
        Pooled odd = new Pooled(16_050);
        odd.tankOnly[0] = water;
        odd.tankOnly[1] = lava;
        Push.of(copy, odd, 500).equalsAe2("a hidden budget that ends inside a copy");
    }

    /**
     * An ME storage whose items and fluids share one byte budget: a copy of an item and a fluid goes one copy at a
     * time, so the copy that does not fit whole queues its remainder where AE2's push per copy does.
     */
    private static void storageSharesBytes() {
        CopyInputs copy = copy(stone, 10, water, 1_000);
        for (long budget : new long[] {0L, 15L, 1_010L, 5_005L, 100_000L}) {
            Bytes target = new Bytes(budget);
            OnePort port = new OnePort(target);
            long pushed = new ProviderBulk(copy).push(port, 300, 1L);
            Bytes ae2 = new Bytes(budget);
            Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
            long copies = perCopy(copy, ae2, sendList, 300);
            check(pushed == copies && port.sendList.equals(sendList) && target.held.equals(ae2.held),
                    "budget " + budget + ": " + pushed + " copies, queued " + port.sendList + "; AE2 " + copies + ", "
                            + sendList);
        }
    }

    /**
     * Review 8.1 #2: a target ACO knows nothing of (no ME storage, no tanks it reads, no declaration) whose item and
     * fluid share one budget. Each key alone of its type fits far more than they do together; the first copy shows the
     * item taking room the fluid could have used, so the rest goes one copy at a time and the push ends exactly where
     * AE2's push per copy ends: the same copies, the same remainder queued (none when the budget ends between copies),
     * the same held amounts.
     */
    private static void typesShareOneBudget() {
        CopyInputs copy = copy(stone, 2, water, 3);
        for (long budget : new long[] {0L, 4L, 5L, 9L, 1_000L, 1_003L, 100_000L}) {
            OneBudget target = new OneBudget(budget);
            OnePort port = new OnePort(target);
            long pushed = new ProviderBulk(copy).push(port, 300, 1L);
            OneBudget ae2 = new OneBudget(budget);
            Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
            long copies = perCopy(copy, ae2, sendList, 300);
            check(pushed == copies && port.sendList.equals(sendList) && target.held.equals(ae2.held),
                    "one budget of " + budget + " across types: " + pushed + " copies, queued " + port.sendList
                            + ", held " + target.held + "; AE2 " + copies + ", " + sendList + ", " + ae2.held);
        }
    }

    /** AE2's {@code pushPattern} per copy into {@code target}: the copies it takes, the remainder in {@code sendList}. */
    private static long perCopy(CopyInputs copy, PatternProviderTarget target, Object2LongOpenHashMap<AEKey> sendList,
            long asked) {
        long copies = 0;
        while (copies < asked && sendList.isEmpty() && acceptsAll(copy, target)) {
            for (int i = 0; i < copy.size(); i++) {
                long inserted = target.insert(copy.key(i), copy.amount(i), Actionable.MODULATE);
                if (inserted < copy.amount(i)) {
                    sendList.addTo(copy.key(i), copy.amount(i) - inserted);
                }
            }
            copies++;
        }
        return copies;
    }

    private static boolean acceptsAll(CopyInputs copy, PatternProviderTarget target) {
        for (int i = 0; i < copy.size(); i++) {
            if (target.insert(copy.key(i), copy.amount(i), Actionable.SIMULATE) <= 0L) {
                return false;
            }
        }
        return true;
    }

    /** A key alone of its type keeps its whole fit in one chunk: an item, a fluid, and one of each. */
    private static void keyAloneOfItsType() {
        Push items = Push.of(copy(stone, 1, null, 0), new Slots(1, 64, 0, 0), 500);
        check(items.pushed == 64L && items.target.modulates == 1, "a single item fills its slot in one insert");
        Push fluids = Push.of(copy(water, 1_000, null, 0), new Slots(0, 0, 1, 16_000), 500);
        check(fluids.pushed == 16L && fluids.target.modulates == 1, "a single fluid fills its tank in one insert");
        Push mixed = Push.of(copy(stone, 1, water, 1_000), new Slots(1, 64, 1, 16_000), 500);
        check(mixed.pushed == 16L && mixed.target.modulates == 4 && mixed.port.sendList.isEmpty(),
                "an item and a fluid each batch alone of their type after one probe copy: " + mixed.pushed + " in "
                        + mixed.target.modulates + " inserts");
        mixed.equalsAe2("an item and a fluid in a slot and a tank of their own");
    }

    /** Random slotted targets, some slots and tanks already holding a key: equal to AE2's push per copy. */
    private static void randomSlotsEqualAe2(Random random) {
        AEKey[] items = {stone, iron, pearl, sword};
        AEKey[] fluids = {water, lava};
        for (int c = 0; c < CASES; c++) {
            CopyInputs copy = new CopyInputs();
            int keys = 1 + random.nextInt(3);
            for (int i = 0; i < keys; i++) {
                boolean fluid = random.nextInt(3) == 0;
                AEKey key = fluid ? fluids[random.nextInt(2)] : items[random.nextInt(items.length)];
                copy.add(key, fluid ? 250L * (1 + random.nextInt(8)) : 1 + random.nextInt(random.nextBoolean() ? 4 : 70));
            }
            int[] limits = {64, 64, 16, 1, 700, 2_048};
            Slots target = new Slots(random.nextInt(7), limits[random.nextInt(limits.length)], random.nextInt(6),
                    1_000L * (1 + random.nextInt(32)));
            target.deep = target.slotLimit > 64;
            target.prefill(random, copy);
            Push push = Push.of(copy, target, 1 + random.nextInt(400));
            push.equalsAe2("case " + c + " " + copy.size() + " keys");
        }
    }

    /**
     * Random machines, filled slot after slot as the platform's handler is: slots of any size, for one item only or for any,
     * some holding a key already. Equal to AE2's push per copy.
     */
    private static void randomMachinesEqualAe2(Random random) {
        AEKey[] items = {stone, iron, pearl, sword};
        int[] limits = {64, 700, 2_048, 1_000_000};
        for (int c = 0; c < CASES; c++) {
            CopyInputs copy = new CopyInputs();
            int first = random.nextInt(items.length);
            int keys = 2 + random.nextInt(3);
            for (int i = 0; i < keys; i++) {
                copy.add(items[(first + i) % items.length], 1 + random.nextInt(random.nextBoolean() ? 4 : 70));
            }
            int slots = 1 + random.nextInt(7);
            Slots machine = Slots.machine(slots, limits[random.nextInt(limits.length)]);
            for (int s = 0; s < slots; s++) {
                // With four free slots any item may take, an even share is two of them, which one copy after the other mixes.
                boolean only = slots >= 4 || random.nextInt(3) > 0;
                machine.slotOnly[s] = only ? copy.key(random.nextInt(keys)) : null;
            }
            machine.prefill(random, copy);
            Push push = Push.of(copy, machine, 1 + random.nextInt(400));
            push.equalsAe2("machine " + c + " " + keys + " items");
        }
    }

    /** A chunk of {@code copy} into {@code target}, its only target, as a bulk push asks it. */
    private static long chunk(CopyInputs copy, Slots target, long ask, boolean seated) {
        return new TargetFill(copy, new TargetAnswers(copy), new Handover()).chunk(new OnePort(target).cache, 0, ask, seated);
    }

    private static CopyInputs copy(AEKey first, long firstAmount, AEKey second, long secondAmount) {
        CopyInputs copy = new CopyInputs();
        copy.add(first, firstAmount);
        if (second != null) {
            copy.add(second, secondAmount);
        }
        return copy;
    }

    /** One bulk push into a copy of {@code target}, and AE2's push per copy into another copy of it. */
    private static final class Push {
        final CopyInputs copy;
        final Slots target;
        final OnePort port;
        final long pushed;
        final long asked;
        final Slots before;

        private Push(CopyInputs copy, Slots target, long asked) {
            this.copy = copy;
            this.before = target.copy();
            this.target = target;
            this.port = new OnePort(target);
            this.asked = asked;
            this.pushed = new ProviderBulk(copy).push(port, asked, 1L);
        }

        static Push of(CopyInputs copy, Slots target, long asked) {
            return new Push(copy, target, asked);
        }

        /** AE2's {@code pushPattern} per copy: some of every key taken, every key inserted, a remainder queued. */
        void equalsAe2(String where) {
            Slots ae2 = before.copy();
            Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
            long copies = 0;
            while (copies < asked && sendList.isEmpty() && acceptsAll(ae2)) {
                for (int i = 0; i < copy.size(); i++) {
                    long inserted = ae2.insert(copy.key(i), copy.amount(i), Actionable.MODULATE);
                    if (inserted < copy.amount(i)) {
                        sendList.addTo(copy.key(i), copy.amount(i) - inserted);
                    }
                }
                copies++;
            }
            check(pushed == copies, where + ": " + pushed + " copies pushed, AE2 pushes " + copies);
            check(port.sendList.equals(sendList), where + ": queued " + port.sendList + ", AE2 queues " + sendList);
            for (int i = 0; i < copy.size(); i++) {
                check(target.held(copy.key(i)) == ae2.held(copy.key(i)), where + ": the target holds what AE2's would");
            }
        }

        private boolean acceptsAll(Slots ae2) {
            for (int i = 0; i < copy.size(); i++) {
                if (ae2.insert(copy.key(i), copy.amount(i), Actionable.SIMULATE) <= 0L) {
                    return false;
                }
            }
            return true;
        }
    }

    /** A machine's inventory: item slots (one key each, up to its stack size or the slot limit) and tanks. */
    public static class Slots implements PatternProviderTarget, TargetCells, SlotRooms {
        private boolean fluidsRead;
        final AEKey[] slotKey;
        final long[] slotAmount;
        final int slotLimit;
        /** Slots go by their limit alone, not by the item's stack size. */
        boolean deep;
        /** The one item a slot takes, null for any (a machine's input slots). */
        final AEKey[] slotOnly;
        /** Items go through the slots in their order, as through the platform's handler, and ACO reads them as one. */
        private boolean machine;
        final AEKey[] tankKey;
        final long[] tankAmount;
        final long tankCapacity;
        /** The one fluid an empty tank takes, null for any (the handler's validity check). */
        public final AEKey[] tankOnly;
        int modulates;
        int simulates;

        public Slots(int slots, int slotLimit, int tanks, long tankCapacity) {
            this.slotKey = new AEKey[slots];
            this.slotAmount = new long[slots];
            this.slotOnly = new AEKey[slots];
            this.slotLimit = slotLimit;
            this.tankKey = new AEKey[tanks];
            this.tankAmount = new long[tanks];
            this.tankCapacity = tankCapacity;
            this.tankOnly = new AEKey[tanks];
        }

        /** The item slots of a machine, each up to {@code slotLimit} where that is more than a stack. */
        static Slots machine(int slots, int slotLimit) {
            Slots machine = new Slots(slots, slotLimit, 0, 0);
            machine.deep = slotLimit > 64;
            machine.machine = true;
            return machine;
        }

        Slots copy() {
            Slots copy = new Slots(slotKey.length, slotLimit, tankKey.length, tankCapacity);
            copy.deep = deep;
            copy.machine = machine;
            System.arraycopy(slotOnly, 0, copy.slotOnly, 0, slotOnly.length);
            System.arraycopy(tankOnly, 0, copy.tankOnly, 0, tankOnly.length);
            System.arraycopy(slotKey, 0, copy.slotKey, 0, slotKey.length);
            System.arraycopy(slotAmount, 0, copy.slotAmount, 0, slotAmount.length);
            System.arraycopy(tankKey, 0, copy.tankKey, 0, tankKey.length);
            System.arraycopy(tankAmount, 0, copy.tankAmount, 0, tankAmount.length);
            return copy;
        }

        /** Some slots and tanks already hold some of a key of the copy. */
        void prefill(Random random, CopyInputs copy) {
            for (int s = 0; s < slotKey.length; s++) {
                AEKey key = copy.key(random.nextInt(copy.size()));
                boolean takes = slotOnly[s] == null || slotOnly[s].equals(key);
                if (key instanceof AEItemKey && random.nextInt(3) == 0 && takes) {
                    slotKey[s] = key;
                    slotAmount[s] = 1 + random.nextInt((int) limit(key));
                }
            }
            for (int t = 0; t < tankKey.length; t++) {
                AEKey key = copy.key(random.nextInt(copy.size()));
                if (key instanceof AEFluidKey && random.nextInt(3) == 0) {
                    tankKey[t] = key;
                    tankAmount[t] = 1 + random.nextInt((int) tankCapacity);
                }
            }
        }

        long held(AEKey key) {
            long sum = 0;
            for (int s = 0; s < slotKey.length; s++) {
                sum += key.equals(slotKey[s]) ? slotAmount[s] : 0L;
            }
            for (int t = 0; t < tankKey.length; t++) {
                sum += key.equals(tankKey[t]) ? tankAmount[t] : 0L;
            }
            return sum;
        }

        @Override
        public long of(AEItemKey item) {
            return deep ? slotLimit : SlotRooms.STACKS.of(item);
        }

        @Override
        public long onTop(AEItemKey item) {
            return machine ? SlotRoomsCases.read(new Handler(this)).onTop(item) : 0L;
        }

        private long limit(AEKey key) {
            return deep ? slotLimit : Math.min(slotLimit, ((AEItemKey) key).getMaxStackSize());
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            modulates += mode == Actionable.MODULATE ? 1 : 0;
            simulates += mode == Actionable.SIMULATE ? 1 : 0;
            if (what instanceof AEItemKey) {
                return machine ? inOrder(what, amount, mode)
                        : fill(slotKey, slotAmount, null, limit(what), what, amount, mode);
            }
            return what instanceof AEFluidKey ? fill(tankKey, tankAmount, tankOnly, tankCapacity, what, amount, mode) : 0L;
        }

        @Override
        public int shape() {
            return TANKS;
        }

        /** As the platform's fluid view ({@code ForgeTanks}): the copy's fluids are its tank keys, two or more. */
        @Override
        public int prepare(CopyInputs inputs) {
            int fluids = 0;
            for (int key = 0; key < inputs.size(); key++) {
                fluids += inputs.key(key) instanceof AEFluidKey ? 1 : 0;
            }
            fluidsRead = fluids > 1;
            return fluidsRead ? fluids : 0;
        }

        @Override
        public boolean tankKey(AEKey key) {
            return fluidsRead && key instanceof AEFluidKey;
        }

        @Override
        public int tanks() {
            return tankKey.length;
        }

        @Override
        public long tankAmount(int tank) {
            return tankAmount[tank];
        }

        @Override
        public long tankCapacity(int tank) {
            return tankCapacity;
        }

        @Override
        public boolean tankHolds(int tank, AEKey key) {
            return key.equals(tankKey[tank]);
        }

        @Override
        public boolean tankAccepts(int tank, AEKey key) {
            return key instanceof AEFluidKey && (tankOnly[tank] == null || tankOnly[tank].equals(key));
        }

        /** Slot after slot, each as far as it goes, as AE2 inserts into the platform's handler. */
        private long inOrder(AEKey what, long amount, Actionable mode) {
            long left = amount;
            for (int slot = 0; slot < slotKey.length && left > 0L; slot++) {
                long put = Math.min(room(slot, what), left);
                if (put > 0L && mode == Actionable.MODULATE) {
                    slotKey[slot] = what;
                    slotAmount[slot] += put;
                }
                left -= put;
            }
            return amount - left;
        }

        /** What slot {@code slot} takes of {@code what} now. */
        long room(int slot, AEKey what) {
            boolean takes = slotKey[slot] == null ? slotOnly[slot] == null || slotOnly[slot].equals(what)
                    : slotKey[slot].equals(what);
            return takes ? Math.max(0L, limit(what) - slotAmount[slot]) : 0L;
        }

        /** Same key first, then empty places a key may take, in order; a simulation changes nothing. */
        private static long fill(AEKey[] keys, long[] amounts, AEKey[] only, long cap, AEKey what, long amount,
                Actionable mode) {
            long left = amount;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < keys.length && left > 0; i++) {
                    boolean takes = only == null || only[i] == null || only[i].equals(what);
                    boolean match = pass == 0 ? what.equals(keys[i]) : keys[i] == null && takes;
                    long room = match ? cap - amounts[i] : 0L;
                    long put = Math.min(room, left);
                    if (put > 0 && mode == Actionable.MODULATE) {
                        keys[i] = what;
                        amounts[i] += put;
                    }
                    left -= Math.max(put, 0L);
                }
            }
            return amount - left;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> keys) {
            return false;
        }
    }

    /** A machine's item slots as the platform's handler shows them; ACO only asks. */
    private record Handler(Slots slots) implements IItemHandler {
        @Override
        public int getSlots() {
            return slots.slotKey.length;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slots.slotKey[slot] instanceof AEItemKey item ? item.toStack((int) slots.slotAmount[slot])
                    : ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            check(simulate, "asking inserts nothing");
            long took = Math.min(stack.getCount(), slots.room(slot, AEItemKey.of(stack)));
            return stack.copyWithCount(stack.getCount() - (int) took);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            throw new AssertionError("asking takes nothing");
        }

        @Override
        public int getSlotLimit(int slot) {
            return slots.slotLimit;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return true;
        }
    }

    /** Tanks whose fluid shares one hidden budget, whatever the tanks show (a handler breaking its own contract). */
    static final class Pooled extends Slots {
        long pool;

        Pooled(long pool) {
            super(0, 0, 2, 16_000);
            this.pool = pool;
        }

        @Override
        Slots copy() {
            Pooled copy = new Pooled(pool);
            System.arraycopy(tankOnly, 0, copy.tankOnly, 0, tankOnly.length);
            System.arraycopy(tankKey, 0, copy.tankKey, 0, tankKey.length);
            System.arraycopy(tankAmount, 0, copy.tankAmount, 0, tankAmount.length);
            return copy;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            long taken = super.insert(what, Math.min(amount, pool), Actionable.SIMULATE);
            if (mode == Actionable.MODULATE && taken > 0L) {
                super.insert(what, taken, Actionable.MODULATE);
                pool -= taken;
            } else {
                modulates += mode == Actionable.MODULATE ? 1 : 0;
            }
            simulates -= mode == Actionable.MODULATE ? 1 : 0;
            return taken;
        }
    }

    /** An ME storage: items (one byte each) and fluids (one byte per 100) take one byte budget. */
    static final class Bytes implements PatternProviderTarget, TargetCells {
        final Object2LongOpenHashMap<AEKey> held = new Object2LongOpenHashMap<>();
        long bytes;

        Bytes(long bytes) {
            this.bytes = bytes;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            long unit = what instanceof AEFluidKey ? 100L : 1L;
            long taken = Math.min(amount, bytes * unit) / unit * unit;
            if (mode == Actionable.MODULATE && taken > 0L) {
                bytes -= taken / unit;
                held.addTo(what, taken);
            }
            return taken;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> keys) {
            return false;
        }

        @Override
        public int shape() {
            return STORAGE;
        }
    }

    /** One budget every key of every type takes from, unit for unit; a target ACO knows nothing of. */
    static final class OneBudget implements PatternProviderTarget {
        final Object2LongOpenHashMap<AEKey> held = new Object2LongOpenHashMap<>();
        long budget;

        OneBudget(long budget) {
            this.budget = budget;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            long taken = Math.min(amount, budget);
            if (mode == Actionable.MODULATE && taken > 0L) {
                budget -= taken;
                held.addTo(what, taken);
            }
            return taken;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> keys) {
            return false;
        }
    }

    /** A pattern provider with one target: a bulk port whose send list keeps what the target did not take. */
    static final class OnePort implements BulkPort {
        final BulkTargets cache = new BulkTargets();
        final Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
        final List<Direction> pushedSides = new ArrayList<>();

        OnePort(PatternProviderTarget target) {
            cache.begin(1L);
            cache.add(Direction.NORTH, target);
        }

        long queued() {
            long sum = 0;
            for (long amount : sendList.values()) {
                sum += amount;
            }
            return sum;
        }

        @Override
        public boolean aco$bulkReady(appeng.api.crafting.IPatternDetails details, long tick) {
            return sendList.isEmpty();
        }

        @Override
        public BulkTargets aco$bulkTargets(long tick) {
            return cache;
        }

        @Override
        public int aco$bulkRotation() {
            return 0;
        }

        @Override
        public boolean aco$bulkBusy() {
            return !sendList.isEmpty();
        }

        @Override
        public void aco$bulkQueue(AEKey what, long amount, Direction side) {
            sendList.addTo(what, amount);
        }

        @Override
        public void aco$bulkPushed(appeng.api.crafting.IPatternDetails details, Direction side, int advance) {
            pushedSides.add(side);
        }

        @Override
        public void aco$bulkRotated(int advance) {
            // the fixture's provider keeps no round robin index
        }
    }
}
