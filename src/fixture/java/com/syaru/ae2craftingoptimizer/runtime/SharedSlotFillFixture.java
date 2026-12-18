package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

/**
 * Bulk pushes ({@link ProviderBulk}, {@link TargetFill}) into targets whose space is in slots and tanks, as a
 * machine's inventory is: each item slot holds one key up to the item's stack size (or a lower slot limit),
 * each tank one fluid. A simulation sees each key alone, so two keys of one type may each see the same free
 * slot. A bulk push then never queues more than AE2's push per copy would: one empty slot and two items, or one
 * empty tank and two fluids, take one copy and queue its remainder, as AE2's push does; free slots enough for
 * every key take whole batches without a remainder; a key alone of its type still batches its whole fit. Over
 * random slotted targets a bulk push leaves exactly what AE2's push per copy leaves.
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
        oneTankTwoFluids();
        keyAloneOfItsType();
        long seed = Long.getLong("aco.bigSeed", 20_261_217L);
        randomSlotsEqualAe2(new Random(seed));
        System.out.println("Shared slot fill fixture passed (seed " + seed + "; one slot or tank shared by two keys "
                + "takes one copy as AE2's push does; free slots enough batch without a remainder; stack sizes 16 and "
                + "1; a key alone of its type batches its whole fit; " + CASES + " random slotted targets equal to "
                + "AE2's push per copy)");
    }

    /** 1 empty slot of 64, two items: one copy, its second key queued, as AE2's push per copy. */
    private static void oneSlotTwoItems() {
        CopyInputs copy = copy(stone, 1, iron, 1);
        Slots target = new Slots(1, 64, 0, 0);
        check(chunk(copy, target, 0, 64, false) == 1L, "one empty slot, two items: a chunk of one copy");
        Push push = Push.of(copy, new Slots(1, 64, 0, 0), 64);
        check(push.pushed == 1L, "one empty slot, two items: one copy pushed, not " + push.pushed);
        check(push.port.queued() == 1L && push.port.sendList.getLong(iron) == 1L,
                "only the second key of that one copy is queued: " + push.port.sendList);
        push.equalsAe2("one empty slot, two items");
    }

    /** 4 empty slots of 64, two items: 128 copies, every key whole in its own slots, nothing queued. */
    private static void fourSlotsTwoItems() {
        CopyInputs copy = copy(stone, 1, iron, 1);
        check(chunk(copy, new Slots(4, 64, 0, 0), 0, 500, false) == 128L, "four slots, two items: 128 at once");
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

    /** Ender pearls (16 a stack) and diamond swords (1 a stack) beside stone. */
    private static void smallStacks() {
        CopyInputs pearls = copy(pearl, 4, stone, 1);
        check(chunk(pearls, new Slots(4, 64, 0, 0), 0, 500, false) == 8L,
                "four slots, pearls by 4 and stone: two slots of 16 pearls each, 8 copies");
        Push push = Push.of(pearls, new Slots(4, 64, 0, 0), 500);
        check(push.port.queued() <= 4L, "pearls: at most one copy's key queued: " + push.port.sendList);
        push.equalsAe2("pearls and stone");
        CopyInputs swords = copy(sword, 1, stone, 1);
        check(chunk(swords, new Slots(6, 64, 0, 0), 0, 500, false) == 3L, "six slots, swords: three swords");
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
        check(chunk(copy, new Slots(0, 0, 1, 16_000), 0, 64, false) == 1L, "one tank, two fluids: one copy");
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
        PatternProviderTarget blind = new Blind(probed);
        check(chunk(copy, blind, 0, 64, false) == 1L && chunk(copy, blind, 0, 64, true) == 7L,
                "tanks not reported: before a copy went in, one copy; once seated, the fit divided between the fluids "
                        + "(15,000 / 2 / 1,000)");
        check(chunk(copy, probed, 0, 64, false) == 15L && chunk(copy, probed, 0, 64, true) == 15L,
                "tanks reported, each fluid in its own tank and no empty tank: each fluid's whole fit (15,000 / 1,000)");
        usedTanks(copy);
    }

    /**
     * Tanks already holding the fluids of the copy (no empty tank, so none they could compete for): the push
     * batches each fluid's own fit at once, also when the tanks differ in what is left, equal to AE2's per copy.
     */
    private static void usedTanks(CopyInputs copy) {
        Slots used = new Slots(0, 0, 3, 64_000);
        used.insert(water, 9_000, Actionable.MODULATE);
        used.insert(lava, 1_000, Actionable.MODULATE);
        used.tankKey[2] = water;
        used.tankAmount[2] = 64_000;
        Slots unreported = used.copy();
        used.modulates = 0;
        Push push = Push.of(copy, used, 10_000);
        check(push.pushed == 55L && push.target.modulates == 2 && push.port.sendList.isEmpty(),
                "used tanks: 55 whole copies (water's 55,000 left) in one insert per fluid, nothing queued, as AE2: "
                        + push.pushed + " copies, " + push.target.modulates + " inserts, " + push.port.sendList);
        push.equalsAe2("used tanks");
        Push blind = Push.blind(copy, unreported, 10_000);
        check(blind.pushed == 55L && blind.target.modulates > 2,
                "used tanks, not reported: the same copies, measured one at a time: " + blind.target.modulates);
        blind.equalsAe2("used tanks, not reported");
    }

    /** A target whose tanks are not reported (a handler of another kind): only its SIMULATE answers are seen. */
    private static final class Blind implements PatternProviderTarget {
        private final Slots slots;

        Blind(Slots slots) {
            this.slots = slots;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            return slots.insert(what, amount, mode);
        }

        @Override
        public boolean containsPatternInput(java.util.Set<AEKey> inputs) {
            return slots.containsPatternInput(inputs);
        }
    }

    /** A key alone of its type keeps its whole fit in one chunk: an item, a fluid, and one of each. */
    private static void keyAloneOfItsType() {
        Push items = Push.of(copy(stone, 1, null, 0), new Slots(1, 64, 0, 0), 500);
        check(items.pushed == 64L && items.target.modulates == 1, "a single item fills its slot in one insert");
        Push fluids = Push.of(copy(water, 1_000, null, 0), new Slots(0, 0, 1, 16_000), 500);
        check(fluids.pushed == 16L && fluids.target.modulates == 1, "a single fluid fills its tank in one insert");
        Push mixed = Push.of(copy(stone, 1, water, 1_000), new Slots(1, 64, 1, 16_000), 500);
        check(mixed.pushed == 16L && mixed.target.modulates == 2 && mixed.port.sendList.isEmpty(),
                "an item and a fluid each batch alone of their type: " + mixed.pushed);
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
            int[] limits = {64, 64, 16, 1};
            Slots target = new Slots(random.nextInt(7), limits[random.nextInt(limits.length)], random.nextInt(6),
                    1_000L * (1 + random.nextInt(32)));
            target.prefill(random, copy);
            Push push = Push.of(copy, target, 1 + random.nextInt(400));
            push.equalsAe2("case " + c + " " + copy.size() + " keys");
        }
    }

    /** {@link TargetFill#chunk} on one target, its tanks reported when it has any. */
    private static long chunk(CopyInputs copy, PatternProviderTarget target, int index, long ask, boolean seated) {
        return new TargetFill(copy).chunk(new OnePort(target).cache, index, ask, seated);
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

        private Push(CopyInputs copy, Slots target, long asked, boolean reported) {
            this.copy = copy;
            this.before = target.copy();
            this.target = target;
            this.port = new OnePort(reported ? target : new Blind(target));
            this.asked = asked;
            this.pushed = new ProviderBulk(copy).push(port, asked, 1L);
        }

        static Push of(CopyInputs copy, Slots target, long asked) {
            return new Push(copy, target, asked, true);
        }

        /** As {@link #of}, its tanks not reported to the push. */
        static Push blind(CopyInputs copy, Slots target, long asked) {
            return new Push(copy, target, asked, false);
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
            check(pushed == copies, where + ": " + pushed + " copies pushed, AE2 pushes " + copies + " " + describe());
            check(port.sendList.equals(sendList), where + ": queued " + port.sendList + ", AE2 queues " + sendList);
            for (int i = 0; i < copy.size(); i++) {
                check(target.held(copy.key(i)) == ae2.held(copy.key(i)), where + ": the target holds what AE2's would");
            }
        }

        private String describe() {
            StringBuilder out = new StringBuilder("copy");
            for (int i = 0; i < copy.size(); i++) {
                out.append(' ').append(copy.key(i)).append('x').append(copy.amount(i));
            }
            out.append(" slots ").append(java.util.Arrays.toString(before.slotKey)).append(java.util.Arrays.toString(before.slotAmount))
                    .append(" limit ").append(before.slotLimit).append(" tanks ").append(java.util.Arrays.toString(before.tankKey))
                    .append(java.util.Arrays.toString(before.tankAmount)).append(" cap ").append(before.tankCapacity);
            return out.toString();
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
    static final class Slots implements PatternProviderTarget, TankView {
        final AEKey[] slotKey;
        final long[] slotAmount;
        final int slotLimit;
        final AEKey[] tankKey;
        final long[] tankAmount;
        final long tankCapacity;
        int modulates;

        Slots(int slots, int slotLimit, int tanks, long tankCapacity) {
            this.slotKey = new AEKey[slots];
            this.slotAmount = new long[slots];
            this.slotLimit = slotLimit;
            this.tankKey = new AEKey[tanks];
            this.tankAmount = new long[tanks];
            this.tankCapacity = tankCapacity;
        }

        Slots copy() {
            Slots copy = new Slots(slotKey.length, slotLimit, tankKey.length, tankCapacity);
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
                if (key instanceof AEItemKey && random.nextInt(3) == 0) {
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

        @Override
        public int tanks() {
            return tankKey.length;
        }

        @Override
        public AEKey held(int tank) {
            return tankKey[tank];
        }

        @Override
        public long space(int tank) {
            return tankCapacity - tankAmount[tank];
        }

        @Override
        public boolean accepts(int tank, AEKey key) {
            return key instanceof AEFluidKey;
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

        private long limit(AEKey key) {
            return Math.min(slotLimit, ((AEItemKey) key).getMaxStackSize());
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            modulates += mode == Actionable.MODULATE ? 1 : 0;
            if (what instanceof AEItemKey) {
                return fill(slotKey, slotAmount, limit(what), what, amount, mode);
            }
            return what instanceof AEFluidKey ? fill(tankKey, tankAmount, tankCapacity, what, amount, mode) : 0L;
        }

        /** Same key first, then empty places, in order; a simulation changes nothing. */
        private static long fill(AEKey[] keys, long[] amounts, long cap, AEKey what, long amount, Actionable mode) {
            long left = amount;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < keys.length && left > 0; i++) {
                    boolean match = pass == 0 ? what.equals(keys[i]) : keys[i] == null;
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

    /** A pattern provider with one target: a bulk port whose send list keeps what the target did not take. */
    static final class OnePort implements BulkPort {
        final BulkTargets cache = new BulkTargets();
        final Object2LongOpenHashMap<AEKey> sendList = new Object2LongOpenHashMap<>();
        final List<Direction> pushedSides = new ArrayList<>();

        OnePort(PatternProviderTarget target) {
            cache.begin(1L);
            cache.add(Direction.NORTH, target);
            if (target instanceof TankView tanks) {
                cache.tanks((side, face) -> tanks);
            }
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
        public void aco$bulkPushed(Direction side, int advance) {
            pushedSides.add(side);
        }
    }
}
