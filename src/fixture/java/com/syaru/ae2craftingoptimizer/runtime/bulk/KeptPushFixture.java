package com.syaru.ae2craftingoptimizer.runtime.bulk;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.storage.CompositeStorage;
import appeng.me.storage.ExternalStorageFacade;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.HandlerItemSlots;
import com.syaru.ae2craftingoptimizer.runtime.target.KeptStandIn;
import com.syaru.ae2craftingoptimizer.runtime.target.KeptTargets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.items.ItemStackHandler;

/**
 * Machines kept from tick to tick, their item slots read and filled directly, against AE2's own push per copy through
 * adapters looked up at each push. Random machines have one to five slots of a stack to a billion, each for some of the
 * items, and a tank; they use what they hold at their own pace, and a slot refuses an item for a while (no recipe) though it
 * has room. Every tick ends alike: the copies, each slot and tank, the send list and its side, the round robin index, and
 * in blocking mode which machine still holds an input.
 */
public final class KeptPushFixture {
    private static final int WORLDS = 2_500;
    private static final int TICKS = 24;
    private static final Direction[] SIDES = Direction.values();
    private static AEKey[] keys;

    private KeptPushFixture() {
    }

    public static void main(String[] args) {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        keys = new AEKey[] {AEItemKey.of(Items.STONE), AEItemKey.of(Items.IRON_INGOT), AEItemKey.of(Items.ENDER_PEARL),
            AEItemKey.of(Items.GOLD_INGOT), AEFluidKey.of(Fluids.WATER), AEFluidKey.of(Fluids.LAVA)};
        usedUp();
        thrown();
        long seed = Long.getLong("aco.bigSeed", 20_270_101L);
        Random random = new Random(seed);
        long[] seen = new long[8];
        for (int w = 0; w < WORLDS; w++) {
            world("world " + w, new Random(random.nextLong()), seen);
        }
        check(seen[1] > WORLDS && seen[2] > WORLDS && seen[3] > WORLDS, "full, partly filled and blocked machines met: "
                + Arrays.toString(seen));
        check(seen[6] > WORLDS, "machines with no room told by what they hold: " + seen[6] + " of " + seen[1]);
        check(seen[4] < seen[5] / 8L, "slots asked less than an eighth as often: " + seen[4] + " against " + seen[5]);
        check(seen[7] > WORLDS / 50, "copies of two fluids into tanks of their own: " + seen[7]);
        System.out.println("two fluids, several copies: " + seen[7]);
        System.out.println("Kept push fixture passed (seed " + seed + ", " + WORLDS + " worlds of " + TICKS
                + " ticks equal to AE2's push per copy: " + seen[0] + " copies, " + seen[1] + " pushes into full machines ("
                + seen[6] + " told before they are asked), "
                + seen[2] + " ending in a copy in part, " + seen[3] + " in blocking mode; slots asked " + seen[4]
                + " times against AE2's " + seen[5] + ")");
    }

    /**
     * Why a kept adapter is not asked itself what the machine holds: AE2's lists it once, and again only after an insert of
     * its own. A machine that used up its inputs would stay blocked for good.
     */
    private static void usedUp() {
        Machine machine = new Machine(new Random(1L));
        PatternProviderTarget adapter = machine.look();
        PatternProviderTarget kept = KeptStandIn.of(adapter, new HandlerItemSlots(machine), machine.tank, machine::look).target();
        Set<AEKey> inputs = Set.of(keys[4]);
        check(kept.insert(keys[4], 1L, Actionable.MODULATE) == 1L && adapter.containsPatternInput(inputs)
                && kept.containsPatternInput(inputs), "the machine holds an input");
        machine.tank.drain(Integer.MAX_VALUE);
        check(adapter.containsPatternInput(inputs), "counterexample: AE2's adapter lists what the machine held before");
        check(!kept.containsPatternInput(inputs), "a kept one sees that the machine used it up");
    }

