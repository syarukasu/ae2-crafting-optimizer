package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRooms;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.patterns.AdvPatternDetails;

/**
 * AdvancedAE 1.3.5's {@code AdvPatternProviderLogic}, its push methods as their bytecode reads ({@code javap -c})
 * on modelled neighbours, and the same object as an {@link AdvDirectionalPort} as {@code AdvDirectionalBatchMixin}
 * implements it. Neighbour faces are wrappers made anew per lookup over slotted or shared inventories.
 */
final class AdvModel {
    private AdvModel() {
    }

    /** The provider. */
    static final class Logic implements AdvDirectionalPort, appeng.api.networking.crafting.ICraftingProvider {
        final EnumSet<Direction> sides = EnumSet.noneOf(Direction.class);
        final Map<Direction, Machine> neighbours = new EnumMap<>(Direction.class);
        final Set<Direction> craftingMachines = EnumSet.noneOf(Direction.class);
        final List<IPatternDetails> patterns = new ArrayList<>();
        final List<GenericStack> sendList = new ArrayList<>();
        final AdvTargets targets = new AdvTargets();
        Direction sendDirection;
        HashMap<AEKey, Direction> directionMap;
        int roundRobinIndex;
        boolean active = true;
        boolean blocking;
        LockCraftingMode lock = LockCraftingMode.NONE;
        /** Its {@code LOCK_CRAFTING_MODE} setting; {@link #lock} is what {@code getCraftingLockedReason} returns. */
        LockCraftingMode lockMode = LockCraftingMode.NONE;
        int adapterCalls;
        int sideCalls;
        int successes;

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return patterns;
        }

        @Override
        public boolean isBusy() {
            return !sendList.isEmpty();
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            if (!sendList.isEmpty() || !active || !patterns.contains(details)) {
                return false;
            }
            boolean adv = details instanceof AdvPatternDetails;
            if (lock != LockCraftingMode.NONE) {
                return false;
            }
            List<Direction> listed = new ArrayList<>();
            List<PatternProviderTarget> found = new ArrayList<>();
            for (Direction side : getActiveSides()) {
                if (craftingMachines.contains(side)) {
                    continue;
                }
                PatternProviderTarget target = findAdapter(side, null);
                if (target != null) {
                    listed.add(side);
                    found.add(target);
                }
            }
            if (!details.supportsPushInputsToExternalInventory()) {
                return false;
            }
            rearrange(listed);
            rearrangeTargets(found);
            for (int i = 0; i < listed.size(); i++) {
                Direction side = listed.get(i);
                PatternProviderTarget target = found.get(i);
                if (blocking && target.containsPatternInput(Set.of())) {
                    continue;
                }
                if (adv && ((AdvPatternDetails) details).directionalInputsSet()
                        && pushInputsDirectionally(side, inputs, (AdvPatternDetails) details)) {
                    return true;
                }
                if (acceptsAll(target, inputs)) {
                    details.pushInputsToExternalInventory(inputs, (what, amount) -> {
                        long inserted = target.insert(what, amount, Actionable.MODULATE);
                        if (inserted < amount) {
                            addToSendList(what, amount - inserted);
                        }
                    });
                    onPushPatternSuccess(details);
                    sendDirection = side;
                    directionMap = null;
                    sendStacksOut();
                    roundRobinIndex++;
                    return true;
                }
            }
            return false;
        }

        /** {@code rearrangeRoundRobin}, applied to both lists with one index update. */
        private int rotated = -1;

        private void rearrange(List<Direction> list) {
            if (list.isEmpty()) {
                rotated = -1;
                return;
            }
            roundRobinIndex %= list.size();
            rotated = roundRobinIndex;
            rotate(list, rotated);
        }

        private void rearrangeTargets(List<PatternProviderTarget> list) {
            if (rotated >= 0) {
                rotate(list, rotated);
            }
        }

        private static <T> void rotate(List<T> list, int index) {
            for (int i = 0; i < index; i++) {
                list.add(list.get(i));
            }
            list.subList(0, index).clear();
        }

        private boolean pushInputsDirectionally(Direction side, KeyCounter[] inputs, AdvPatternDetails details) {
            HashMap<AEKey, PatternProviderTarget> map = new HashMap<>();
            for (KeyCounter counter : inputs) {
                Direction face = details.getDirectionSideForInputKey(counter.getFirstKey());
                PatternProviderTarget target = findAdapter(side, face);
                map.put(counter.getFirstKey(), target);
                if (!acceptsItem(target, counter)) {
                    return false;
                }
            }
            details.pushInputsToExternalInventory(inputs, (what, amount) -> {
                PatternProviderTarget target = map.get(what);
                long inserted = target == null ? 0L : target.insert(what, amount, Actionable.MODULATE);
                if (inserted < amount) {
                    addToSendList(what, amount - inserted);
                }
            });
            onPushPatternSuccess((IPatternDetails) details);
            sendDirection = side;
            directionMap = details.getDirectionMap();
            sendStacksOut();
            roundRobinIndex++;
            return true;
        }

