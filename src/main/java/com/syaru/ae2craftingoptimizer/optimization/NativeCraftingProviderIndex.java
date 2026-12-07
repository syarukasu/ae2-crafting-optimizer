package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.ProviderRouteOwnership;
import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/** The registry owns the cyclic lists. Trusted patterns point directly to the registry's active binding. */
public final class NativeCraftingProviderIndex extends HashMap<IPatternDetails, Iterable<ICraftingProvider>> {
    private static final long serialVersionUID = 1L;
    public interface PatternSlot {
        Binding aco$registeredProviderRoute();
        void aco$registeredProviderRoute(Object writer, Binding binding);
    }
    private static final Object SLOT_WRITER = new Object();
    public static boolean mayPublish(Object writer) { return writer == SLOT_WRITER; }

    public static final class Binding extends WeakReference<Iterable<ICraftingProvider>> {
        private final Object network;
        private boolean retired;
        private Binding(Object network, Iterable<ICraftingProvider> route) { super(route); this.network = network; }
    }

    // This token has no back reference to the index or a world. The index alone owns the live route map.
    private final Object network = new Object();
    private final Thread owner = Thread.currentThread();
    private final IdentityHashMap<Iterable<ICraftingProvider>, Binding> registrations = new IdentityHashMap<>();
    private Class<?> advancedProcessingType;
    private long generation;
    private int mutations;
    private volatile boolean revoked;
    private boolean released;
    private boolean processingVerified, craftingVerified;

    @Override public Iterable<ICraftingProvider> get(Object key) {
        if (Thread.currentThread() != owner) return super.get(key);
        if (revoked) {
            releaseBindings();
            return super.get(key);
        }
        if (mutations != 0 || !stableKey(key)) return super.get(key);
        PatternSlot slot = (PatternSlot) key;
        Binding binding = slot.aco$registeredProviderRoute();
        // Recheck after certification. Binding.get() is the native weak-reference read
        // and cannot re-enter the owner thread; only revocation can arrive from another thread.
        if (binding != null && mutations == 0 && binding.network == network && !binding.retired) {
            Iterable<ICraftingProvider> route = binding.get();
            if (route != null && !revoked) return route;
        }
        if (revoked) releaseBindings();
        long before = generation;
        Iterable<ICraftingProvider> route = super.get(key);
        if (route != null && before == generation && mutations == 0 && !revoked) bind(slot, route);
        return route;
    }

    private boolean stableKey(Object key) {
        if (!(key instanceof PatternSlot)) return false;
        Class<?> type = key.getClass();
        if (type == AEProcessingPattern.class) {
            if (!processingVerified) processingVerified = !Comparable.class.isAssignableFrom(type) && ProviderRouteOwnership.processing();
            return processingVerified;
        }
        if (type == AECraftingPattern.class) {
            if (!craftingVerified) craftingVerified = !Comparable.class.isAssignableFrom(type) && ProviderRouteOwnership.crafting();
            return craftingVerified;
        }
        if (type == advancedProcessingType) return true;
        if (type.getSuperclass() != AEProcessingPattern.class || !ProviderRouteOwnership.advancedProcessing(type)) {
            return false;
        }
        advancedProcessingType = type;
        return true;
    }
    private void bind(PatternSlot slot, Iterable<ICraftingProvider> route) {
        if (revoked) return;
        Binding binding = registrations.get(route);
        if (binding == null) {
            binding = new Binding(network, route);
            registrations.put(route, binding);
        }
        slot.aco$registeredProviderRoute(SLOT_WRITER,binding);
    }
    private void retire(Iterable<ICraftingProvider> route) {
        Binding binding = registrations.remove(route);
        if (binding != null) { binding.retired = true; binding.clear(); }
    }

