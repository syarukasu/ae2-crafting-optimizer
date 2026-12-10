package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * {@code CraftingSimulationState} with exact amounts: the same caches, the same order of operations
 * and the same "required extract" bookkeeping, with every amount a BigInteger.
 */
public abstract class BigSimState {
    private final BigCounter unmodified = new BigCounter();
    private final BigCounter modifiable = new BigCounter();
    private final BigCounter emitted = new BigCounter();
    private final BigCounter required = new BigCounter();
    private final Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> crafts =
            new Object2ObjectLinkedOpenHashMap<>();
    private final BigBytes bytes = new BigBytes();

    /** What the parent would give for {@code what}, all of it when {@code max} is null. */
    protected abstract BigInteger simulateExtractParent(AEKey what, BigInteger max);

    protected abstract Iterable<AEKey> findFuzzyParent(AEKey input);

    private void cacheFuzzy(AEKey what) {
        if (!unmodified.noFuzzy(what)) {
            return;
        }
        boolean insertedAny = false;
        for (AEKey keyToCache : findFuzzyParent(what)) {
            BigInteger extracted = simulateExtractParent(keyToCache, null);
            insertedAny |= extracted.signum() != 0;
            modifiable.add(keyToCache, extracted);
            unmodified.add(keyToCache, extracted);
        }
        if (!insertedAny) {
            unmodified.add(what, BigInteger.ZERO);
        }
    }

    void insert(AEKey what, BigInteger amount, boolean modulate) {
        cacheFuzzy(what);
        if (modulate) {
            modifiable.add(what, amount);
        }
    }

    private void updateRequired(AEKey key, BigInteger delta) {
        if (delta.signum() > 0) {
            required.set(key, delta.max(required.get(key)));
        }
    }

    /** {@code extract}; a null {@code amount} asks for everything cached. */
    BigInteger extract(AEKey what, BigInteger amount, boolean modulate) {
        cacheFuzzy(what);
        BigInteger cached = modifiable.get(what);
        if (cached.signum() == 0) {
            return BigInteger.ZERO;
        }
        BigInteger extracted = amount == null ? cached : cached.min(amount);
        if (modulate) {
            modifiable.add(what, extracted.negate());
        }
        updateRequired(what, unmodified.get(what).subtract(modifiable.get(what)));
        return extracted;
    }

    Iterable<AEKey> findFuzzyTemplates(AEKey input) {
        cacheFuzzy(input);
        return modifiable.fuzzy(input);
    }

    void emitItems(AEKey what, BigInteger amount) {
        emitted.add(what, amount);
    }

    BigBytes bytes() {
        return bytes;
    }

    void addCrafting(IPatternDetails details, BigInteger times) {
        crafts.merge(details, times, BigInteger::add);
    }

    void ignore(AEKey stack) {
        cacheFuzzy(stack);
        unmodified.set(stack, BigInteger.ZERO);
        modifiable.set(stack, BigInteger.ZERO);
    }

    /** {@code applyDiff}: moves this child's changes into {@code parent}. */
    void applyDiff(BigSimState parent) {
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : required.entries()) {
            AEKey key = entry.getKey();
            parent.updateRequired(key, parent.unmodified.get(key).subtract(parent.modifiable.get(key))
                    .add(entry.getValue()));
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : modifiable.entries()) {
            moveDelta(parent, entry.getKey(), entry.getValue().subtract(unmodified.get(entry.getKey())));
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : emitted.entries()) {
            parent.emitItems(entry.getKey(), entry.getValue());
        }
        parent.bytes.addAll(bytes);
        for (Object2ObjectMap.Entry<IPatternDetails, BigInteger> entry : crafts.object2ObjectEntrySet()) {
            parent.addCrafting(entry.getKey(), entry.getValue());
        }
    }

    private static void moveDelta(BigSimState parent, AEKey key, BigInteger delta) {
        if (delta.signum() > 0) {
            parent.insert(key, delta, true);
        } else if (delta.signum() < 0 && !parent.extract(key, delta.negate(), true).equals(delta.negate())) {
            throw new IllegalStateException("Failed to extract from parent. This is a bug!");
        }
    }

    BigCounter required() {
        return required;
    }

    BigCounter emitted() {
        return emitted;
    }

    Object2ObjectLinkedOpenHashMap<IPatternDetails, BigInteger> crafts() {
        return crafts;
    }

    /** Whether a cached, emitted or required amount ever left the long range. */
    boolean wide() {
        return unmodified.wide() || modifiable.wide() || emitted.wide() || required.wide();
    }

    /** A child state whose parent is this state ({@code ChildCraftingSimulationState}). */
    BigSimState child() {
        return new Child(this);
    }

    private static final class Child extends BigSimState {
        private final BigSimState parent;

        Child(BigSimState parent) {
            this.parent = parent;
        }

        @Override
        protected BigInteger simulateExtractParent(AEKey what, BigInteger max) {
            return parent.extract(what, max, false);
        }

        @Override
        protected Iterable<AEKey> findFuzzyParent(AEKey input) {
            return parent.findFuzzyTemplates(input);
        }
    }
}
