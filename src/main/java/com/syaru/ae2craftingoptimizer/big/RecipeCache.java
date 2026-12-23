package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.ProviderGenerationHost;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Compiled recipe graphs per crafting service and root key, valid for one provider generation ({@link
 * ProviderGenerationHost}): the first lookup under a new generation drops every graph of the old one. A graph read
 * only from the answers of its generation ({@link PlanAnswers}) is the graph a new compile would make, so later orders
 * of the same key plan on it at once, and the server thread snapshots only the families it reads ({@link
 * BigStock#snapshot}). Services are held weakly; a service without a generation is never cached here. Shared by the
 * planner threads and the server thread.
 */
final class RecipeCache {
    /** Nodes and slots kept per service at most; past it the generation's graphs are dropped and compiled anew. */
    private static final long MAX_WEIGHT = 4_000_000;
    private static final Map<ICraftingService, Generation> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    private RecipeCache() {
    }

    private record Generation(long value, ConcurrentHashMap<AEKey, RecipeGraph> graphs, AtomicLong weight) {
    }

    /** The provider generation of {@code service}, or -1 when it has none. */
    static long generation(ICraftingService service) {
        return service instanceof ProviderGenerationHost host ? host.aco$providerGeneration() : -1L;
    }

    /** The graph cached for {@code root} under {@code generation}, or null. */
    static RecipeGraph get(ICraftingService service, long generation, AEKey root) {
        Generation current = generation < 0 ? null : CACHE.get(service);
        return current != null && current.value() == generation ? current.graphs().get(root) : null;
    }

    /**
     * Keeps {@code graph} of {@code root} while {@code generation} is still the service's own; a root already kept (an
     * order of the same key that compiled alongside) keeps its graph and adds no weight, so parallel orders never drop
     * the generation's graphs for weight counted twice.
     */
    static void put(ICraftingService service, long generation, AEKey root, RecipeGraph graph) {
        Generation current = current(service, generation);
        if (current == null || current.graphs().putIfAbsent(root, graph) != null) {
            return;
        }
        long weight = graph.size() + (long) graph.edges().size();
        if (current.weight().addAndGet(weight) > MAX_WEIGHT) {
            current.graphs().clear();
            current.weight().set(weight);
            current.graphs().put(root, graph);
        }
    }

    /** The service's graphs of {@code generation}, new if it has none yet; null when it is not the service's own. */
    private static Generation current(ICraftingService service, long generation) {
        if (generation < 0 || generation(service) != generation) {
            return null;
        }
        return CACHE.compute(service, (owner, old) -> old != null && old.value() == generation ? old
                : new Generation(generation, new ConcurrentHashMap<>(), new AtomicLong()));
    }

    /** The graph of {@code root} if one is already compiled for the service's current generation (server thread). */
    static RecipeGraph cached(ICraftingService service, AEKey root) {
        return get(service, generation(service), root);
    }
}
