package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalBatch;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import com.google.gson.internal.UnsafeAllocator;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;

/**
 * AdvancedAE directional processing patterns by batch ({@link AdvDirectionalBatch}) against the provider's own
 * {@code pushPattern} per copy ({@link AdvModel}, its bytecode), on identical worlds.
 * <ul>
 *   <li>2 and 3 directional inputs (also two sparse slots of one key; fixture keys and real items, which batch beside
 *       keys of their type by whole free stacks), 1 to 3 neighbours in round robin, faces on
 *       separate inventories, one inventory shared by every face, a face missing on one neighbour, partly filled
 *       inventories, 1, tens and thousands of copies: after the batch and the provider's own push per copy from
 *       where it stopped, the same copies, amounts per inventory, send list, send side, direction map, round robin
 *       index and lock as the push per copy alone; the batch's inserts per call do not grow with the copies.</li>
 *   <li>Faces sharing one budget across key types (review 8.1 #2): the first copy shows the types sharing it, the batch
 *       goes one copy at a time and ends exactly where the push per copy ends, queuing no more than it (nothing when
 *       the budget ends between copies); every world, also one where the batch queued a remainder, is compared whole
 *       with the push per copy.</li>
 *   <li>A face that throws: the copies before are delivered, the copies in flight stranded with the keys begun.</li>
 *   <li>Not by batch, with no target resolved: a plain processing pattern, a subclass, an input with no face, no
 *       directions, blocking, a crafting lock, a busy, inactive or unlisted provider; a crafting machine beside it
 *       leaves the whole push to the provider.</li>
 * </ul>
 */
public final class AdvDirectionalFixture {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static AEKeyType items;
    private static AEKeyType fluids;
    private static AEKeyType gases;
    /** Real items (stack size 64) that random patterns use beside fixture keys, one per input position. */
    private static AEKey[] realItems;
    private static int definitions;

