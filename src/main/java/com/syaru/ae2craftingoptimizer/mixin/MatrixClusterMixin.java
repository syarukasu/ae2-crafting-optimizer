package com.syaru.ae2craftingoptimizer.mixin;

import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixViews;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.ReferenceSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Pre-cache matrix: the cluster's own crafter choice, and its {@code updateCrafter} split at its one test with the
 * used-thread count passed in, for a batch push. The same operations on the same sets in the same order, so the
 * sets keep the layout, and the iteration order, the cluster's own call leaves. No behaviour change.
 */
@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.me.matrix.ClusterAssemblerMatrix", remap = false)
public abstract class MatrixClusterMixin implements MatrixViews.Cluster {
    @Shadow
    @Final
    private ReferenceSet<TileAssemblerMatrixCrafter> availableCrafters;
    @Shadow
    @Final
    private ReferenceSet<TileAssemblerMatrixCrafter> busyCrafters;
    @Shadow
    @Final
    private Reference2IntMap<TileAssemblerMatrixCrafter> crafterStatusCache;

    @Shadow
    private TileAssemblerMatrixCrafter getAvailableCrafter() {
        throw new AssertionError();
    }

    @Override
    public Object aco$crafter() {
        return getAvailableCrafter();
    }

    @Override
    public boolean aco$filed(Object crafter, int used) {
        TileAssemblerMatrixCrafter core = (TileAssemblerMatrixCrafter) crafter;
        return crafterStatusCache.containsKey(core) && crafterStatusCache.getInt(core) == used;
    }

    @Override
    public void aco$refile(Object crafter, int used, boolean free) {
        TileAssemblerMatrixCrafter core = (TileAssemblerMatrixCrafter) crafter;
        crafterStatusCache.put(core, used);
        availableCrafters.remove(core);
        busyCrafters.remove(core);
        (free ? availableCrafters : busyCrafters).add(core);
    }
}
