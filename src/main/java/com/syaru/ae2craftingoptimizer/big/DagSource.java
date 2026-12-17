package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.world.level.Level;

/**
 * Where a calculation gets its compiled DAGs: the per-grid cache while the service reports a provider
 * generation ({@link DagCache}), otherwise a map of its own (a crafting service without ACO's mixin,
 * whose patterns could change unseen, is never cached across calculations).
 */
final class DagSource {
    private static final Object NONE = new Object();
    private final ICraftingService service;
    private final Level level;
    private final Object2ObjectOpenHashMap<Object, Object> local = new Object2ObjectOpenHashMap<>();

    DagSource(ICraftingService service, Level level) {
        this.service = service;
        this.level = level;
    }

    ICraftingService service() {
        return service;
    }

    Level level() {
        return level;
    }

    /** The DAG of {@code key} with its own patterns, or null when it does not qualify. */
    CompiledDag root(AEKey key) {
        return get(key, key, null);
    }

    /** The DAG of one pattern of {@code key} (a branch of a node with several patterns), or null. */
    CompiledDag process(AEKey key, IPatternDetails details) {
        return get(new DagCache.ProcessKey(key, details), key, details);
    }

    /**
     * Whether the root DAG of {@code key} is already known not to qualify: then no DAG reaching it does
     * either (every reason a DAG fails holds as well in a DAG that contains it).
     */
    boolean failed(AEKey key) {
        long generation = DagCache.generation(service);
        return generation >= 0 ? DagCache.failed(service, generation, key) : local.get(key) == NONE;
    }

    private CompiledDag get(Object cacheKey, AEKey key, IPatternDetails details) {
        long generation = DagCache.generation(service);
        if (generation >= 0) {
            return DagCache.get(service, generation, cacheKey, () -> DagCompiler.compile(this, key, details));
        }
        Object found = local.get(cacheKey);
        if (found == null) {
            CompiledDag compiled = DagCompiler.compile(this, key, details);
            found = compiled == null ? NONE : compiled;
            local.put(cacheKey, found);
        }
        return found == NONE ? null : (CompiledDag) found;
    }
}
