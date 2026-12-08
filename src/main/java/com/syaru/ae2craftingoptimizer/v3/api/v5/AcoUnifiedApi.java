package com.syaru.ae2craftingoptimizer.v3.api.v5;

import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Single public integration contract for ACO v3 (consumed by AQE and InsaneAE via soft dependency).
 *
 * @param <G> grid type ({@code appeng.api.networking.IGrid} in Forge layer)
 * @param <K> key type ({@code appeng.api.stacks.AEKey} in Forge layer)
 */
public interface AcoUnifiedApi<G, K> {

    /**
     * Returns {@link AcoApiVersion#API_VERSION}.
     *
     * @return contract version
     */
    default int apiVersion() {
        return AcoApiVersion.API_VERSION;
    }

    /**
     * Returns {@link AcoApiVersion#MAX_AMOUNT} ({@code 10^1024}).
     *
     * @return upper quantity limit
     */
    default BigInteger maxAmount() {
        return AcoApiVersion.MAX_AMOUNT;
    }

    /**
     * Starts an exact {@code BigInteger}-native crafting plan for {@code amount} of {@code key} and
     * returns at once: only a copy of the grid's stock is taken on the calling (server) thread, the
     * calculation runs on ACO's planner threads, and the future completes back on the server thread,
     * where its plan can be {@linkplain #submit submitted} directly. There is no synchronous variant,
     * so planning never holds up a server tick. The future completes exceptionally if the
     * calculation fails.
     *
     * @param grid target ME grid
     * @param key target output key
     * @param amount positive amount up to {@code 10^1024}
     * @return the unified plan, completed on the server thread
     */
    CompletableFuture<UnifiedPlan> plan(G grid, K key, BigInteger amount);

    /**
     * Submits a completed plan directly to a standard CPU or Quantum Computer slot without windowing.
     *
     * @param grid target ME grid
     * @param plan completed unified plan
     * @param targetCpuSlotId desired CPU/quantum slot, or {@code -1} to auto-select best capacity
     * @return submission outcome
     */
    AcoSubmitResult submit(G grid, UnifiedPlan plan, int targetCpuSlotId);

    /**
     * Returns all active jobs across the grid in one unified list.
     *
     * @param grid target ME grid
     * @return immutable snapshot list
     */
    List<AcoJobSnapshot> snapshotGrid(G grid);

    /**
     * Returns all active jobs running on a specific CPU or Quantum Computer slot.
     *
     * @param grid target ME grid
     * @param cpuSlotId target CPU / quantum slot ID
     * @return immutable snapshot list
     */
    List<AcoJobSnapshot> snapshotCpu(G grid, int cpuSlotId);

    /**
     * Cancels an active job in a single atomic operation, releasing waits and CPU-held stock.
     *
     * @param grid target ME grid
     * @param jobId job UUID to cancel
     * @return {@code true} if cancelled
     */
    boolean cancel(G grid, UUID jobId);
}