    /** A machine that throws at the second key keeps the copies begun known, and nothing counts as pushed. */
    private static void thrown() {
        for (int faces = 1; faces <= 2; faces++) {
            Port port = new Port(false);
            port.inputs = Set.of();
            for (int f = 0; f < faces; f++) {
                Machine machine = new Machine(new Random(1L));
                PatternProviderTarget plain = machine.look();
                PatternProviderTarget broken = new PatternProviderTarget() {
                    @Override
                    public long insert(AEKey what, long amount, Actionable mode) {
                        if (what == keys[5] && mode == Actionable.MODULATE) {
                            throw new IllegalStateException("tank");
                        }
                        return amount;
                    }

                    @Override
                    public boolean containsPatternInput(Set<AEKey> inputs) {
                        return plain.containsPatternInput(inputs);
                    }
                };
                port.machines.add(machine);
                port.kept.add(KeptStandIn.of(broken, null, new FluidTank(1_000), () -> broken));
            }
            CopyInputs copy = new CopyInputs();
            copy.add(keys[0], 1L);
            copy.add(keys[5], 100L);
            ProviderBulk bulk = new ProviderBulk(copy);
            try {
                bulk.push(port, 4L, 1L);
                check(false, "the tank throws");
            } catch (IllegalStateException expected) {
                check(bulk.pushed() == 0L && bulk.strandedKeys() == 2 && bulk.strandedCopies() == 4L / faces,
                        "the copies begun are known: " + bulk.pushed() + " pushed, " + bulk.strandedCopies() + " stranded");
            }
        }
    }

    private static void world(String name, Random random, long[] seen) {        CopyInputs[] patterns = new CopyInputs[1 + random.nextInt(2)];
        for (int i = 0; i < patterns.length; i++) {
            patterns[i] = pattern(random);
        }
        Port kept = new Port(random.nextInt(6) == 0);
        int faces = random.nextInt(3) == 0 ? 2 + random.nextInt(4) : 1;
        long[] pace = new long[faces];
        for (int f = 0; f < faces; f++) {
            kept.add(new Machine(random));
            pace[f] = random.nextInt(4) == 0 ? 0L : random.nextInt(random.nextBoolean() ? 40 : 3_000);
        }
        kept.rotation = random.nextInt(9);
        kept.inputs = inputs(patterns);
        Port ae2 = kept.copy();
        for (int tick = 1; tick <= TICKS; tick++) {
            long use = random.nextLong();
            for (Port port : List.of(kept, ae2)) {
                Random same = new Random(use);
                for (int f = 0; f < faces; f++) {
                    port.machines.get(f).uses(same, pace[f]);
                }
            }
            CopyInputs pattern = patterns[random.nextInt(patterns.length)];
            long copies = 1L + random.nextInt(random.nextBoolean() ? 6 : 1_500);
            boolean fluids = pattern.indexOf(keys[4]) >= 0 && pattern.indexOf(keys[5]) >= 0;
            if (fluids && !kept.aco$bulkTargets(tick).own(pattern)) {
                copies = 1L; // a stand-in does not show its tanks to be read, as a block does
            }
            seen[7] += fluids && copies > 1L ? 1L : 0L;
            long[] asked = {kept.asked(), ae2.asked()};
            boolean full = kept.aco$bulkTargets(tick).full(pattern);
            long pushed = new ProviderBulk(pattern).push(kept, copies, tick);
            check(!full || pushed == 0L, name + " tick " + tick + ": told full, took " + pushed);
            seen[6] += full ? 1L : 0L;
            long taken = 0L;
            while (taken < copies && ae2.push(pattern)) {
                taken++;
            }
            same(name + " tick " + tick, kept, ae2, pushed, taken);
            seen[0] += pushed;
            seen[1] += pushed == 0L ? 1L : 0L;
            seen[2] += kept.sendList.isEmpty() ? 0L : 1L;
            seen[3] += kept.blocking ? 1L : 0L;
            seen[4] += kept.asked() - asked[0];
            seen[5] += ae2.asked() - asked[1];
            kept.sendList.clear();
            ae2.sendList.clear();
            kept.sendDirection = null;
            ae2.sendDirection = null;
        }
    }