        private static boolean acceptsItem(PatternProviderTarget target, KeyCounter counter) {
            for (Object2LongMap.Entry<AEKey> entry : counter) {
                if (target == null || target.insert(entry.getKey(), entry.getLongValue(), Actionable.SIMULATE) == 0L) {
                    return false;
                }
            }
            return true;
        }

        private static boolean acceptsAll(PatternProviderTarget target, KeyCounter[] inputs) {
            for (KeyCounter counter : inputs) {
                for (Object2LongMap.Entry<AEKey> entry : counter) {
                    if (target.insert(entry.getKey(), entry.getLongValue(), Actionable.SIMULATE) == 0L) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** {@code onPushPatternSuccess}: a lock until a pulse or the result engages after each push. */
        void onPushPatternSuccess(IPatternDetails details) {
            successes++;
            if (lockMode == LockCraftingMode.LOCK_UNTIL_PULSE || lockMode == LockCraftingMode.LOCK_UNTIL_RESULT) {
                lock = lockMode;
            }
        }

        void addToSendList(AEKey what, long amount) {
            if (amount > 0L) {
                sendList.add(new GenericStack(what, amount));
            }
        }

        /** {@code sendStacksOut}: a face found for one stack stays the adapter for the stacks after it. */
        boolean sendStacksOut() {
            if (sendDirection == null) {
                if (!sendList.isEmpty()) {
                    throw new IllegalStateException("Invalid pattern provider state, this is a bug.");
                }
                return false;
            }
            PatternProviderTarget adapter = findAdapter(sendDirection, null);
            if (adapter == null) {
                return false;
            }
            boolean did = false;
            for (ListIterator<GenericStack> it = sendList.listIterator(); it.hasNext();) {
                GenericStack stack = it.next();
                if (directionMap != null) {
                    PatternProviderTarget face = findAdapter(sendDirection, directionMap.get(stack.what()));
                    adapter = face != null ? face : adapter;
                }
                long inserted = adapter.insert(stack.what(), stack.amount(), Actionable.MODULATE);
                if (inserted >= stack.amount()) {
                    it.remove();
                    did = true;
                } else if (inserted > 0L) {
                    it.set(new GenericStack(stack.what(), stack.amount() - inserted));
                    did = true;
                }
            }
            if (sendList.isEmpty()) {
                sendDirection = null;
                directionMap = null;
            }
            return did;
        }

        Set<Direction> getActiveSides() {
            sideCalls++;
            return EnumSet.copyOf(sides);
        }

        PatternProviderTarget findAdapter(Direction side, Direction face) {
            adapterCalls++;
            Machine machine = neighbours.get(side);
            return machine == null ? null : machine.face(face == null ? side.getOpposite() : face);
        }

        @Override
        public boolean aco$open(IPatternDetails details) {
            return sendList.isEmpty() && active && patterns.contains(details);
        }

        @Override
        public boolean aco$plain() {
            return lock == LockCraftingMode.NONE && !blocking && lockMode == LockCraftingMode.NONE;
        }

        @Override
        public Set<Direction> aco$activeSides() {
            return getActiveSides();
        }

        @Override
        public boolean aco$machineAt(Direction side) {
            return craftingMachines.contains(side);
        }

        @Override
        public net.minecraft.world.level.block.entity.BlockEntity aco$beside(Direction side) {
            return null;
        }

        @Override
        public PatternProviderTarget aco$adapter(Direction side, Direction face) {
            return findAdapter(side, face);
        }

        @Override
        public net.minecraft.world.level.block.entity.BlockEntity aco$host() {
            return null;
        }

        @Override
        public int aco$rotation() {
            return roundRobinIndex;
        }

        @Override
        public void aco$queue(AEKey what, long amount) {
            addToSendList(what, amount);
        }

        @Override
        public void aco$finished(IPatternDetails pattern, Direction side, int rotation) {
            onPushPatternSuccess(pattern);
            sendDirection = side;
            directionMap = pattern instanceof AdvPatternDetails adv && adv.directionalInputsSet() ? adv.getDirectionMap()
                    : null;
            sendStacksOut();
            roundRobinIndex = rotation;
        }

        @Override
        public void aco$repeated(IPatternDetails pattern, long times) {
            throw new AssertionError("nothing counts pushes here");
        }

        @Override
        public AdvTargets aco$targets() {
            return targets;
        }

        /** Everything a push can change, for comparison (slot order inside an inventory left out). */
        String state(IPatternDetails pattern) {
            StringBuilder out = new StringBuilder();
            for (Map.Entry<Direction, Machine> neighbour : neighbours.entrySet()) {
                out.append(neighbour.getKey()).append(neighbour.getValue().totals()).append(' ');
            }
            Object map = directionMap == null ? "null" : directionMap == ((AdvPatternDetails) pattern).getDirectionMap()
                    ? "pattern" : "other";
            return out.append("send ").append(sendList).append(" dir ").append(sendDirection).append(" map ").append(map)
                    .append(" rr ").append(roundRobinIndex).append(" lock ").append(lock).toString();
        }
    }

    /** A neighbour block: each face reaches one inventory (or none); faces may share one. */
    public static final class Machine {
        final Map<Direction, Inventory> faces = new EnumMap<>(Direction.class);
        int throwAt = -1;
        int modulates;

        PatternProviderTarget face(Direction face) {
            Inventory inventory = faces.get(face);
            return inventory == null ? null : new Face(this, inventory);
        }

        String totals() {
            StringBuilder out = new StringBuilder("{");
            for (Inventory inventory : new java.util.LinkedHashSet<>(faces.values())) {
                out.append(inventory.totals()).append(';');
            }
            return out.append('}').toString();
        }
    }

    /** A wrapper made anew per lookup, as AdvancedAE's target cache makes one. */
    private record Face(Machine machine, Inventory inventory) implements PatternProviderTarget, TargetCells, SlotRooms {
        @Override
        public int shape() {
            return OPAQUE;
        }

        @Override
        public long of(AEItemKey item) {
            return Math.max(SlotRooms.STACKS.of(item), inventory.limit);
        }

        @Override
        public long onTop(AEItemKey item) {
            return inventory.onTop(item);
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            if (mode == Actionable.MODULATE && ++machine.modulates == machine.throwAt) {
                throw new IllegalStateException("machine refused");
            }
            return inventory.insert(what, amount, mode == Actionable.SIMULATE);
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            return !inventory.totals().isEmpty();
        }
    }

    /** An inventory: {@code slots} slots of at most {@code limit} each; or, with no slots, one shared budget. */
    static final class Inventory {
        final int slots;
        final long limit;
        final AEKey[] keys;
        final long[] counts;
        long budget;

        Inventory(int slots, long limit) {
            this.slots = slots;
            this.limit = limit;
            this.keys = new AEKey[Math.max(slots, 0)];
            this.counts = new long[Math.max(slots, 0)];
        }

        /** One budget shared by every key and type (an energy-like or mixed tank). */
        static Inventory budget(long units) {
            Inventory inventory = new Inventory(0, 0L);
            inventory.budget = units;
            return inventory;
        }

        long insert(AEKey what, long amount, boolean simulate) {
            if (slots == 0) {
                long fit = Math.min(amount, budget - used());
                if (!simulate && fit > 0L) {
                    add(what, fit);
                }
                return Math.max(fit, 0L);
            }
            AEKey[] k = simulate ? keys.clone() : keys;
            long[] c = simulate ? counts.clone() : counts;
            long left = amount;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < slots && left > 0L; i++) {
                    if (pass == 0 ? what.equals(k[i]) : k[i] == null) {
                        long add = Math.min(limit - c[i], left);
                        k[i] = what;
                        c[i] += add;
                        left -= add;
                    }
                }
            }
            return amount - left;
        }

        /** What goes on top of {@code what} in the slot {@link #insert} fills first; 0 when it starts a slot. */
        long onTop(AEKey what) {
            for (int i = 0; i < slots; i++) {
                if (what.equals(keys[i]) && counts[i] < limit) {
                    return limit - counts[i];
                }
            }
            return 0L;
        }

        private final Map<AEKey, Long> pool = new LinkedHashMap<>();

        private void add(AEKey what, long amount) {
            pool.merge(what, amount, Long::sum);
        }

        private long used() {
            long used = 0L;
            for (long amount : pool.values()) {
                used += amount;
            }
            return used;
        }

        Map<String, Long> totals() {
            Map<String, Long> totals = new java.util.TreeMap<>();
            for (int i = 0; i < slots; i++) {
                if (keys[i] != null && counts[i] > 0L) {
                    totals.merge(keys[i].toString(), counts[i], Long::sum);
                }
            }
            pool.forEach((key, amount) -> totals.merge(key.toString(), amount, Long::sum));
            return totals;
        }
    }
}
