package com.syaru.ae2craftingoptimizer.v3.exec;

import java.util.List;

/**
 * 30% integration port bridging {@link BatchExecutor} to AE2 pattern providers, machines, and energy.
 *
 * <p>A sink serves one job for one tick. On the fast lane the executor owns the job's inventory and
 * expected outputs; on the slow lane {@link #pushSlowSingle} performs AE2's whole push (input
 * extraction with substitutes and container items, energy, expected outputs) itself.</p>
 */
public interface BatchSink {

    /**
     * Returns ordered provider bindings currently serving {@code patternId}.
     *
     * @param patternId dense pattern ID
     * @return list of provider bindings (never {@code null})
     */
    List<ProviderBinding> providersFor(int patternId);

    /**
     * Queries how many batch executions {@code binding} can immediately accept up to {@code maxBatch}.
     *
     * <p>Implementations check machine slot capacity, Mekanism side-config (excluding output-only sides),
     * and chunk generation validity without calling full {@code adapterAcceptsAll} loops.
     *
     * @param binding target provider binding
     * @param pattern flattened pattern
     * @param maxBatch upper bound on batch multiplier {@code K}
     * @return accepted batch count in {@code [0, maxBatch]}
     */
    long queryFastCapacity(ProviderBinding binding, FlatPattern pattern, long maxBatch);

    /**
     * Pushes {@code batchCount} executions into {@code binding} in one bulk operation.
     *
     * @param binding target provider binding
     * @param pattern flattened pattern
     * @param batchCount positive multiplier {@code K}
     * @return {@code true} if bulk push succeeded
     */
    boolean pushFastBatch(ProviderBinding binding, FlatPattern pattern, long batchCount);

    /**
     * Whether the job's inventory can supply one execution of a slow-lane {@code pattern} now.
     *
     * @param pattern flattened pattern
     * @return {@code true} if one execution's inputs are available
     */
    boolean slowInputsReady(FlatPattern pattern);

    /**
     * Executes a single vanilla-equivalent {@code pushPattern} on the 5% slow path.
     *
     * @param binding target provider binding
     * @param pattern flattened pattern
     * @return {@code true} if accepted (inputs, energy and expected outputs then already booked),
     *         {@code false} if busy/rejected (nothing changed)
     */
    boolean pushSlowSingle(ProviderBinding binding, FlatPattern pattern);

    /**
     * Returns the maximum number of executions affordable by the network's current AE energy.
     *
     * @param pattern flattened pattern
     * @param maxBatch upper bound
     * @return energy-bounded count in {@code [0, maxBatch]}
     */
    long boundByEnergy(FlatPattern pattern, long maxBatch);

    /**
     * Consumes AE energy for {@code executedCount} completed executions.
     *
     * @param pattern flattened pattern
     * @param executedCount positive executed batch count
     */
    void consumeEnergy(FlatPattern pattern, long executedCount);
}