    private static void same(String where, Port kept, Port ae2, long pushed, long taken) {
        check(pushed == taken, where + ": " + pushed + " copies, AE2 pushes " + taken);
        for (int i = 0; i < kept.machines.size(); i++) {
            check(kept.machines.get(i).holds().equals(ae2.machines.get(i).holds()), where + ": machine " + i + " holds "
                    + kept.machines.get(i).holds() + ", AE2 leaves " + ae2.machines.get(i).holds());
        }
        check(kept.sendList.equals(ae2.sendList) && kept.sendDirection == ae2.sendDirection, where + ": the send list "
                + kept.sendList + ", AE2's " + ae2.sendList);
        check(kept.rotation == ae2.rotation, where + ": round robin " + kept.rotation + ", AE2's " + ae2.rotation);
    }

    private static CopyInputs pattern(Random random) {
        CopyInputs copy = new CopyInputs();
        int first = random.nextInt(4);
        copy.add(keys[first], 1L + random.nextInt(random.nextBoolean() ? 2 : 50));
        if (random.nextInt(2) == 0) {
            copy.add(keys[random.nextInt(3) > 0 ? 4 + random.nextInt(2) : (first + 1) % 4], 1L + random.nextInt(60));
        }
        if (random.nextInt(5) < 2) {
            copy.add(keys[4 + random.nextInt(2)], 1L + random.nextInt(random.nextBoolean() ? 20 : 400));
        }
        for (int more = random.nextInt(4) == 0 ? 1 + random.nextInt(2) : 0; more > 0; more--) {
            AEKey key = keys[random.nextInt(4)];
            if (copy.indexOf(key) < 0) {
                copy.add(key, 1L + random.nextInt(random.nextBoolean() ? 3 : 90));
            }
        }
        if (random.nextInt(8) == 0) {
            CopyInputs turned = new CopyInputs();
            for (int i = copy.size() - 1; i >= 0; i--) {
                turned.add(copy.key(i), copy.amount(i));
            }
            return turned;
        }
        return copy;
    }

    private static Set<AEKey> inputs(CopyInputs[] patterns) {
        Set<AEKey> inputs = new HashSet<>();
        for (CopyInputs pattern : patterns) {
            for (int i = 0; i < pattern.size(); i++) {
                inputs.add(pattern.key(i).dropSecondary());
            }
        }
        return inputs;
    }

    /** One to three tanks: a fluid goes on top of its own first, then into the empty ones. */
    private static final class Tanks implements IFluidHandler {
        private final FluidTank[] tanks;

        Tanks(Random random) {
            tanks = new FluidTank[random.nextBoolean() ? 2 + random.nextInt(2) : 1];
            for (int i = 0; i < tanks.length; i++) {
                tanks[i] = new FluidTank(1 + random.nextInt(5_000));
            }
        }

        Tanks(Tanks other) {
            tanks = new FluidTank[other.tanks.length];
            for (int i = 0; i < tanks.length; i++) {
                tanks[i] = new FluidTank(other.tanks[i].getCapacity());
            }
        }

        void drain(int each) {
            for (FluidTank tank : tanks) {
                tank.drain(each, FluidAction.EXECUTE);
            }
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            FluidStack left = resource.copy();
            for (int turn = 0; turn < 2; turn++) {
                for (FluidTank tank : tanks) {
                    if (!left.isEmpty() && tank.isEmpty() == (turn == 1) && (turn == 1 || tank.getFluid().isFluidEqual(resource))) {
                        left.shrink(tank.fill(left.copy(), action));
                    }
                }
            }
            return resource.getAmount() - left.getAmount();
        }

        @Override
        public int getTanks() {
            return tanks.length;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tanks[tank].getFluid();
        }

