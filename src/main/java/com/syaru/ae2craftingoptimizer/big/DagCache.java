package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.RuntimeHost;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Compiled DAGs per crafting service, valid for one provider generation ({@link RuntimeHost}): the first
 * lookup under a new generation drops every DAG of the old one. Services are held weakly; a service
 * without a generation is never cached here. Shared by the planner threads and the server thread.
 */
final class DagCache {
    /** Nodes and edges kept per service at most; past it the generation's DAGs are dropped and compiled anew. */
    private static final long MAX_WEIGHT = 4_000_000;
    private static final Object NONE = new Object();
    private static final Map<ICraftingService, Generation> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    private DagCache() {
    }

    /** One pattern of a key with several patterns, as the root of a branch DAG. */
    record ProcessKey(AEKey key, IPatternDetails details) {
    }

    private record Generation(long value, ConcurrentHashMap<Object, Object> dags, AtomicLong weight) {
    }

    /** The provider generation of {@code service}, or -1 when it has none. */
    static long generation(ICraftingService service) {
        return service instanceof RuntimeHost host ? host.aco$providerGeneration() : -1L;
    }

    /** The DAG cached for {@code key} under {@code generation}, compiled now when there is none yet. */
    static CompiledDag get(ICraftingService service, long generation, Object key, Supplier<CompiledDag> compile) {
        Generation current = CACHE.compute(service, (owner, old) -> old != null && old.value() == generation ? old
                : new Generation(generation, new ConcurrentHashMap<>(), new AtomicLong()));
        Object found = current.dags().get(key);
        if (found == null) {
            CompiledDag compiled = compile.get();
            found = compiled == null ? NONE : compiled;
            store(service, current, key, found);
        }
        return found == NONE ? null : (CompiledDag) found;
    }

    /** Keeps a result only while its generation is still the service's own. */
    private static void store(ICraftingService service, Generation current, Object key, Object found) {
        if (generation(service) != current.value()) {
            return;
        }
        long weight = found instanceof CompiledDag dag ? dag.size() + (long) dag.edges().size() : 1;
        if (current.weight().addAndGet(weight) > MAX_WEIGHT) {
            current.dags().clear();
            current.weight().set(weight);
        }
        current.dags().putIfAbsent(key, found);
    }

    /** Whether the root DAG of {@code key} is known not to qualify under {@code generation}. */
    static boolean failed(ICraftingService service, long generation, AEKey key) {
        Generation current = CACHE.get(service);
        return current != null && current.value() == generation && current.dags().get(key) == NONE;
    }

    /** The root DAG of {@code key} if one is already compiled for the service's current generation. */
    static CompiledDag cached(ICraftingService service, AEKey key) {
        long generation = generation(service);
        Generation current = generation < 0 ? null : CACHE.get(service);
        if (current == null || current.value() != generation) {
            return null;
        }
        return current.dags().get(key) instanceof CompiledDag dag ? dag : null;
    }
}
