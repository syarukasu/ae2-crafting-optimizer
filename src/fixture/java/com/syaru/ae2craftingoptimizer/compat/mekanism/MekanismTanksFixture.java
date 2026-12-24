package com.syaru.ae2craftingoptimizer.compat.mekanism;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkTargets;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderBulk;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.ExtraTanks;
import com.syaru.ae2craftingoptimizer.runtime.target.TankGroups;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 3.0.3 Part 1-A: the capacity model reads chemical tanks ({@link FormTanks}) and a bulk push into them equals AE2's push
 * per copy. The targets are models of Mekanism's chemical handlers as Applied Mekanistics inserts into them (the handler
 * of the key's form; {@code ChemicalUtils.insert}: tanks holding the chemical first, then empty tanks, in order; a merged
 * tank shown empty by every form's handler while it is empty, holding one form at a time). Every case is compared with
 * AE2's {@code pushPattern} per copy on a copy of the same target: copies pushed, what is queued, every tank.
 * <ul>
 *   <li>two gases in tanks of their own: 500,000 copies asked, all pushed in under 50 inserts;</li>
 *   <li>a gas and an infusion type (two forms, two handlers): one copy first, then batches into the tanks that hold
 *       them; never into an empty tank, which may be a merged tank another form fills first;</li>
 *   <li>the merged tank counterexample (a nearly full gas tank and an empty merged tank, gas and infusion);</li>
 *   <li>tanks of their own and one empty tank (as {@code SharedSlotFillFixture.ownTanksOneEmpty});</li>
 *   <li>a handler whose tanks show room a hidden budget does not give: its first copy checked, then one at a time;</li>
 *   <li>chemicals beside a second kind of tank ({@link TankGroups}, as fluids beside chemicals);</li>
 *   <li>random targets (forms, filters, merged tanks, contents) equal to AE2's push per copy.</li>
 * </ul>
 * Documented limits of the model, the same as for fluids, are not drawn here: a hidden budget smaller than the room a
 * key alone shows, and one storage shared by two key types (a tank for fluids or chemicals).
 */
public final class MekanismTanksFixture {
    private static final AEKeyType CHEMICAL = new ModelType("chemical");
    private static final AEKeyType LIQUID = new ModelType("liquid");
    private static final int CASES = 5_000;