        @Override
        public int getTankCapacity(int tank) {
            return tanks[tank].getCapacity();
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return true;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int amount, FluidAction action) {
            return FluidStack.EMPTY;
        }
    }

    /** Slots, each for some items and with a limit of its own, that refuse an item while there is no recipe; and a tank. */
    private static final class Machine extends ItemStackHandler {
        private static final int[] LIMITS = {16, 64, 1_000, 1 << 30};
        private final int[] limits;
        private final List<Set<Item>> takes;
        private final Tanks tank;
        private Item blocked;
        private long asked;

        Machine(Random random) {
            super(1 + random.nextInt(5));
            limits = new int[getSlots()];
            takes = new ArrayList<>();
            boolean own = random.nextBoolean();
            for (int slot = 0; slot < limits.length; slot++) {
                limits[slot] = LIMITS[random.nextInt(LIMITS.length)];
                Set<Item> items = new HashSet<>();
                for (int k = 0; k < 4; k++) {
                    if (own ? k == slot : random.nextInt(3) > 0) {
                        items.add(((AEItemKey) keys[k]).getItem());
                    }
                }
                takes.add(items);
            }
            tank = new Tanks(random);
        }

        private Machine(Machine other) {
            super(other.getSlots());
            limits = other.limits;
            takes = other.takes;
            blocked = other.blocked;
            tank = new Tanks(other.tank);
        }

        @Override
        public int getSlotLimit(int slot) {
            return limits[slot];
        }

        @Override
        protected int getStackLimit(int slot, ItemStack stack) {
            return limits[slot];
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return takes.get(slot).contains(stack.getItem()) && stack.getItem() != blocked;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            asked++;
            return super.insertItem(slot, stack, simulate);
        }

        void uses(Random random, long pace) {
            for (int slot = 0; slot < getSlots(); slot++) {
                int used = (int) Math.min(getStackInSlot(slot).getCount(), random.nextInt((int) pace + 1));
                if (used > 0) {
                    int left = getStackInSlot(slot).getCount() - used;
                    stacks.set(slot, left == 0 ? ItemStack.EMPTY : getStackInSlot(slot).copyWithCount(left));
                }
            }
            tank.drain(random.nextInt((int) pace + 1));
            int next = random.nextInt(12);
            blocked = next < 4 ? ((AEItemKey) keys[next]).getItem() : null;
        }

        List<Object> holds() {
            List<Object> held = new ArrayList<>();
            for (int slot = 0; slot < getSlots(); slot++) {
                held.add(getStackInSlot(slot).getCount());
                held.add(getStackInSlot(slot).getItem());
            }
            for (int i = 0; i < tank.getTanks(); i++) {
                held.add(tank.getFluidInTank(i).getAmount());
                held.add(tank.getFluidInTank(i).getFluid());
            }
            return held;
        }

        /** As AE2 looks it up: a new adapter over the handlers of the block. */
        PatternProviderTarget look() {
            Map<AEKeyType, MEStorage> storages = new IdentityHashMap<>();
            storages.put(AEKeyType.items(), ExternalStorageFacade.of(this));
            storages.put(AEKeyType.fluids(), ExternalStorageFacade.of(tank));
            CompositeStorage storage = new CompositeStorage(storages);
            return new PatternProviderTarget() {
                @Override
                public long insert(AEKey what, long amount, Actionable type) {
                    return storage.insert(what, amount, type, IActionSource.empty());
                }

                @Override
                public boolean containsPatternInput(Set<AEKey> patternInputs) {
                    for (var stack : storage.getAvailableStacks()) {
                        if (patternInputs.contains(stack.getKey().dropSecondary())) {
                            return true;
                        }
                    }
                    return false;
                }
            };
        }
    }

