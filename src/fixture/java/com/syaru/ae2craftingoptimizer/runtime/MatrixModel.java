package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.inventories.InternalInventory;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.util.inv.AppEngInternalInventory;
import appeng.util.inv.InternalInventoryHost;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixViews;
import com.syaru.ae2craftingoptimizer.mixin.InternalInventoryStacksAccessor;
import com.syaru.ae2craftingoptimizer.mixin.MatrixThreadMixin;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/**
 * A pre-cache ExtendedAE assembler matrix (1.4.12, whose matrix slices equal the pack's 1.4.15), method for
 * method as its bytecode reads ({@code javap -c}), on AE2's real {@link AppEngInternalInventory} and real
 * {@code AECraftingPattern} fill. The vanilla path is the matrix's own {@code pushPattern} per copy; the batch
 * path drives the same objects through {@link MatrixViews}, whose crafting thread is the real
 * {@link MatrixThreadMixin} (subclassed, as no mixin is applied in a fixture).
 */
final class MatrixModel {
    private MatrixModel() {
    }

    /** {@code TileAssemblerMatrixPattern}: the gate of its {@code pushPattern}, then the cluster. */
    public static class Host implements MatrixViews.Host {
        final List<IPatternDetails> patterns = new ArrayList<>();
        final Cluster cluster = new Cluster(this);
        /** Whether a thread's grid fill is ACO's {@code CraftingSlots} fill ({@code CraftingGridFillMixin}). */
        boolean slotsFill;
        boolean formed = true;
        boolean active = true;

        boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            if (!formed || !active || !patterns.contains(details)) {
                return false;
            }
            return cluster.pushCraftingJob(details, inputs);
        }

        @Override
        public boolean aco$accepts(IPatternDetails details) {
            return formed && active && patterns.contains(details);
        }

