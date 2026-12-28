package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import com.syaru.ae2craftingoptimizer.api.StorageVersion;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.util.UUID;
import net.minecraft.world.level.Level;

/** Where a job runs in the current tick: its CPU (grid, level, action source) and the grid's waits. */
public final class SinkContext {
    private JobPlace place;
    private WaitingBitMask mask;
    private long tick;
    private Craft front;
    /** The last slow push found the provider free and the inputs there, and the energy for no copy. */
    private boolean starved;
    /** A provider broke off without knowing what it holds: the job pushes nothing more in this tick. */
    private boolean halted;

    void set(JobPlace cpu, WaitingBitMask waitingMask, long serverTick) {
        this.place = cpu;
        this.mask = waitingMask;
        this.tick = serverTick;
        this.halted = false;
    }

    boolean halted() {
        return halted;
    }

    /** The job pushes nothing more in this tick. */
    void halt() {
        this.halted = true;
    }

    /** The standard craft the job is, or null for an ACO order. */
    void front(Craft craft) {
        this.front = craft;
    }

    Craft front() {
        return front;
    }

    /** The id other mods find the job's CPU by, or null: that of a craft its CPU logic shows them. */
    UUID craftId() {
        return front == null || !front.shows() ? null : front.jobId();
    }

    /** This thread asks the slots of {@code details} on the job's grid ({@link TearCards#asking}). */
    TearCards.Scope asking(IPatternDetails details) {
        return TearCards.ACTIVE && grid() != null ? TearCards.asking(grid().getCraftingService(), details) : null;
    }

    IGrid grid() {
        return place == null ? null : place.aco$grid();
    }

    Level level() {
        return place == null ? null : place.aco$level();
    }

    /** Whether the last slow push stopped for energy alone (AE2's push loop breaks off its providers there). */
    boolean starved() {
        return starved;
    }

    void starved(boolean noEnergy) {
        this.starved = noEnergy;
    }

    /** The server tick the job runs in. */
    long tick() {
        return tick;
    }

    WaitingBitMask mask() {
        return mask;
    }

    IActionSource src() {
        return place == null ? null : place.aco$src();
    }

    /**
     * The grid's storage version ({@link StorageVersion}); without one (a foreign storage service),
     * the server tick, so a task waiting for materials is looked at again each tick.
     */
    public long storageVersion() {
        return storageVersion(grid(), tick);
    }

    /** The version of one key of the grid's storage ({@link StorageVersion#aco$keyVersion}); else the server tick. */
    long keyVersion(int keyId) {
        IGrid grid = grid();
        return grid != null && grid.getStorageService() instanceof StorageVersion version
                ? version.aco$keyVersion(keyId) : tick;
    }

    public static long storageVersion(IGrid grid, long fallback) {
        return grid != null && grid.getStorageService() instanceof StorageVersion version
                ? version.aco$storageVersion() : fallback;
    }

    /** The standard craft a job is, as its pushes see it. */
    public interface Craft {
        UUID jobId();

        /** Whether the craft's CPU logic shows it to other mods. */
        boolean shows();

        /** Pauses the craft as another mod's pause button does; whether it could. */
        boolean pause();
    }
}
