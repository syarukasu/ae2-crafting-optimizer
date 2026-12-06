package com.syaru.ae2craftingoptimizer.mekanism;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.lib.inventory.HashedItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.server.ServerLifecycleHooks;

/** The normal-material membership of a single recipe owner, published with its canonical tables. */
public final class FactoryMaterialProgram {
    public interface Source {
        FactoryMaterialProgram aco$factoryProgram();
        boolean aco$containsFactoryStack(ItemStack stack);
        MekanismRecipe aco$findFactoryStack(ItemStack stack, Predicate<MekanismRecipe> predicate);
    }
    public interface Ordinary {
        boolean aco$hasCanonicalOrdinaryTable();
        boolean aco$lookupOrdinaryItem(Item item);
        MekanismRecipe aco$findOrdinaryRecipe(Item item, Predicate<MekanismRecipe> predicate);
        MekanismRecipe aco$searchOriginalBucket(Collection<MekanismRecipe> bucket, Predicate<MekanismRecipe> predicate);
    }

    private static final ClassValue<Boolean> IDENTITY_KEY = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return !Comparable.class.isAssignableFrom(type)
                        && type.getMethod("hashCode").getDeclaringClass() == Object.class
                        && type.getMethod("equals", Object.class).getDeclaringClass() == Object.class;
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                return false;
            }
        }
    };

    public static final class Row {
        private final Set<?> bucket;
        private MekanismRecipe[] order;

        private Row(Set<?> bucket) { this.bucket = bucket; }

        @SuppressWarnings("unchecked")
        public MekanismRecipe first(Predicate<MekanismRecipe> predicate) {
            Objects.requireNonNull(predicate);
            int originalSize = bucket.size();
            Set<MekanismRecipe> recipes = (Set<MekanismRecipe>) bucket;
            // A comparator can throw while HashMap converts a long collision chain to a tree,
            // after it has linked nodes but before size/modCount advance. Keep those buckets native.
            if (originalSize > 7) return recipes.stream().filter(predicate).findFirst().orElse(null);
            return firstCompiled(recipes, originalSize, predicate);
        }

        private MekanismRecipe firstCompiled(Set<MekanismRecipe> recipes, int originalSize, Predicate<MekanismRecipe> predicate) {
            if (order == null || order.length != originalSize) {
                // Use precisely the cursor traversed by a native sequential/short-circuit findFirst.
                var cursor = recipes.spliterator();
                MekanismRecipe[] collected = new MekanismRecipe[originalSize];
                for (int index = 0; index < collected.length; index++) {
                    final int position = index;
                    if (!cursor.tryAdvance(recipe -> collected[position] = recipe))
                        throw new ConcurrentModificationException();
                }
                order = collected;
            }
            // Hold the snapshot across callbacks even if a nested query publishes a newer one.
            MekanismRecipe[] visit = order;
            for (MekanismRecipe recipe : visit) {
                boolean accepted = predicate.test(recipe);
                // Sequential findFirst uses KeySpliterator.tryAdvance, which checks modCount after
                // each action. The canonical bucket can only gain entries, never lose or replace them.
                if (bucket.size() != originalSize) throw new ConcurrentModificationException();
                if (accepted) return Objects.requireNonNull(recipe);
            }
            return null;
        }
    }

    private final IdentityHashMap<Item, Row> regular = new IdentityHashMap<>();
    private final IntOpenHashSet strictHashes = new IntOpenHashSet();
    private volatile Thread writer;
    private volatile boolean opaque;
    private int mutations;
    private Item warm;
    private Row warmRow;

    public static boolean dedicatedServerThread() {
        if (FMLEnvironment.dist != Dist.DEDICATED_SERVER) return false;
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    public void begin(boolean dedicatedServerThread) {
        if (opaque) return;
        if (!dedicatedServerThread || (writer != null && writer != Thread.currentThread())) {
            opaque = true;
            return;
        }
        writer = Thread.currentThread();
        mutations++;
        warm = null;
        warmRow = null;
    }
    public void end() { if (writer == Thread.currentThread() && mutations > 0) mutations--; }
    public void recordRegular(Object key, Set<?> bucket) {
        if (!opaque && writer == Thread.currentThread() && mutations != 0
                && key instanceof Item item && bucket.getClass() == HashSet.class && IDENTITY_KEY.get(item.getClass())) {
            Row existing = regular.get(item);
            if (existing == null || existing.bucket != bucket) regular.put(item, new Row(bucket));
        }
    }
    public void recordStrict(Object key, boolean readableHash) {
        if (opaque || writer != Thread.currentThread() || mutations == 0) return;
        if (!readableHash || key == null || key.getClass() != HashedItem.class) { opaque = true; return; }
        // The canonical HashMap stores this hash even if somebody later changes the registered stack.
        strictHashes.add(key.hashCode());
    }
    public void clearRegular(boolean dedicatedServerThread) {
        if (!dedicatedServerThread || (writer != null && writer != Thread.currentThread())) {
            opaque = true;
            return;
        }
        warm = null;
        warmRow = null;
        regular.clear();
    }
    public void clearedStrict() {
        warm = null;
        warmRow = null;
        // An enclosing registration may still publish its key after this clear.
        if (writer == Thread.currentThread() && mutations == 0) strictHashes.clear();
    }
    public boolean available() {
        return !opaque && writer == Thread.currentThread() && mutations == 0;
    }
    public Row proof(Item item, int hash) {
        if (!available() || item == null) return null;
        if (item == warm) return warmRow;
        Row row = regular.get(item);
        if (row == null || strictHashes.contains(hash)) return null;
        warm = item;
        warmRow = row;
        return row;
    }
}
