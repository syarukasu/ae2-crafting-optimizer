package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/** AE2 still owns provider bindings and the shared iterator in each bound value. */
public final class NativeCraftingProviderIndex extends HashMap<IPatternDetails, Iterable<ICraftingProvider>> {
    private static final long serialVersionUID = 1L;
    private static final int MAX_CACHED_ROUTES = 256;
    private static final Iterable<ICraftingProvider> NO_ROUTE = Set.of();

    private final Thread owner = Thread.currentThread();
    private final IdentityHashMap<Object, Iterable<ICraftingProvider>> aliases = new IdentityHashMap<>();
    private volatile boolean revoked;
    private int mutations;
    private boolean processingVerified;
    private boolean craftingVerified;

    @Override
    public Iterable<ICraftingProvider> get(Object pattern) {
        if (revoked || Thread.currentThread() != owner || mutations != 0
                || !MekanismIngressProfile.active()) return super.get(pattern);
        var alias = aliases.get(pattern);
        if (alias != null) return alias == NO_ROUTE ? null : alias;

        var route = super.get(pattern);
        if (!revoked && stableKey(pattern)) {
            if (aliases.size() == MAX_CACHED_ROUTES) aliases.clear();
            aliases.put(pattern, route == null ? NO_ROUTE : route);
        }
        return route;
    }

    private boolean stableKey(Object pattern) {
        if (pattern == null) return false;
        var type = pattern.getClass();
        if (type == AEProcessingPattern.class) {
            if (!processingVerified) {
                processingVerified = MekanismIngressProfile.verified(AEItemKey.class)
                        && MekanismIngressProfile.verified(type);
            }
            return processingVerified;
        }
        if (type == AECraftingPattern.class) {
            if (!craftingVerified) {
                craftingVerified = MekanismIngressProfile.verified(AEItemKey.class)
                        && MekanismIngressProfile.verified(type);
            }
            return craftingVerified;
        }
        return false;
    }

    // The pinned registry adds and removes bindings with computeIfAbsent/computeIfPresent.
    // During either method a foreign provider/key may call back into this same registry.
    @Override
    public Iterable<ICraftingProvider> computeIfAbsent(IPatternDetails key,
            Function<? super IPatternDetails, ? extends Iterable<ICraftingProvider>> function) {
        beginMutation();
        try {
            return super.computeIfAbsent(key, function);
        } finally {
            endMutation();
        }
    }

    @Override
    public Iterable<ICraftingProvider> computeIfPresent(IPatternDetails key,
            BiFunction<? super IPatternDetails, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        beginMutation();
        try {
            return super.computeIfPresent(key, function);
        } finally {
            endMutation();
        }
    }

    private void beginMutation() {
        if (Thread.currentThread() != owner) {
            revoked = true;
            return;
        }
        if (mutations++ == 0) aliases.clear();
    }

    private void endMutation() {
        if (Thread.currentThread() == owner) mutations--;
    }

    // A transformed registry using any other mutation API (or handing out a live view)
    // can continue using the native map. Once exposed, a view may mutate it at any time.
    @Override public Iterable<ICraftingProvider> put(IPatternDetails key, Iterable<ICraftingProvider> value) {
        revoked = true;
        return super.put(key, value);
    }

    @Override public void putAll(Map<? extends IPatternDetails, ? extends Iterable<ICraftingProvider>> values) {
        revoked = true;
        super.putAll(values);
    }

    @Override public Iterable<ICraftingProvider> putIfAbsent(IPatternDetails key, Iterable<ICraftingProvider> value) {
        revoked = true;
        return super.putIfAbsent(key, value);
    }

    @Override public Iterable<ICraftingProvider> remove(Object key) {
        revoked = true;
        return super.remove(key);
    }

    @Override public boolean remove(Object key, Object value) {
        revoked = true;
        return super.remove(key, value);
    }

    @Override public Iterable<ICraftingProvider> replace(IPatternDetails key, Iterable<ICraftingProvider> value) {
        revoked = true;
        return super.replace(key, value);
    }

    @Override public boolean replace(IPatternDetails key, Iterable<ICraftingProvider> oldValue,
            Iterable<ICraftingProvider> newValue) {
        revoked = true;
        return super.replace(key, oldValue, newValue);
    }

    @Override public void replaceAll(
            BiFunction<? super IPatternDetails, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        revoked = true;
        super.replaceAll(function);
    }

    @Override public Iterable<ICraftingProvider> compute(IPatternDetails key,
            BiFunction<? super IPatternDetails, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        revoked = true;
        return super.compute(key, function);
    }

    @Override public Iterable<ICraftingProvider> merge(IPatternDetails key, Iterable<ICraftingProvider> value,
            BiFunction<? super Iterable<ICraftingProvider>, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        revoked = true;
        return super.merge(key, value, function);
    }

    @Override public void clear() {
        revoked = true;
        super.clear();
    }

    @Override public Set<IPatternDetails> keySet() {
        revoked = true;
        return super.keySet();
    }

    @Override public Collection<Iterable<ICraftingProvider>> values() {
        revoked = true;
        return super.values();
    }

    @Override public Set<Map.Entry<IPatternDetails, Iterable<ICraftingProvider>>> entrySet() {
        revoked = true;
        return super.entrySet();
    }

    @Override public Object clone() {
        // HashMap's clone shares subclass fields before rebuilding the underlying table.
        revoked = true;
        return super.clone();
    }
}