    private AdvDirectionalFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        items = FixtureSupport.type("adv_items", 1);
        fluids = FixtureSupport.type("adv_fluids", 1000);
        gases = FixtureSupport.type("adv_gases", 1000);
        realItems = new AEKey[] {AEItemKey.of(Items.STONE), AEItemKey.of(Items.IRON_INGOT), AEItemKey.of(Items.GOLD_INGOT)};
        long[] totals = new long[6];
        for (int seed = 0; seed < 400; seed++) {
            equivalence(seed, totals);
        }
        throughStep();
        large();
        sharedSlots();
        slotForEachItem();
        shortfall();
        thrown();
        plainProcessing();
        fallbacks();
        lockConfigured();
        com.syaru.ae2craftingoptimizer.compat.shape.AdvCompatProbe.verify();
        System.out.println("Adv directional fixture passed (400 worlds, every one equal to the provider's push per "
                + "copy: " + totals[0] + " copies: " + totals[1] + " by batch in " + totals[2] + " inserts, " + totals[3]
                + " per copy after it; " + totals[4] + " worlds with key types sharing one inventory went one copy at "
                + "a time after the probe copy; " + totals[5] + " worlds queued a remainder exactly as per copy; shared "
                + "slots never queued by the batch, shared tanks at most the probe copy; a budget shared across key "
                + "types equal to per copy, throw, fallbacks without target lookups, a configured lock left to the "
                + "provider, structure)");
    }

    /** One pattern: its inputs, faces and the copies' inputs as AE2 hands them over (one counter per input). */
    private record Pattern(AdvProcessingPattern details, List<AEKey> keys, long[] amounts) {
        KeyCounter[] rows() {
            KeyCounter[] rows = new KeyCounter[keys.size()];
            for (int i = 0; i < rows.length; i++) {
                rows[i] = new KeyCounter();
                rows[i].add(keys.get(i), amounts[i]);
            }
            return rows;
        }

        CopyInputs copy() {
            CopyInputs copy = new CopyInputs();
            for (int i = 0; i < keys.size(); i++) {
                copy.add(keys.get(i), amounts[i]);
            }
            return copy;
        }
    }

    /**
     * A world against the provider's own push per copy; one world in three pushes the same inputs as a pattern without
     * directions, every key into each target's default face (3.0.2fix item 3: AdvancedAE's push of any processing
     * pattern by batch).
     */
    private static void equivalence(int seed, long[] totals) throws Exception {
        Pattern shaped = pattern(new Random(seed));
        Pattern pattern = seed % 3 == 0 ? undirected(shaped) : shaped;
        long copies = copies(new Random(seed * 7L + 1));
        AdvModel.Logic vanilla = world(seed, shaped);
        vanilla.patterns.add(pattern.details());
        long perCopy = perCopy(vanilla, pattern, copies, 0L);
        AdvModel.Logic batched = world(seed, shaped);
        batched.patterns.add(pattern.details());
        AdvDirectionalBatch batch = new AdvDirectionalBatch(pattern.copy());
        check(AdvDirectionalBatch.ready(batched, pattern.details()), "a processing pattern goes by batch: " + seed);
        int before = modulates(batched);
        Map<AEKey, Long> start = held(batched, pattern);
        long delivered = batch.push(batched, pattern.details(), copies, 1L);
        int inserts = modulates(batched) - before;
        boolean queued = !batched.sendList.isEmpty();
        if (queued) {
            contended(batched, pattern, start, delivered, seed);
        }
        long taken = queued ? delivered : perCopy(batched, pattern, copies, delivered);
        check(taken == perCopy, "the same copies: " + seed + " " + taken + " vs " + perCopy);
        String expected = vanilla.state(pattern.details());
        String actual = batched.state(pattern.details());
        check(expected.equals(actual), "seed " + seed + "\n per copy " + expected + "\n batch    " + actual);
        boolean shared = typesShare(batched, pattern);
        check(shared || inserts <= 64 * pattern.keys().size(), "inserts do not grow with the copies: " + inserts);
        if (queued) {
            totals[5]++;
            return;
        }
        totals[4] += shared ? 1 : 0;
        totals[0] += taken;
        totals[1] += delivered;
        totals[2] += inserts;
        totals[3] += taken - delivered;
    }

    /**
     * The batch queued a remainder (faces sharing one inventory, the last copy short of a slot): every unit of every
     * delivered copy is in a face or queued, on that side with the pattern's direction map, and the provider is busy.
     * The world is then compared whole with the provider's push per copy as any other (no exemption).
     */
    private static void contended(AdvModel.Logic logic, Pattern pattern, Map<AEKey, Long> start, long delivered,
            int seed) {
        Map<AEKey, Long> now = held(logic, pattern);
        for (int i = 0; i < pattern.keys().size(); i++) {
            AEKey key = pattern.keys().get(i);
            check(now.get(key) - start.get(key) == delivered * pattern.amounts()[i], "nothing lost: " + seed);
        }
        Object map = pattern.details().directionalInputsSet() ? pattern.details().getDirectionMap() : null;
        check(logic.sendDirection != null && logic.directionMap == map
                && !logic.pushPattern(pattern.details(), pattern.rows()), "queued as a remainder, busy: " + seed);
    }

    /**
     * Whether keys of different types go into one inventory on some neighbour (a default face that takes every key, or
     * named faces on one inventory): the batch's first copy into it shows the types sharing its space, and it goes one
     * copy at a time from there, exactly as the provider's own push per copy, so its inserts grow with the copies.
     */
    private static boolean typesShare(AdvModel.Logic logic, Pattern pattern) {
        boolean directed = pattern.details().directionalInputsSet();
        for (Map.Entry<Direction, AdvModel.Machine> neighbour : logic.neighbours.entrySet()) {
            Map<AdvModel.Inventory, AEKeyType> types = new java.util.IdentityHashMap<>();
            for (AEKey key : pattern.keys()) {
                Direction named = directed ? pattern.details().getDirectionSideForInputKey(key) : null;
                AdvModel.Inventory inventory = neighbour.getValue().faces.get(named == null
                        ? neighbour.getKey().getOpposite() : named);
                AEKeyType seen = inventory == null ? null : types.putIfAbsent(inventory, key.getType());
                if (seen != null && seen != key.getType()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Each key of the pattern in every neighbour's inventories and in the send list. */
    private static Map<AEKey, Long> held(AdvModel.Logic logic, Pattern pattern) {
        Map<AEKey, Long> held = new LinkedHashMap<>();
        for (AEKey key : pattern.keys()) {
            long total = 0L;
            for (AdvModel.Machine machine : logic.neighbours.values()) {
                for (AdvModel.Inventory inventory : new java.util.LinkedHashSet<>(machine.faces.values())) {
                    total += inventory.totals().getOrDefault(key.toString(), 0L);
                }
            }
            for (GenericStack stack : logic.sendList) {
                total += stack.what() == key ? stack.amount() : 0L;
            }
            held.put(key, total);
        }
        return held;
    }

    /** The provider's own push per copy from copy {@code from} on, until it refuses; the copies taken. */
    private static long perCopy(AdvModel.Logic logic, Pattern pattern, long copies, long from) {
        long taken = from;
        while (taken < copies && logic.pushPattern(pattern.details(), pattern.rows())) {
            taken++;
        }
        return taken;
    }

    private static long copies(Random random) {
        return switch (random.nextInt(4)) {
            case 0 -> 1L;
            case 1 -> 2L + random.nextInt(60);
            case 2 -> 500L + random.nextInt(4500);
            default -> 1L + random.nextInt(20);
        };
    }

    /** A directional pattern of 2 or 3 inputs, sometimes one key over two sparse slots, sometimes a fluid. */
    private static Pattern pattern(Random random) throws Exception {
        int count = 2 + random.nextInt(2);
        List<AEKey> keys = new ArrayList<>();
        long[] amounts = new long[count];
        Map<AEKey, Direction> faces = new LinkedHashMap<>();
        boolean realItemKeys = random.nextBoolean();
        for (int i = 0; i < count; i++) {
            AEKeyType type = i == count - 1 && random.nextInt(3) == 0 ? fluids : items;
            boolean real = type == items && realItemKeys;
            AEKey key = real ? realItems[i] : new FixtureSupport.Key("k" + i + type.getId().getPath(), type);
            keys.add(key);
            amounts[i] = 1 + random.nextInt(8);
            Direction face = DIRECTIONS[random.nextInt(6)];
            while (type == fluids && faces.containsValue(face)) {
                face = DIRECTIONS[random.nextInt(6)];
            }
            faces.put(key, face);
        }
        List<GenericStack> sparse = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            boolean split = i == 0 && amounts[0] > 1 && random.nextBoolean();
            sparse.add(new GenericStack(keys.get(i), split ? 1 : amounts[i]));
            if (split) {
                sparse.add(new GenericStack(keys.get(i), amounts[i] - 1));
            }
        }
        return new Pattern(adv(sparse, keys, amounts, faces), keys, amounts);
    }

    /**
     * Neighbours on 1 to 3 sides: each named face on its own inventory, or every face on one, or the default face
     * on the first one's; sometimes a face missing; partly filled; 1 to 9 slots of 64 or of 10^12.
     */
    private static AdvModel.Logic world(int seed, Pattern pattern) {
        Random random = new Random(seed * 31L + 5);
        AdvModel.Logic logic = new AdvModel.Logic();
        logic.patterns.add(pattern.details());
        logic.roundRobinIndex = random.nextInt(6);
        int neighbours = 1 + random.nextInt(3);
        List<Direction> order = new ArrayList<>(List.of(DIRECTIONS));
        java.util.Collections.shuffle(order, random);
        for (int n = 0; n < neighbours; n++) {
            Direction side = order.get(n);
            logic.sides.add(side);
            logic.neighbours.put(side, machine(random, side, pattern));
        }
        return logic;
    }

    private static AdvModel.Machine machine(Random random, Direction side, Pattern pattern) {
        AdvModel.Machine machine = new AdvModel.Machine();
        int sharing = random.nextInt(3);
        long limit = random.nextInt(4) == 0 ? 1_000_000_000_000L : 64L;
        AdvModel.Inventory shared = inventory(random, limit);
        for (AEKey key : pattern.keys()) {
            Direction face = pattern.details().getDirectionSideForInputKey(key);
            if (!machine.faces.containsKey(face)) {
                boolean share = sharing == 1 && (key.getType() == items || key instanceof AEItemKey);
                machine.faces.put(face, share ? shared : inventory(random, limit));
            }
        }
        machine.faces.putIfAbsent(side.getOpposite(), sharing == 0 ? inventory(random, limit) : shared);
        if (random.nextInt(8) == 0) {
            Direction face = pattern.details().getDirectionSideForInputKey(pattern.keys().get(0));
            if (face != side.getOpposite()) {
                machine.faces.remove(face);
            }
        }
        return machine;
    }

    private static AdvModel.Inventory inventory(Random random, long limit) {
        AdvModel.Inventory inventory = new AdvModel.Inventory(1 + random.nextInt(9), limit);
        if (random.nextBoolean()) {
            inventory.insert(new FixtureSupport.Key("junk"), random.nextInt(200), false);
        }
        return inventory;
    }

    private static int modulates(AdvModel.Logic logic) {
        int modulates = 0;
        for (AdvModel.Machine machine : logic.neighbours.values()) {
            modulates += machine.modulates;
        }
        return modulates;
    }

    /**
     * Through the real slow lane ({@code PushStep}): the batch port is picked, its copies and the per-copy push after
     * them equal the provider's push per copy, and the job gets back exactly the inputs of the copies not taken.
     */
    private static void throughStep() throws Exception {
        for (int seed = 0; seed < 60; seed++) {
            Pattern pattern = pattern(new Random(seed));
            long copies = 1 + new Random(seed * 3L).nextInt(3000);
            AdvModel.Logic vanilla = world(seed, pattern);
            long perCopy = perCopy(vanilla, pattern, copies, 0L);
            AdvModel.Logic batched = world(seed, pattern);
            check("ADV_DIRECTIONAL".equals(com.syaru.ae2craftingoptimizer.unified.exec.AdvPushProbe.port(batched,
                    pattern.details())), "the slow lane picks the batch port");
            long[] result = com.syaru.ae2craftingoptimizer.unified.exec.AdvPushProbe.push(batched, pattern.details(),
                    pattern.keys(), pattern.amounts(), copies);
            for (int i = 0; i < pattern.keys().size(); i++) {
                check(result[i + 1] == (copies - result[0]) * pattern.amounts()[i], "the job keeps the copies not taken");
            }
            check(result[0] == perCopy && vanilla.state(pattern.details()).equals(batched.state(pattern.details())),
                    "through PushStep as per copy: " + seed);
        }
        AdvModel.Logic logic = world(0, pattern(new Random(0)));
        AEProcessingPattern plain = UnsafeAllocator.INSTANCE.newInstance(AEProcessingPattern.class);
        check("AE2".equals(com.syaru.ae2craftingoptimizer.unified.exec.AdvPushProbe.port(logic, plain)),
                "a plain processing pattern keeps the push per copy");
    }

    /** 10^12 copies over three neighbours of unbounded inventories: exact round robin shares in a few inserts. */
    /**
     * Three keys, each alone of its type (keys of one type that is not items are never batched beside each other,
     * see {@link #sharedSlots}), into faces on separate budgets: 10^12 copies in a few inserts.
     */
    private static void large() throws Exception {
        Pattern pattern = fixed(items, fluids, gases);
        AdvModel.Logic logic = new AdvModel.Logic();
        logic.patterns.add(pattern.details());
        logic.roundRobinIndex = 4;
        Direction[] sides = {Direction.NORTH, Direction.EAST, Direction.UP};
        for (Direction side : sides) {
            AdvModel.Machine machine = new AdvModel.Machine();
            for (Direction face : DIRECTIONS) {
                machine.faces.put(face, AdvModel.Inventory.budget(Long.MAX_VALUE / 4));
            }
            logic.sides.add(side);
            logic.neighbours.put(side, machine);
        }
        long copies = 1_000_000_000_000L;
        long delivered = new AdvDirectionalBatch(pattern.copy()).push(logic, pattern.details(), copies, 1L);
        check(delivered == copies && modulates(logic) <= 3 * 3 * 4, "10^12 copies by batch in a few inserts");
        check(logic.roundRobinIndex == (int) ((4 % 3 + copies - 1) % 3) + 1, "round robin index as after each copy");
        check(logic.sendList.isEmpty() && logic.sendDirection == null && logic.directionMap == null, "sent, cleared");
    }

    /**
     * Two items (or two fluids) into the faces of one slotted inventory, each slot (tank) holding one key: a
     * simulation sees each key alone, so both may see the same free slot. The batch takes only an equal share of
     * whole free stacks per item key, so it never queues a remainder; fluids go one copy first (one tank queues
     * part of it, as AE2's push does) and by batch once it went in whole. The provider's push per copy from
     * there ends exactly as the push per copy alone.
     */
    private static void sharedSlots() throws Exception {
        for (int slots = 1; slots <= 6; slots++) {
            sharedSlots(real(AEItemKey.of(Items.STONE), AEItemKey.of(Items.IRON_INGOT)), slots, 64L, "items");
            sharedSlots(real(AEItemKey.of(Items.ENDER_PEARL), AEItemKey.of(Items.STONE)), slots, 16L, "pearls");
            sharedSlots(real(AEFluidKey.of(Fluids.WATER), AEFluidKey.of(Fluids.LAVA)), slots, 16_000L, "fluids");
        }
    }

    private static void sharedSlots(Pattern pattern, int slots, long limit, String what) {
        AdvModel.Logic vanilla = sharedWorld(pattern, slots, limit);
        long perCopy = perCopy(vanilla, pattern, 500L, 0L);
        AdvModel.Logic batched = sharedWorld(pattern, slots, limit);
        long delivered = new AdvDirectionalBatch(pattern.copy()).push(batched, pattern.details(), 500L, 1L);
        String where = what + " into " + slots + " shared slots";
        long queued = 0L;
        for (GenericStack stack : batched.sendList) {
            queued += stack.amount();
        }
        boolean items = pattern.keys().get(0) instanceof AEItemKey;
        check(items ? queued == 0L : queued <= pattern.amounts()[1], where + ": the batch queues "
                + (items ? "nothing" : "at most the probe copy's second fluid") + ", " + delivered + " copies");
        long taken = perCopy(batched, pattern, 500L, delivered);
        check(taken == perCopy, where + ": the same copies " + taken + " vs " + perCopy);
        check(vanilla.state(pattern.details()).equals(batched.state(pattern.details())), where + ": the same state");
    }

    /**
     * A machine with one slot for each item, each holding far more than a stack: after a first copy by the provider's own
     * push the batch goes in whole, on top of what each item has.
     */
    private static void slotForEachItem() throws Exception {
        Pattern pattern = real(AEItemKey.of(Items.STONE), AEItemKey.of(Items.IRON_INGOT));
        AdvModel.Logic vanilla = sharedWorld(pattern, 2, 1_000_000L);
        check(perCopy(vanilla, pattern, 20_001L, 0L) == 20_001L, "per copy: all go in");
        AdvModel.Logic batched = sharedWorld(pattern, 2, 1_000_000L);
        check(perCopy(batched, pattern, 1L, 0L) == 1L, "the first copy goes in");
        int before = modulates(batched);
        long delivered = new AdvDirectionalBatch(pattern.copy()).push(batched, pattern.details(), 20_000L, 1L);
        int inserts = modulates(batched) - before;
        check(delivered == 20_000L && inserts <= 4, "a slot for each item: " + delivered + " copies in " + inserts);
        check(vanilla.state(pattern.details()).equals(batched.state(pattern.details())), "a slot for each item: the same");
    }

    /** One neighbour whose every face is one inventory of {@code slots} slots of {@code limit} each. */
    private static AdvModel.Logic sharedWorld(Pattern pattern, int slots, long limit) {
        AdvModel.Logic logic = new AdvModel.Logic();
        logic.patterns.add(pattern.details());
        AdvModel.Inventory shared = new AdvModel.Inventory(slots, limit);
        AdvModel.Machine machine = new AdvModel.Machine();
        for (Direction face : DIRECTIONS) {
            machine.faces.put(face, shared);
        }
        logic.sides.add(Direction.SOUTH);
        logic.neighbours.put(Direction.SOUTH, machine);
        return logic;
    }

    /** A directional pattern of one of each real key, into faces UP and EAST. */
    private static Pattern real(AEKey first, AEKey second) throws Exception {
        List<AEKey> keys = List.of(first, second);
        long amount = first instanceof AEFluidKey ? 1_000L : 1L;
        long[] amounts = {amount, amount};
        Map<AEKey, Direction> faces = new LinkedHashMap<>();
        faces.put(first, Direction.UP);
        faces.put(second, Direction.EAST);
        Pattern draft = new Pattern(null, keys, amounts);
        return new Pattern(adv(sparse(draft), keys, amounts, faces), keys, amounts);
    }

    /**
     * Review 8.1 #2: faces on one budget across key types (an item and a fluid, 2 and 3 units a copy). Estimated alone,
     * each key fits far more than they do together; the batch's first copy shows the item taking room the fluid could
     * have used, so it goes one copy at a time from there. With the provider's push per copy after it, it equals the
     * push per copy alone: the same copies, amounts, send list, side and direction map. A budget of 1,000 ends between
     * copies (nothing queued, where ACO's estimate once queued 660 of the fluid); one of 1,003 ends inside the 201st
     * copy, whose remainder both queue, and the provider sends it out once there is room.
     */
    private static void shortfall() throws Exception {
        Pattern pattern = fixed(items, fluids);
        for (long units : new long[] {1_000L, 1_003L, 4L, 0L}) {
            AdvModel.Inventory budget = AdvModel.Inventory.budget(units);
            AdvModel.Logic vanilla = budgetWorld(pattern, AdvModel.Inventory.budget(units));
            long perCopy = perCopy(vanilla, pattern, 10_000L, 0L);
            AdvModel.Logic logic = budgetWorld(pattern, budget);
            long delivered = new AdvDirectionalBatch(pattern.copy()).push(logic, pattern.details(), 10_000L, 1L);
            long taken = logic.sendList.isEmpty() ? perCopy(logic, pattern, 10_000L, delivered) : delivered;
            String expected = vanilla.state(pattern.details());
            String actual = logic.state(pattern.details());
            check(taken == perCopy && expected.equals(actual), "a budget of " + units + " across types, as per copy: "
                    + taken + " vs " + perCopy + "\n per copy " + expected + "\n batch    " + actual);
            check(units != 1_000L || perCopy == 200L && logic.sendList.isEmpty(), "200 copies, nothing queued");
            long[] held = held(logic, budget, pattern);
            for (int i = 0; i < pattern.keys().size(); i++) {
                check(held[i] == taken * pattern.amounts()[i], "nothing lost: inventory and send list hold every copy");
            }
            if (units == 1_003L) {
                check(!logic.sendList.isEmpty() && logic.sendDirection == Direction.WEST
                        && logic.directionMap == pattern.details().getDirectionMap(), "the last copy's rest queued");
                check(!logic.pushPattern(pattern.details(), pattern.rows()), "busy: the next push is refused, as AE2's");
                budget.budget = Long.MAX_VALUE / 4;
                logic.sendStacksOut();
                check(logic.sendList.isEmpty() && logic.sendDirection == null && logic.directionMap == null,
                        "sent out to its faces once there is room");
                check(held(logic, budget, pattern)[1] == taken * pattern.amounts()[1], "all of it in the inventory");
            }
        }
    }

    /** One neighbour on the west whose every face is {@code budget}. */
    private static AdvModel.Logic budgetWorld(Pattern pattern, AdvModel.Inventory budget) {
        AdvModel.Logic logic = new AdvModel.Logic();
        logic.patterns.add(pattern.details());
        AdvModel.Machine machine = new AdvModel.Machine();
        for (Direction face : DIRECTIONS) {
            machine.faces.put(face, budget);
        }
        logic.sides.add(Direction.WEST);
        logic.neighbours.put(Direction.WEST, machine);
        return logic;
    }

    private static long[] held(AdvModel.Logic logic, AdvModel.Inventory inventory, Pattern pattern) {
        long[] held = new long[pattern.keys().size()];
        for (int i = 0; i < held.length; i++) {
            String name = pattern.keys().get(i).toString();
            held[i] = inventory.totals().getOrDefault(name, 0L);
            for (GenericStack stack : logic.sendList) {
                held[i] += stack.what() == pattern.keys().get(i) ? stack.amount() : 0L;
            }
        }
        return held;
    }

    /** The second neighbour throws on its first insert (first pass: one copy each): one delivered, one stranded. */
    private static void thrown() throws Exception {
        Pattern pattern = fixed(items, fluids);
        AdvModel.Logic logic = new AdvModel.Logic();
        logic.patterns.add(pattern.details());
        for (Direction side : new Direction[] {Direction.DOWN, Direction.SOUTH}) {
            AdvModel.Machine machine = new AdvModel.Machine();
            for (Direction face : DIRECTIONS) {
                machine.faces.put(face, AdvModel.Inventory.budget(Long.MAX_VALUE / 4));
            }
            machine.throwAt = side == Direction.SOUTH ? 1 : -1;
            logic.sides.add(side);
            logic.neighbours.put(side, machine);
        }
        AdvDirectionalBatch batch = new AdvDirectionalBatch(pattern.copy());
        try {
            batch.push(logic, pattern.details(), 9L, 1L);
            throw new AssertionError("exception lost");
        } catch (IllegalStateException expected) {
            check(batch.delivered() == 1L && batch.stranded() == 1L && batch.reached() == 1,
                    "the share before is delivered, the share in flight stranded with the key begun");
            check(logic.sendDirection == null && logic.roundRobinIndex == 1, "the delivered copies booked on the provider");
        }
    }

    private static void fallbacks() throws Exception {
        Pattern pattern = fixed(items, items);
        AdvModel.Logic logic = new AdvModel.Logic();
        logic.patterns.add(pattern.details());
        AdvModel.Machine machine = new AdvModel.Machine();
        for (Direction face : DIRECTIONS) {
            machine.faces.put(face, AdvModel.Inventory.budget(1000));
        }
        logic.sides.add(Direction.NORTH);
        logic.neighbours.put(Direction.NORTH, machine);
        AEProcessingPattern plain = ae2(sparse(pattern), pattern.keys(), pattern.amounts());
        logic.patterns.add(plain);
        check(AdvDirectionalBatch.ready(logic, plain) && logic.adapterCalls == 0,
                "AE2's processing pattern goes by batch into the default faces, no target resolved");
        refused(logic, UnsafeAllocator.INSTANCE.newInstance(SubPattern.class), "a subclass");
        Map<AEKey, Direction> partial = new LinkedHashMap<>();
        partial.put(pattern.keys().get(0), Direction.UP);
        refused(logic, adv(sparse(pattern), pattern.keys(), pattern.amounts(), partial), "an input with no face");
        AdvProcessingPattern undirected = adv(sparse(pattern), pattern.keys(), pattern.amounts(), Map.of());
        logic.patterns.add(undirected);
        check(AdvDirectionalBatch.ready(logic, undirected) && logic.adapterCalls == 0,
                "a pattern without directions goes by batch into the default faces");
        logic.blocking = true;
        refused(logic, pattern.details(), "blocking");
        logic.blocking = false;
        logic.lock = LockCraftingMode.LOCK_UNTIL_PULSE;
        refused(logic, pattern.details(), "a crafting lock");
        logic.lock = LockCraftingMode.NONE;
        logic.sendList.add(new GenericStack(pattern.keys().get(0), 1));
        refused(logic, pattern.details(), "busy");
        logic.sendList.clear();
        logic.active = false;
        refused(logic, pattern.details(), "inactive");
        logic.active = true;
        logic.patterns.remove(pattern.details());
        refused(logic, pattern.details(), "not listed");
        logic.patterns.add(pattern.details());
        logic.craftingMachines.add(Direction.NORTH);
        check(AdvDirectionalBatch.ready(logic, pattern.details()), "a crafting machine is only seen when resolving");
        check(new AdvDirectionalBatch(pattern.copy()).push(logic, pattern.details(), 5L, 1L) == 0L
                && modulates(logic) == 0, "a crafting machine beside it leaves the push to the provider");
    }

    /**
     * Regression (PR #269 review): a provider with a lock configured ({@code LOCK_CRAFTING_MODE != NONE}) but none
     * engaged yet goes per copy with no target resolved, so a lock until a pulse or the result stops it after one copy.
     */
    private static void lockConfigured() throws Exception {
        for (LockCraftingMode mode : LockCraftingMode.values()) {
            if (mode == LockCraftingMode.NONE) {
                continue;
            }
            Pattern pattern = fixed(items, items);
            AdvModel.Logic logic = new AdvModel.Logic();
            logic.patterns.add(pattern.details());
            AdvModel.Machine machine = new AdvModel.Machine();
            for (Direction face : DIRECTIONS) {
                machine.faces.put(face, AdvModel.Inventory.budget(1000));
            }
            logic.sides.add(Direction.NORTH);
            logic.neighbours.put(Direction.NORTH, machine);
            logic.lockMode = mode;
            refused(logic, pattern.details(), "LOCK_CRAFTING_MODE " + mode + " with no lock engaged");
            check("AE2".equals(com.syaru.ae2craftingoptimizer.unified.exec.AdvPushProbe.port(logic, pattern.details()))
                    && logic.adapterCalls == 0 && logic.sideCalls == 0, "the slow lane keeps the push per copy: " + mode);
            long[] result = com.syaru.ae2craftingoptimizer.unified.exec.AdvPushProbe.push(logic, pattern.details(),
                    pattern.keys(), pattern.amounts(), 5L);
            boolean once = mode == LockCraftingMode.LOCK_UNTIL_PULSE || mode == LockCraftingMode.LOCK_UNTIL_RESULT;
            check(result[0] == (once ? 1L : 5L) && logic.successes == result[0] && modulates(logic) > 0,
                    "the provider's own push: " + mode + " took " + result[0]);
            check(!once || logic.lock == mode, "locked after its one copy: " + mode);
        }
    }

    private static void refused(AdvModel.Logic logic, IPatternDetails details, String why) {
        int adapters = logic.adapterCalls;
        int sides = logic.sideCalls;
        check(!AdvDirectionalBatch.ready(logic, details), why + ": not by batch");
        check(logic.adapterCalls == adapters && logic.sideCalls == sides, why + ": no target resolved");
    }

    /** A directional pattern of one key per type given, 2 and 3 units, on faces UP, EAST, DOWN. */
    private static Pattern fixed(AEKeyType... types) throws Exception {
        List<AEKey> keys = new ArrayList<>();
        long[] amounts = new long[types.length];
        Map<AEKey, Direction> faces = new LinkedHashMap<>();
        Direction[] named = {Direction.UP, Direction.EAST, Direction.DOWN};
        for (int i = 0; i < types.length; i++) {
            AEKey key = new FixtureSupport.Key("f" + i + types[i].getId().getPath(), types[i]);
            keys.add(key);
            amounts[i] = 2 + i;
            faces.put(key, named[i]);
        }
        Pattern draft = new Pattern(null, keys, amounts);
        return new Pattern(adv(sparse(draft), keys, amounts, faces), keys, amounts);
    }

    /** The same inputs as {@code pattern}, without directions: every key into each target's default face. */
    private static Pattern undirected(Pattern pattern) throws Exception {
        return new Pattern(adv(sparse(pattern), pattern.keys(), pattern.amounts(), Map.of()), pattern.keys(),
                pattern.amounts());
    }

    /**
     * 3.0.2fix item 3: AE2's own processing pattern into an AdvancedAE provider goes by batch into each target's default
     * face, equal to the provider's push per copy (the same copies, inventories, send list, side, no direction map,
     * round robin index), every one of the 120 worlds (review 8.1 #2: the item and the fluid key take the free slots of
     * one inventory, which the first copy shows, so the batch goes one copy at a time there). Where the batch queued
     * a remainder, every unit of every delivered copy is in a face or queued on that side and the provider is busy.
     */
    private static void plainProcessing() throws Exception {
        Pattern shaped = fixed(items, fluids);
        AEProcessingPattern plain = ae2(sparse(shaped), shaped.keys(), shaped.amounts());
        int exact = 0;
        for (int seed = 0; seed < 120; seed++) {
            long copies = copies(new Random(seed * 13L + 3));
            AdvModel.Logic vanilla = world(seed, shaped);
            vanilla.patterns.add(plain);
            long perCopy = 0L;
            while (perCopy < copies && vanilla.pushPattern(plain, shaped.rows())) {
                perCopy++;
            }
            AdvModel.Logic batched = world(seed, shaped);
            batched.patterns.add(plain);
            check(AdvDirectionalBatch.ready(batched, plain), "AE2's processing pattern goes by batch: " + seed);
            Map<AEKey, Long> start = held(batched, shaped);
            long taken = new AdvDirectionalBatch(shaped.copy()).push(batched, plain, copies, 1L);
            boolean queued = !batched.sendList.isEmpty();
            if (queued) {
                queuedPlain(batched, plain, shaped, start, taken, seed);
            }
            while (!queued && taken < copies && batched.pushPattern(plain, shaped.rows())) {
                taken++;
            }
            boolean same = taken == perCopy && vanilla.state(plain).equals(batched.state(plain));
            check(same, "seed " + seed + ": per copy " + vanilla.state(plain) + "\n batch " + batched.state(plain));
            check(batched.directionMap == null, "no direction map after a push to the default face: " + seed);
            exact++;
        }
        check(exact == 120, "every world compares whole: " + exact);
    }

    /** {@link #contended} for AE2's pattern: nothing lost, queued on a side with no direction map, the provider busy. */
    private static void queuedPlain(AdvModel.Logic logic, AEProcessingPattern plain, Pattern shaped,
            Map<AEKey, Long> start, long delivered, int seed) {
        Map<AEKey, Long> now = held(logic, shaped);
        for (int i = 0; i < shaped.keys().size(); i++) {
            AEKey key = shaped.keys().get(i);
            check(now.get(key) - start.get(key) == delivered * shaped.amounts()[i], "nothing lost: " + seed);
        }
        check(logic.sendDirection != null && logic.directionMap == null
                && !logic.pushPattern(plain, shaped.rows()), "AE2's pattern queued as a remainder, busy: " + seed);
    }

    /** An {@code AEProcessingPattern} with just the decoded fields AE2's input push reads. */
    private static AEProcessingPattern ae2(List<GenericStack> sparse, List<AEKey> keys, long[] amounts)
            throws Exception {
        AEProcessingPattern pattern = UnsafeAllocator.INSTANCE.newInstance(AEProcessingPattern.class);
        Class<?> inputClass = Class.forName(AEProcessingPattern.class.getName() + "$Input");
        Constructor<?> input = inputClass.getDeclaredConstructor(GenericStack.class);
        input.setAccessible(true);
        Object inputs = Array.newInstance(inputClass, keys.size());
        for (int i = 0; i < keys.size(); i++) {
            Array.set(inputs, i, input.newInstance(new GenericStack(keys.get(i), amounts[i])));
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("adv fixture pattern", ++definitions);
        GenericStack[] outputs = {new GenericStack(AEItemKey.of(Items.STONE), 1)};
        set(AEProcessingPattern.class, pattern, "definition", AEItemKey.of(Items.PAPER, tag));
        set(AEProcessingPattern.class, pattern, "sparseInputs", sparse.toArray(new GenericStack[0]));
        set(AEProcessingPattern.class, pattern, "sparseOutputs", outputs);
        set(AEProcessingPattern.class, pattern, "condensedOutputs", outputs);
        set(AEProcessingPattern.class, pattern, "inputs", inputs);
        return pattern;
    }

    private static List<GenericStack> sparse(Pattern pattern) {
        List<GenericStack> sparse = new ArrayList<>();
        for (int i = 0; i < pattern.keys().size(); i++) {
            sparse.add(new GenericStack(pattern.keys().get(i), pattern.amounts()[i]));
        }
        return sparse;
    }

    /** An {@code AdvProcessingPattern} of one stone with just the decoded fields its push and AE2's input push read. */
    static AdvProcessingPattern adv(List<GenericStack> sparse, List<AEKey> keys, long[] amounts,
            Map<AEKey, Direction> faces) throws Exception {
        AdvProcessingPattern pattern = UnsafeAllocator.INSTANCE.newInstance(AdvProcessingPattern.class);
        Class<?> inputClass = Class.forName(AEProcessingPattern.class.getName() + "$Input");
        Constructor<?> input = inputClass.getDeclaredConstructor(GenericStack.class);
        input.setAccessible(true);
        Object inputs = Array.newInstance(inputClass, keys.size());
        for (int i = 0; i < keys.size(); i++) {
            Array.set(inputs, i, input.newInstance(new GenericStack(keys.get(i), amounts[i])));
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("adv fixture pattern", ++definitions);
        GenericStack[] outputs = {new GenericStack(AEItemKey.of(Items.STONE), 1)};
        set(AEProcessingPattern.class, pattern, "definition", AEItemKey.of(Items.PAPER, tag));
        set(AEProcessingPattern.class, pattern, "sparseInputs", sparse.toArray(new GenericStack[0]));
        set(AEProcessingPattern.class, pattern, "sparseOutputs", outputs);
        set(AEProcessingPattern.class, pattern, "condensedOutputs", outputs);
        set(AEProcessingPattern.class, pattern, "inputs", inputs);
        set(AdvProcessingPattern.class, pattern, "dirMap", new LinkedHashMap<>(faces));
        return pattern;
    }

    private static void set(Class<?> owner, Object instance, String name, Object value) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    /** A subclass of the directional pattern: not the class whose push was audited. */
    private static final class SubPattern extends AdvProcessingPattern {
        private SubPattern() {
            super(null);
        }
    }
}