    /** Called around the full public registration, including callbacks before the first map change. */
    public static void beginRegistry(Map<?,?> current) {
        if (current instanceof NativeCraftingProviderIndex index) index.beginMutation();
    }
    public static void endRegistry(Map<?,?> current) {
        if (current instanceof NativeCraftingProviderIndex index) index.endMutation();
    }
    private void beginMutation() {
        if (Thread.currentThread() != owner) { revoked = true; return; }
        generation++;
        mutations++;
    }
    private void endMutation() { if (Thread.currentThread() == owner) mutations--; }
    private void revoke() {
        revoked = true;
        if (Thread.currentThread() == owner) {
            generation++;
            releaseBindings();
        }
    }
    /** Off-thread writers signal via the volatile veto. Only the index's owner touches this table. */
    private void releaseBindings() {
        if (!released) {
            released = true;
            registrations.clear();
        }
    }
    @Override public Iterable<ICraftingProvider> computeIfAbsent(IPatternDetails key,
            Function<? super IPatternDetails, ? extends Iterable<ICraftingProvider>> fn) {
        beginMutation();
        try {
            long expected = generation;
            Iterable<ICraftingProvider> route = super.computeIfAbsent(key, fn);
            if (!revoked && route != null && stableKey(key) && expected == generation) bind((PatternSlot)key, route);
            return route;
        } finally { endMutation(); }
    }
    @Override public Iterable<ICraftingProvider> computeIfPresent(IPatternDetails key,
            BiFunction<? super IPatternDetails, ? super Iterable<ICraftingProvider>, ? extends Iterable<ICraftingProvider>> fn) {
        beginMutation();
        try {
            if (revoked || fn == null) return super.computeIfPresent(key, fn);
            long expected = generation;
            Iterable<ICraftingProvider> result = super.computeIfPresent(key, (queried, old) -> {
                Iterable<ICraftingProvider> next = fn.apply(queried, old);
                if (next != old) retire(old);
                return next;
            });
            if (!revoked && result != null && stableKey(key) && expected == generation) bind((PatternSlot)key, result);
            return result;
        } finally { endMutation(); }
    }

    // A transformed registry using any other mutation API (or handing out a live view)
    // can continue using the native map. Once exposed, a view may mutate it at any time.
    @Override public Iterable<ICraftingProvider> put(IPatternDetails key, Iterable<ICraftingProvider> value) {
        revoke();
        return super.put(key, value);
    }

    @Override public void putAll(Map<? extends IPatternDetails, ? extends Iterable<ICraftingProvider>> values) {
        revoke();
        super.putAll(values);
    }

    @Override public Iterable<ICraftingProvider> putIfAbsent(IPatternDetails key, Iterable<ICraftingProvider> value) {
        revoke();
        return super.putIfAbsent(key, value);
    }

    @Override public Iterable<ICraftingProvider> remove(Object key) {
        revoke();
        return super.remove(key);
    }

    @Override public boolean remove(Object key, Object value) {
        revoke();
        return super.remove(key, value);
    }

    @Override public Iterable<ICraftingProvider> replace(IPatternDetails key, Iterable<ICraftingProvider> value) {
        revoke();
        return super.replace(key, value);
    }

    @Override public boolean replace(IPatternDetails key, Iterable<ICraftingProvider> oldValue,
            Iterable<ICraftingProvider> newValue) {
        revoke();
        return super.replace(key, oldValue, newValue);
    }

    @Override public void replaceAll(
            BiFunction<? super IPatternDetails, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        revoke();
        super.replaceAll(function);
    }

    @Override public Iterable<ICraftingProvider> compute(IPatternDetails key,
            BiFunction<? super IPatternDetails, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        revoke();
        return super.compute(key, function);
    }

    @Override public Iterable<ICraftingProvider> merge(IPatternDetails key, Iterable<ICraftingProvider> value,
            BiFunction<? super Iterable<ICraftingProvider>, ? super Iterable<ICraftingProvider>,
                    ? extends Iterable<ICraftingProvider>> function) {
        revoke();
        return super.merge(key, value, function);
    }

    @Override public void clear() {
        revoke();
        super.clear();
    }

    @Override public Set<IPatternDetails> keySet() {
        revoke();
        return super.keySet();
    }

    @Override public Collection<Iterable<ICraftingProvider>> values() {
        revoke();
        return super.values();
    }

    @Override public Set<Map.Entry<IPatternDetails, Iterable<ICraftingProvider>>> entrySet() {
        revoke();
        return super.entrySet();
    }

    @Override public Object clone() {
        // HashMap's clone shares subclass fields before rebuilding the underlying table.
        revoke();
        return super.clone();
    }
}
