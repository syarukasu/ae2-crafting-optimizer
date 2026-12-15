package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import com.syaru.ae2craftingoptimizer.api.StorageVersion;
import com.syaru.ae2craftingoptimizer.v3.exec.AssemblyTurns;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import net.minecraft.world.level.Level;

/** Where a job runs in the current tick: its CPU (grid, level, action source) and the grid's waits. */
final class SinkContext {
    private UnifiedHost host;
    private WaitingBitMask mask;
    private long tick;
    private AssemblyTurns turns;

    void set(UnifiedHost cpu, WaitingBitMask waitingMask, long serverTick) {
        this.host = cpu;
        this.mask = waitingMask;
        this.tick = serverTick;
    }

    void prepareTurns(UnifiedJob job, boolean competing) {
        if (!competing) {
            turns = null;
        } else if (turns == null) {
            turns = new AssemblyTurns(job.tasks(), id -> PatternIds.details(id) instanceof IMolecularAssemblerSupportedPattern);
        }
    }

    AssemblyTurns turns() {
        return turns;
    }

    IGrid grid() {
        return host == null ? null : host.aco$grid();
    }

    Level level() {
        return host == null ? null : host.aco$level();
    }

    /** The server tick the job runs in. */
    long tick() {
        return tick;
    }

    WaitingBitMask mask() {
        return mask;
    }

    IActionSource src() {
        return host == null ? null : host.aco$src();
    }

    /**
     * The grid's storage version ({@link StorageVersion}); without one (a foreign storage service),
     * the server tick, so a task waiting for materials is looked at again each tick.
     */
    long storageVersion() {
        return storageVersion(grid(), tick);
    }

    /** The version of one key of the grid's storage ({@link StorageVersion#aco$keyVersion}); else the server tick. */
    long keyVersion(int keyId) {
        IGrid grid = grid();
        return grid != null && grid.getStorageService() instanceof StorageVersion version
                ? version.aco$keyVersion(keyId) : tick;
    }

    static long storageVersion(IGrid grid, long fallback) {
        return grid != null && grid.getStorageService() instanceof StorageVersion version
                ? version.aco$storageVersion() : fallback;
    }
}