        @Override
        public MatrixViews.Cluster aco$cluster() {
            return formed ? cluster : null;
        }
    }

    /** {@code ClusterAssemblerMatrix}: available and busy crafters, refiled by their used threads. */
    static final class Cluster implements MatrixViews.Cluster {
        final List<Crafter> crafters = new ArrayList<>();
        final Host host;
        /** The batch's refiles ({@code aco$refile}); the cluster's own {@code updateCrafter} counts none. */
        int refiles;
        /** Of those, the ones that filed the crafter as busy. */
        int fullRefiles;
        ReferenceOpenHashSet<Crafter> available = new ReferenceOpenHashSet<>();
        ReferenceOpenHashSet<Crafter> busy = new ReferenceOpenHashSet<>();
        Reference2IntOpenHashMap<Crafter> cache = new Reference2IntOpenHashMap<>();

        Cluster(Host host) {
            this.host = host;
        }

        /** Forms the matrix anew: every crafter added in order, as the multiblock calculator adds them. */
        void form() {
            available = new ReferenceOpenHashSet<>();
            busy = new ReferenceOpenHashSet<>();
            cache = new Reference2IntOpenHashMap<>();
            for (Crafter crafter : crafters) {
                addCrafter(crafter);
            }
        }

        void addCrafter(Crafter crafter) {
            if (crafter.usedThread() < 8) {
                available.add(crafter);
            } else {
                busy.add(crafter);
            }
        }

        void updateCrafter(Crafter crafter) {
            if (cache.containsKey(crafter) && cache.getInt(crafter) == crafter.usedThread()) {
                return;
            }
            cache.put(crafter, crafter.usedThread());
            available.remove(crafter);
            busy.remove(crafter);
            addCrafter(crafter);
        }

        Crafter getAvailableCrafter() {
            return available.isEmpty() ? null : available.iterator().next();
        }

        boolean pushCraftingJob(IPatternDetails details, KeyCounter[] inputs) {
            Crafter crafter = getAvailableCrafter();
            return crafter != null && crafter.pushJob(details, inputs);
        }

        @Override
        public Object aco$crafter() {
            return getAvailableCrafter();
        }

        @Override
        public boolean aco$filed(Object crafter, int used) {
            return cache.containsKey((Crafter) crafter) && cache.getInt((Crafter) crafter) == used;
        }

        @Override
        public void aco$refile(Object crafter, int used, boolean free) {
            Crafter core = (Crafter) crafter;
            cache.put(core, used);
            available.remove(core);
            busy.remove(core);
            (free ? available : busy).add(core);
            refiles++;
            fullRefiles += free ? 0 : 1;
        }

        String snapshot() {
            StringBuilder out = new StringBuilder("available ");
            available.forEach(c -> out.append(c.index).append(','));
            out.append(" busy ");
            busy.forEach(c -> out.append(c.index).append(','));
            out.append(" cache ");
            for (Crafter crafter : crafters) {
                out.append(cache.containsKey(crafter) ? cache.getInt(crafter) : -1).append(',');
            }
            return out.toString();
        }
    }

    /** {@code TileAssemblerMatrixCrafter} (pre-cache): eight threads, their inventories' host. */
    static final class Crafter implements InternalInventoryHost, MatrixViews.Crafter {
        final Core[] threads = new Core[8];
        final Cluster cluster;
        final int index;
        int saves;
        public int events;
        int wakes;
        int usedCalls;
        short states;

        Crafter(Cluster cluster, int index) {
            this.cluster = cluster;
            this.index = index;
            for (int i = 0; i < threads.length; i++) {
                threads[i] = new Core(this, i);
            }
        }

        void reset() {
            saves = 0;
            events = 0;
            wakes = 0;
            usedCalls = 0;
            states = 0;
            for (Core thread : threads) {
                thread.reset();
            }
        }

        /** {@code usedThread}: a thread counts with a current pattern or any stack in its internal inventory. */
        int usedThread() {
            int used = 0;
            usedCalls++;
            for (Core thread : threads) {
                if (thread.getCurrentPattern() != null) {
                    used++;
                } else if (!thread.getInternalInventory().isEmpty()) {
                    used++;
                }
            }
            return used;
        }

        boolean pushJob(IPatternDetails details, KeyCounter[] inputs) {
            for (Core thread : threads) {
                if (thread.acceptJob(details, inputs, Direction.DOWN)) {
                    cluster.updateCrafter(this);
                    return true;
                }
            }
            return false;
        }

        /** {@code changeState}: the bit of thread {@code id}; the grid is alerted when the first one rises. */
        void changeState(int id, boolean on) {
            boolean was = states > 0;
            states = (short) (on ? states | 1 << id : states & ~(1 << id));
            if (on && !was || !on && was && states <= 0) {
                wakes++;
            }
        }

        @Override
        public void saveChanges() {
            saves++;
        }

        @Override
        public void onChangeInventory(InternalInventory inv, int slot) {
            events++;
            for (Core thread : threads) {
                if (thread.gridInv() == inv) {
                    thread.recalculatePlan();
                    return;
                }
            }
        }

        @Override
        public boolean isClientSide() {
            return false;
        }

        @Override
        public int aco$used() {
            return usedThread();
        }

        @Override
        public int aco$freeFrom(int from) {
            for (int index = from; index < threads.length; index++) {
                if (MatrixViews.free(threads[index]) != null) {
                    return index;
                }
            }
            return -1;
        }

        @Override
        public MatrixViews.Worker aco$thread(int index) {
            return threads[index];
        }

        @Override
        public void aco$changed() {
            saveChanges();
        }
    }

    /**
     * {@code CraftingThread} with {@code CraftingMatrixThread}'s {@code hasMats}: the real
     * {@link MatrixThreadMixin}, whose shadow fields stand for the thread's own; the vanilla methods below
     * read and write the same fields.
     */
    static final class Core extends MatrixThreadMixin {
        private static final Map<String, Field> FIELDS = new java.util.HashMap<>();
        final Crafter host;
        final int id;
        boolean isAwake;
        double progress;

        Core(Crafter host, int id) {
            this.host = host;
            this.id = id;
            reset();
        }

        void reset() {
            set("myPattern", ItemStack.EMPTY);
            set("gridInv", new Inventory(host));
            set("myPlan", null);
            set("forcePlan", false);
            set("pushDirection", null);
            set("reboot", true);
            isAwake = false;
            progress = 0;
        }

        AppEngInternalInventory gridInv() {
            return (AppEngInternalInventory) get("gridInv");
        }

        @Override
        public IMolecularAssemblerSupportedPattern getCurrentPattern() {
            return host.isClientSide() ? null : (IMolecularAssemblerSupportedPattern) get("myPlan");
        }

        public InternalInventory getInternalInventory() {
            return gridInv();
        }

        /** A state packs can reach: a plan kept with an empty grid, free to take a job, counted as used. */
        void stalePlan(IMolecularAssemblerSupportedPattern plan) {
            set("myPlan", plan);
            set("forcePlan", true);
        }

        /** A pattern item read from NBT and not yet decoded: not free, not counted as used. */
        void pendingPattern(ItemStack pattern) {
            set("myPattern", pattern);
        }

        boolean acceptJob(IPatternDetails details, KeyCounter[] inputs, Direction side) {
            if (((ItemStack) get("myPattern")).isEmpty() && gridInv().isEmpty()
                    && details instanceof IMolecularAssemblerSupportedPattern plan) {
                set("forcePlan", true);
                set("myPlan", plan);
                set("pushDirection", side);
                fillGrid(inputs, plan);
                updateSleepiness();
                saveChanges();
                return true;
            }
            return false;
        }

        /** {@code CraftingThread.fillGrid}: AE2's fill through {@code setItemDirect}, then every row emptied. */
        void fillGrid(KeyCounter[] inputs, IMolecularAssemblerSupportedPattern plan) {
            boolean filled = host.cluster.host.slotsFill && plan instanceof AECraftingPattern crafting
                    && CraftingSlots.of(crafting, sparse(crafting)).fill(inputs, gridInv()::setItemDirect);
            if (!filled) {
                plan.fillCraftingGrid(inputs, gridInv()::setItemDirect);
            }
            for (KeyCounter row : inputs) {
                row.removeZeros();
                if (!row.isEmpty()) {
                    throw new RuntimeException("Could not fill grid with some items, including " + row.iterator().next());
                }
            }
        }

        private static int[] sparse(AECraftingPattern pattern) {
            try {
                Field field = AECraftingPattern.class.getDeclaredField("sparseToCompressed");
                field.setAccessible(true);
                return (int[]) field.get(pattern);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        void recalculatePlan() {
            set("reboot", true);
            if ((Boolean) get("forcePlan")) {
                return;
            }
            progress = 0;
            set("myPlan", null);
            set("myPattern", ItemStack.EMPTY);
            set("pushDirection", null);
            updateSleepiness();
        }

        @Override
        public void updateSleepiness() {
            boolean was = isAwake;
            isAwake = get("myPlan") != null && !gridInv().isEmpty() || !gridInv().getStackInSlot(9).isEmpty();
            if (was != isAwake) {
                host.changeState(id, isAwake);
            }
        }

        void saveChanges() {
            host.saveChanges();
        }

        /** A craft done ({@code onCraftingDone} with no remainder, then {@code reset}). */
        void finish() {
            for (int cell = 0; cell < 9; cell++) {
                gridInv().setItemDirect(cell, ItemStack.EMPTY);
            }
            set("forcePlan", false);
            set("myPlan", null);
            set("pushDirection", null);
            saveChanges();
            updateSleepiness();
        }

        boolean loaded() {
            return get("myPlan") != null;
        }

        String snapshot(IdentityHashMap<ItemStack, Boolean> seen) {
            StringBuilder out = new StringBuilder();
            out.append(get("myPattern") == ItemStack.EMPTY).append(' ').append(System.identityHashCode(get("myPlan")))
                    .append(' ').append(get("forcePlan")).append(' ').append(get("pushDirection")).append(' ')
                    .append(get("reboot")).append(' ').append(isAwake).append(' ').append(progress).append(" [");
            for (int slot = 0; slot < 10; slot++) {
                ItemStack stack = gridInv().getStackInSlot(slot);
                if (!stack.isEmpty() && seen.put(stack, Boolean.TRUE) != null) {
                    throw new AssertionError("a grid stack is shared between cells or threads");
                }
                out.append(stack.getItem()).append('x').append(stack.getCount()).append(stack.getTag()).append(';');
            }
            return out.append(']').toString();
        }

        private Object get(String name) {
            try {
                return field(name).get(this);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }

        private void set(String name, Object value) {
            try {
                field(name).set(this, value);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }

        private static Field field(String name) {
            return FIELDS.computeIfAbsent(name, n -> {
                try {
                    Field field = MatrixThreadMixin.class.getDeclaredField(n);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException e) {
                    throw new AssertionError(e);
                }
            });
        }
    }

    /**
     * AE2's own slot list as {@code NonNullList<ItemStack>} without an unchecked cast: a view whose get and set
     * go straight to the inventory's list (no copy, no event), so a write lands where {@code setItemDirect}
     * would put it, minus the event.
     */
    private static NonNullList<ItemStack> slots(Object list) {
        java.util.List<?> raw = (java.util.List<?>) list;
        java.util.List<ItemStack> view = new java.util.AbstractList<>() {
            @Override
            public ItemStack get(int index) {
                return (ItemStack) raw.get(index);
            }

            @Override
            public ItemStack set(int index, ItemStack element) {
                try {
                    return (ItemStack) java.util.List.class.getMethod("set", int.class, Object.class)
                            .invoke(raw, index, element);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }

            @Override
            public int size() {
                return raw.size();
            }
        };
        return new NonNullList<>(view, ItemStack.EMPTY) {
        };
    }

    /** AE2's plain inventory, unchanged, with the accessor the mixin config adds to it. */
    static final class Inventory extends AppEngInternalInventory implements InternalInventoryStacksAccessor {
        Inventory(InternalInventoryHost host) {
            super(host, 10, 1);
        }

        @Override
        public NonNullList<ItemStack> aco$stacks() {
            return slots(read("stacks"));
        }

        @Override
        public boolean aco$notifying() {
            return (Boolean) read("notifyingChanges");
        }

        @Override
        public boolean aco$events() {
            return eventsEnabled();
        }

        private Object read(String name) {
            try {
                Field field = AppEngInternalInventory.class.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(this);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }

    /** A slow-lane feed: the step's exact grid, its container items, fresh rows, and its receipt. */
    static final class Feed implements MatrixBatchPort.Feed {
        final CraftingSlots grid;
        final boolean containers;
        final Supplier<KeyCounter[]> fresh;
        long taken;
        long stranded;
        int rowsAsked;

        Feed(CraftingSlots grid, boolean containers, Supplier<KeyCounter[]> fresh) {
            this.grid = grid;
            this.containers = containers;
            this.fresh = fresh;
        }

        @Override
        public CraftingSlots exactGrid() {
            return grid;
        }

        @Override
        public boolean leavesContainers() {
            return containers;
        }

        @Override
        public KeyCounter[] rows() {
            rowsAsked++;
            return fresh.get();
        }

        @Override
        public void handing() {
            stranded = 1;
        }

        @Override
        public void handed(boolean took) {
            stranded = 0;
            taken += took ? 1 : 0;
        }
    }
}