    private MekanismTanksFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        markBootstrapped();
        Key g1 = new Key("g1", 0, 0);
        Key g2 = new Key("g2", 0, 0);
        Key i1 = new Key("i1", 1, 0);
        twoGases(g1, g2);
        twoForms(g1, i1);
        mergedTank(g1, i1);
        ownTanksOneEmpty(g1, g2);
        lyingHandler(g1, g2);
        beside(g1, g2, new Key("f1", 0, 1), new Key("f2", 0, 1));
        long seed = Long.getLong("aco.bigSeed", 20_261_220L);
        random(new Random(seed));
        System.out.println("Mekanism tanks fixture passed (seed " + seed + "; two gases 500,000 copies in a few inserts; "
                + "two forms batch only into held tanks; merged tank, own tanks with one empty, a lying handler and "
                + "tanks of two kinds equal to AE2; " + CASES + " random chemical targets equal to AE2's push per copy)");
    }

    private static void twoGases(Key g1, Key g2) {
        Machine infuser = new Machine();
        infuser.stores.add(Store.tank(0, 0, 10_000_000L, g1));
        infuser.stores.add(Store.tank(0, 0, 10_000_000L, g2));
        CopyInputs copy = copy(g1, 10, g2, 10);
        Result result = aco(copy, infuser.copy(), 500_000L, false);
        check(result.pushed == 500_000L && result.send.isEmpty(), "two gases: all 500,000 copies, nothing queued");
        check(result.modulates < 50, "two gases: " + result.modulates + " inserts, under 50");
        same("two gases", copy, infuser, 500_000L, false);
    }

    private static void twoForms(Key gas, Key infusion) {
        Machine separate = new Machine();
        separate.stores.add(Store.tank(0, 0, 10_000L, null));
        separate.stores.add(Store.tank(0, 1, 10_000L, null));
        CopyInputs copy = copy(gas, 100, infusion, 100);
        Result result = aco(copy, separate.copy(), 500L, false);
        check(result.pushed == 100L && result.modulates < 20, "gas and infusion: 100 copies in " + result.modulates
                + " inserts (one copy, then batches into the held tanks)");
        same("gas and infusion", copy, separate, 500L, false);
        Machine readied = separate.copy();
        readied.view = HarnessView.of(readied, 0, false);
        check(readied.prepare(copy) == 2 && readied.emptiesShared(), "two forms: both read, empty tanks shared");
        check(readied.tanks() == 2 && readied.tankAccepts(0, gas) && !readied.tankAccepts(0, infusion)
                && readied.tankAccepts(1, infusion) && !readied.tankAccepts(1, gas), "a tank takes its own form only");
    }

    private static void mergedTank(Key gas, Key infusion) {
        Machine machine = new Machine();
        Store held = Store.tank(0, 0, 1_000L, null);
        held.key = gas;
        held.amount = 500L;
        machine.stores.add(held);
        machine.stores.add(Store.merged(0, 10_000L));
        same("merged tank", copy(gas, 100, infusion, 100), machine, 500L, false);
    }

    private static void ownTanksOneEmpty(Key g1, Key g2) {
        Machine machine = new Machine();
        Store first = Store.tank(0, 0, 16_000L, null);
        first.key = g1;
        first.amount = 15_000L;
        Store second = Store.tank(0, 0, 16_000L, null);
        second.key = g2;
        second.amount = 15_000L;
        machine.stores.add(first);
        machine.stores.add(second);
        machine.stores.add(Store.tank(0, 0, 16_000L, null));
        same("own tanks and one empty", copy(g1, 100, g2, 100), machine, 1_000L, false);
    }

    private static void lyingHandler(Key g1, Key g2) {
        Machine liar = new Machine();
        liar.stores.add(Store.tank(0, 0, 16_000L, g1));
        liar.stores.add(Store.tank(0, 0, 16_000L, g2));
        liar.pool = 3_000L;
        same("lying handler", copy(g1, 100, g2, 100), liar, 1_000L, false);
    }

    private static void beside(Key g1, Key g2, Key f1, Key f2) {
        Machine machine = new Machine();
        machine.stores.add(Store.tank(0, 0, 8_000L, g1));
        machine.stores.add(Store.tank(0, 0, 8_000L, g2));
        machine.stores.add(Store.tank(1, 0, 8_000L, f1));
        machine.stores.add(Store.tank(1, 0, 8_000L, f2));
        same("chemicals beside a second kind of tank", copy(g1, 100, g2, 100, f1, 100, f2, 100), machine, 500L, true);
    }

    private static void random(Random random) {
        Key[] keys = {new Key("g1", 0, 0), new Key("g2", 0, 0), new Key("g3", 0, 0), new Key("i1", 1, 0),
            new Key("i2", 1, 0), new Key("p1", 2, 0), new Key("s1", 3, 0), new Key("f1", 0, 1), new Key("f2", 0, 1)};
        for (int c = 0; c < CASES; c++) {
            boolean two = random.nextInt(4) == 0;
            Machine machine = new Machine();
            int stores = 1 + random.nextInt(5);
            for (int s = 0; s < stores; s++) {
                machine.stores.add(randomStore(random, keys, two));
            }
            List<Key> pick = new ArrayList<>(List.of(keys).subList(0, two ? 9 : 7));
            Collections.shuffle(pick, random);
            CopyInputs copy = new CopyInputs();
            int size = 2 + random.nextInt(3);
            for (int k = 0; k < size; k++) {
                copy.add(pick.get(k), 1 + random.nextInt(300));
            }
            same("random target " + c, copy, machine, 1 + random.nextInt(random.nextBoolean() ? 20 : 2_000), two);
        }
    }

    private static Store randomStore(Random random, Key[] keys, boolean two) {
        int group = two ? random.nextInt(2) : 0;
        Store store = random.nextInt(4) == 0 ? Store.merged(group, 100 + random.nextInt(3_000))
                : Store.tank(group, random.nextInt(group == 1 ? 1 : 4), 100 + random.nextInt(3_000), null);
        Key only = keys[random.nextInt(two ? 9 : 7)];
        if (random.nextInt(3) == 0 && store.shows(only.group, only.form)) {
            store.only = only;
        }
        Key held = keys[random.nextInt(two ? 9 : 7)];
        if (random.nextInt(3) == 0 && store.shows(held.group, held.form) && (store.only == null || store.only.equals(held))) {
            store.key = held;
            store.amount = 1 + random.nextInt((int) store.cap);
        }
        return store;
    }

    private record Result(long pushed, Map<AEKey, Long> send, Machine after, int modulates) {
    }

    private static Result aco(CopyInputs copy, Machine machine, long asked, boolean two) {
        machine.view = HarnessView.of(machine, 0, two);
        OnePort port = new OnePort(machine);
        long pushed = new ProviderBulk(copy).push(port, asked, 1L);
        return new Result(pushed, port.sendList, machine, machine.modulates);
    }

    /** AE2's {@code pushPattern} per copy: some of every key taken, every key inserted, a remainder queued. */
    private static Result ae2(CopyInputs copy, Machine machine, long asked) {
        Map<AEKey, Long> send = new HashMap<>();
        long copies = 0;
        while (copies < asked && send.isEmpty() && acceptsAll(copy, machine)) {
            for (int i = 0; i < copy.size(); i++) {
                long inserted = machine.insert(copy.key(i), copy.amount(i), Actionable.MODULATE);
                if (inserted < copy.amount(i)) {
                    send.merge(copy.key(i), copy.amount(i) - inserted, Long::sum);
                }
            }
            copies++;
        }
        return new Result(copies, send, machine, 0);
    }

    private static boolean acceptsAll(CopyInputs copy, Machine machine) {
        for (int i = 0; i < copy.size(); i++) {
            if (machine.insert(copy.key(i), copy.amount(i), Actionable.SIMULATE) <= 0L) {
                return false;
            }
        }
        return true;
    }

    private static void same(String where, CopyInputs copy, Machine start, long asked, boolean two) {
        Result bulk = aco(copy, start.copy(), asked, two);
        Result ae2 = ae2(copy, start.copy(), asked);
        check(bulk.pushed == ae2.pushed, where + ": " + bulk.pushed + " copies pushed, AE2 pushes " + ae2.pushed);
        check(bulk.send.equals(ae2.send), where + ": queued " + bulk.send + ", AE2 queues " + ae2.send);
        for (int i = 0; i < start.stores.size(); i++) {
            Store a = bulk.after.stores.get(i);
            Store b = ae2.after.stores.get(i);
            check(Objects.equals(a.key, b.key) && a.amount == b.amount, where + ": tank " + i + " holds what AE2's would");
        }
    }

    private static CopyInputs copy(Object... keysAndAmounts) {
        CopyInputs copy = new CopyInputs();
        for (int i = 0; i < keysAndAmounts.length; i += 2) {
            copy.add((AEKey) keysAndAmounts[i], ((Number) keysAndAmounts[i + 1]).longValue());
        }
        return copy;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void markBootstrapped() throws ReflectiveOperationException {
        java.lang.reflect.Field flag = net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
        flag.setAccessible(true);
        flag.setBoolean(null, true);
        Class.forName("net.minecraft.core.registries.BuiltInRegistries");
    }

    private static final class ModelType extends AEKeyType {
        ModelType(String name) {
            super(ResourceLocation.tryBuild("aco_fixture", name), Key.class, Component.literal(name));
        }

        @Override
        public AEKey readFromPacket(FriendlyByteBuf input) {
            return null;
        }

        @Override
        public AEKey loadKeyFromTag(CompoundTag tag) {
            return null;
        }
    }

    /** A model key: chemicals (group 0, four forms, one key type as Applied Mekanistics has) or a second kind (1). */
    static final class Key extends AEKey {
        final String name;
        final int form;
        final int group;

        public Key(String name, int form, int group) {
            this.name = name;
            this.form = form;
            this.group = group;
        }

        @Override
        public AEKeyType getType() {
            return group == 0 ? CHEMICAL : LIQUID;
        }

        @Override
        public AEKey dropSecondary() {
            return this;
        }

        @Override
        public CompoundTag toTag() {
            return new CompoundTag();
        }

        @Override
        public Object getPrimaryKey() {
            return name;
        }

        @Override
        public ResourceLocation getId() {
            return ResourceLocation.tryBuild("aco_fixture", name);
        }

        @Override
        public void writeToPacket(FriendlyByteBuf data) {
        }

        @Override
        protected Component computeDisplayName() {
            return Component.literal(name);
        }

        @Override
        public void addDrops(long amount, List<ItemStack> drops, Level level, BlockPos pos) {
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && key.name.equals(name);
        }

        @Override
        public int hashCode() {
            return name.hashCode();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** One tank: of one form of one group, or merged (any form of its group, one at a time). */
    static final class Store {
        Key key;
        long amount;
        long cap;
        Key only;
        boolean merged;
        int form;
        int group;

        static Store tank(int group, int form, long cap, Key only) {
            Store store = new Store();
            store.group = group;
            store.form = form;
            store.cap = cap;
            store.only = only;
            return store;
        }

        static Store merged(int group, long cap) {
            Store store = tank(group, 0, cap, null);
            store.merged = true;
            return store;
        }

        Store copy() {
            Store copy = tank(group, form, cap, only);
            copy.merged = merged;
            copy.key = key;
            copy.amount = amount;
            return copy;
        }

        boolean shows(int byGroup, int byForm) {
            return group == byGroup && (merged || form == byForm);
        }

        /** What the handler of the form shows: the content when it is of that form, else an empty tank. */
        long shown(int byForm) {
            return key != null && key.form == byForm ? amount : 0L;
        }
    }

    /** A target with chemical tanks; its own view of them is read through {@link FormTanks}. */
    public static final class Machine implements PatternProviderTarget, TargetCells {
        final List<Store> stores = new ArrayList<>();
        long pool = Long.MAX_VALUE;
        int modulates;
        TargetCells view;

        Machine copy() {
            Machine copy = new Machine();
            for (Store store : stores) {
                copy.stores.add(store.copy());
            }
            copy.pool = pool;
            return copy;
        }

        List<Store> view(int group, int form) {
            List<Store> shown = new ArrayList<>();
            for (Store store : stores) {
                if (store.shows(group, form)) {
                    shown.add(store);
                }
            }
            return shown;
        }

        /** Mekanism's {@code ChemicalUtils.insert} into the handler of the key's form. */
        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            Key key = (Key) what;
            modulates += mode == Actionable.MODULATE ? 1 : 0;
            List<Store> tanks = view(key.group, key.form);
            long limit = Math.min(amount, pool);
            long left = limit;
            if (tanks.size() == 1) {
                left -= put(tanks.get(0), key, left, mode);
            } else {
                for (Store store : tanks) {
                    left -= left > 0 && store.shown(key.form) > 0 && key.equals(store.key) ? put(store, key, left, mode) : 0;
                }
                for (Store store : tanks) {
                    left -= left > 0 && store.shown(key.form) == 0 ? put(store, key, left, mode) : 0;
                }
            }
            if (mode == Actionable.MODULATE && pool != Long.MAX_VALUE) {
                pool -= limit - left;
            }
            return limit - left;
        }

        private static long put(Store store, Key key, long amount, Actionable mode) {
            if (store.only != null && !store.only.equals(key) || store.key != null && !store.key.equals(key)) {
                return 0L;
            }
            long put = Math.max(0L, Math.min(store.cap - store.amount, amount));
            if (put > 0 && mode == Actionable.MODULATE) {
                store.key = key;
                store.amount += put;
            }
            return put;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> keys) {
            return false;
        }

        @Override
        public int shape() {
            return TANKS;
        }

        @Override
        public int prepare(CopyInputs inputs) {
            return view.prepare(inputs);
        }

        @Override
        public boolean tankKey(AEKey key) {
            return view.tankKey(key);
        }

        @Override
        public boolean emptiesShared() {
            return view.emptiesShared();
        }

        @Override
        public int tanks() {
            return view.tanks();
        }

        @Override
        public long tankAmount(int tank) {
            return view.tankAmount(tank);
        }

        @Override
        public long tankCapacity(int tank) {
            return view.tankCapacity(tank);
        }

        @Override
        public boolean tankHolds(int tank, AEKey key) {
            return view.tankHolds(tank, key);
        }

        @Override
        public boolean tankAccepts(int tank, AEKey key) {
            return view.tankAccepts(tank, key);
        }
    }

    /** The model's handlers by form ({@link FormTanks.Source}): those of group {@code group}. */
    static final class HarnessView implements FormTanks.Source {
        private final Machine machine;
        private final int group;

        private HarnessView(Machine machine, int group) {
            this.machine = machine;
            this.group = group;
        }

        /** The machine's chemical tanks, beside its tanks of the second kind when {@code two}. */
        static TargetCells of(Machine machine, int group, boolean two) {
            ExtraTanks chemicals = new FormTanks(new HarnessView(machine, group));
            chemicals.bind(null, null);
            if (!two) {
                return chemicals;
            }
            ExtraTanks second = new FormTanks(new HarnessView(machine, 1));
            second.bind(null, null);
            return TankGroups.of(new TankGroups(), second, chemicals);
        }

        @Override
        public boolean bind(BlockEntity block, Direction face) {
            return true;
        }

        @Override
        public int form(AEKey key) {
            return key instanceof Key model && model.group == group ? model.form : -1;
        }

        @Override
        public int tanks(int form) {
            return machine.view(group, form).size();
        }

        @Override
        public long amount(int form, int tank) {
            return machine.view(group, form).get(tank).shown(form);
        }

        @Override
        public long capacity(int form, int tank) {
            return machine.view(group, form).get(tank).cap;
        }

        @Override
        public boolean holds(int form, int tank, AEKey key) {
            Store store = machine.view(group, form).get(tank);
            return store.shown(form) > 0 && key.equals(store.key);
        }

        @Override
        public boolean accepts(int form, int tank, AEKey key) {
            Store store = machine.view(group, form).get(tank);
            return store.only == null || store.only.equals(key);
        }
    }

    /** A pattern provider with one target: a bulk port whose send list keeps what the target did not take. */
    static final class OnePort implements BulkPort {
        final BulkTargets cache = new BulkTargets();
        final Map<AEKey, Long> sendList = new HashMap<>();

        OnePort(PatternProviderTarget target) {
            cache.begin(1L);
            cache.add(Direction.NORTH, target);
        }

        @Override
        public boolean aco$bulkReady(IPatternDetails details, long tick) {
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
            sendList.merge(what, amount, Long::sum);
        }

        @Override
        public void aco$bulkPushed(appeng.api.crafting.IPatternDetails details, Direction side, int advance) {
            // the fixture's provider keeps no send direction or round robin index
        }

        @Override
        public void aco$bulkRotated(int advance) {
            // the fixture's provider keeps no round robin index
        }
    }
}