    /** A provider whose targets are kept; and AE2's push per copy, with every adapter looked up at each. */
    private static final class Port implements BulkPort {
        private final List<Machine> machines = new ArrayList<>();
        private final List<KeptTargets.Kept> kept = new ArrayList<>();
        private final Map<AEKey, Long> sendList = new LinkedHashMap<>();
        private final BulkTargets cache = new BulkTargets();
        private final boolean blocking;
        private Set<AEKey> inputs;
        private Direction sendDirection;
        private int rotation;

        Port(boolean blocking) {
            this.blocking = blocking;
        }

        void add(Machine machine) {
            machines.add(machine);
            kept.add(KeptStandIn.of(machine.look(), new HandlerItemSlots(machine), machine.tank, machine::look));
        }

        Port copy() {
            Port copy = new Port(blocking);
            for (Machine machine : machines) {
                copy.add(new Machine(machine));
            }
            copy.rotation = rotation;
            copy.inputs = inputs;
            return copy;
        }

        long asked() {
            long sum = 0L;
            for (Machine machine : machines) {
                sum += machine.asked;
            }
            return sum;
        }

        @Override
        public boolean aco$bulkReady(IPatternDetails details, long tick) {
            return sendList.isEmpty();
        }

        @Override
        public BulkTargets aco$bulkTargets(long tick) {
            if (!cache.resolvedAt(tick)) {
                cache.begin(tick);
                for (int i = 0; i < kept.size(); i++) {
                    cache.add(SIDES[i], kept.get(i));
                }
                cache.seen().resolved(true, 0);
            }
            return cache;
        }

        @Override
        public boolean aco$bulkBlocking() {
            return blocking;
        }

        @Override
        public boolean aco$bulkHolds(PatternProviderTarget target) {
            return target.containsPatternInput(inputs);
        }

        @Override
        public int aco$bulkRotation() {
            return rotation;
        }

        @Override
        public boolean aco$bulkBusy() {
            return !sendList.isEmpty();
        }

        @Override
        public void aco$bulkQueue(AEKey what, long amount, Direction side) {
            sendList.merge(what, amount, Long::sum);
            sendDirection = side;
        }

        @Override
        public void aco$bulkPushed(IPatternDetails details, Direction side, int advance) {
            sendDirection = side;
            sendOut();
            rotation += advance;
        }

        @Override
        public void aco$bulkRotated(int advance) {
            rotation += advance;
        }

        private void sendOut() {
            PatternProviderTarget target = machines.get(sendDirection.ordinal()).look();
            for (AEKey key : List.copyOf(sendList.keySet())) {
                long left = sendList.get(key) - target.insert(key, sendList.get(key), Actionable.MODULATE);
                if (left <= 0L) {
                    sendList.remove(key);
                } else {
                    sendList.put(key, left);
                }
            }
            sendDirection = sendList.isEmpty() ? null : sendDirection;
        }

        /** {@code PatternProviderLogic.pushPattern} with every adapter looked up anew. */
        boolean push(CopyInputs copy) {
            if (!sendList.isEmpty()) {
                return false;
            }
            int count = machines.size();
            rotation = Math.floorMod(rotation, count);
            int start = rotation;
            for (int i = 0; i < count; i++) {
                int index = (start + i) % count;
                PatternProviderTarget target = machines.get(index).look();
                if (!(blocking && target.containsPatternInput(inputs)) && takesSome(target, copy)) {
                    for (int key = 0; key < copy.size(); key++) {
                        long inserted = target.insert(copy.key(key), copy.amount(key), Actionable.MODULATE);
                        if (inserted < copy.amount(key)) {
                            sendList.merge(copy.key(key), copy.amount(key) - inserted, Long::sum);
                        }
                    }
                    sendDirection = SIDES[index];
                    sendOut();
                    rotation = start + i + 1;
                    return true;
                }
            }
            return false;
        }

        private static boolean takesSome(PatternProviderTarget target, CopyInputs copy) {
            for (int key = 0; key < copy.size(); key++) {
                if (target.insert(copy.key(key), copy.amount(key), Actionable.SIMULATE) == 0L) {
                    return false;
                }
            }
            return true;
        }
    }
}
