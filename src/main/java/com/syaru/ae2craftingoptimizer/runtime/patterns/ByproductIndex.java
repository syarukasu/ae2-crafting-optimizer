package com.syaru.ae2craftingoptimizer.runtime.patterns;

import appeng.api.config.FuzzyMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.AEKeyFilter;
import com.syaru.ae2craftingoptimizer.api.ControlPatterns;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.math.BigInteger;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The patterns of a network by what they make besides their first output, which is all AE2 lists them by: an item, fluid or
 * chemical that a pattern makes on the side can so be ordered and planned as any other output. They come after the
 * patterns that make the key first, by their provider's priority. What a pattern only gives back of what it takes (a mold,
 * a catalyst) is not made by it. Made anew after the network's patterns changed; never changed once made.
 */
public final class ByproductIndex {
    private final Map<AEKey, List<IPatternDetails>> patterns = new Object2ObjectOpenHashMap<>();
    /** The keys above, for AE2's fuzzy search. */
    private final KeyCounter keys = new KeyCounter();

    /** The index of the patterns in {@code methods}, each with its providers. */
    public ByproductIndex(Map<IPatternDetails, ? extends Iterable<ICraftingProvider>> methods) {
        List<Listed> listed = new ObjectArrayList<>(methods.size());
        for (Map.Entry<IPatternDetails, ? extends Iterable<ICraftingProvider>> entry : methods.entrySet()) {
            if (entry.getKey().getOutputs().length > 1 && !ControlPatterns.control(entry.getKey())) {
                listed.add(Listed.of(entry.getKey(), entry.getValue()));
            }
        }
        listed.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        for (Listed one : listed) {
            add(one.pattern());
        }
    }

    /** A pattern with the highest priority of its providers. */
    private record Listed(IPatternDetails pattern, int priority) {
        static Listed of(IPatternDetails pattern, Iterable<ICraftingProvider> providers) {
            int highest = Integer.MIN_VALUE;
            for (ICraftingProvider provider : providers) {
                highest = Math.max(highest, provider.getPatternPriority());
            }
            return new Listed(pattern, highest);
        }
    }

    private void add(IPatternDetails pattern) {
        AEKey first = pattern.getPrimaryOutput().what();
        ObjectOpenHashSet<AEKey> seen = new ObjectOpenHashSet<>();
        for (GenericStack output : pattern.getOutputs()) {
            AEKey key = output.what();
            if (!key.equals(first) && seen.add(key) && net(pattern, key).signum() > 0) {
                list(key, pattern);
            }
        }
    }

    private void list(AEKey key, IPatternDetails pattern) {
        patterns.computeIfAbsent(key, ignored -> new ObjectArrayList<>()).add(pattern);
        keys.add(key, 1);
    }

    /** What a craft of {@code pattern} makes of {@code key} beyond what it takes of it. */
    private static BigInteger net(IPatternDetails pattern, AEKey key) {
        BigInteger net = BigInteger.ZERO;
        for (GenericStack output : pattern.getOutputs()) {
            net = key.equals(output.what()) ? net.add(BigInteger.valueOf(output.amount())) : net;
        }
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            GenericStack stack = input.getPossibleInputs()[0];
            net = key.equals(stack.what()) ? net.subtract(BigInteger.valueOf(stack.amount())
                    .multiply(BigInteger.valueOf(input.getMultiplier()))) : net;
        }
        return net;
    }

    /** {@code listed}, the patterns that make {@code key} first, and after them those that make it on the side. */
    public Collection<IPatternDetails> withPatterns(AEKey key, Collection<IPatternDetails> listed) {
        List<IPatternDetails> more = patterns.get(key);
        if (more == null) {
            return listed;
        }
        ObjectLinkedOpenHashSet<IPatternDetails> all = new ObjectLinkedOpenHashSet<>(listed);
        all.addAll(more);
        return List.copyOf(all);
    }

    /**
     * {@code listed} and every key made on the side that {@code filter} takes (null: every one). A {@link HashSet} is the
     * one AE2 made for this answer: it takes them itself.
     */
    public Set<AEKey> withKeys(Set<AEKey> listed, AEKeyFilter filter) {
        if (patterns.isEmpty()) {
            return listed;
        }
        Set<AEKey> all = listed instanceof HashSet ? listed : new ObjectOpenHashSet<>(listed);
        for (AEKey key : patterns.keySet()) {
            if (filter == null || filter.matches(key)) {
                all.add(key);
            }
        }
        return listed instanceof HashSet ? listed : Collections.unmodifiableSet(all);
    }

    /** The first variant of {@code key} made on the side that {@code filter} takes, or null. */
    public AEKey fuzzy(AEKey key, AEKeyFilter filter) {
        for (Object2LongMap.Entry<AEKey> entry : keys.findFuzzy(key, FuzzyMode.IGNORE_ALL)) {
            if (filter.matches(entry.getKey())) {
                return entry.getKey();
            }
        }
        return null;
    }
}