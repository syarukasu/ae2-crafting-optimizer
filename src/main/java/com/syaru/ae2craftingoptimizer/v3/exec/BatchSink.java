package com.syaru.ae2craftingoptimizer.v3.exec;

import java.util.List;

/**
 * 30% integration port bridging {@link BatchExecutor} to AE2 pattern providers, machines, and energy.
 *
 * <p>A sink serves one job for one tick. On the fast lane the executor owns the job's inventory and
 * expected outputs; on the slow lane {@link #pushSlowBatch} performs the whole push (inputs chosen with
 * substitutes and container items, energy, expected outputs) itself.</p>
 */
public interface BatchSink {

    /**
     * The version of the network storage the job draws from; it changes whenever that storage
     * changes. A task waiting for materials is skipped until this or the job's inventory changes.
     *
     * @return storage version (constant for a sink without a network)
     */
    default long networkVersion() {
        return 0L;
    }

    /**
     * The version of one key of the network storage: it changes when that key's amount changes (an
     * infinity cell's true amount beyond {@code Long.MAX_VALUE} included), never for other keys. A task
     * waiting on that key alone is skipped until this or the key's amount in the job's inventory moves.
     *
     * @param keyId dense key ID
     * @return the key's storage version ({@link #networkVersion} where keys are not tracked)
     */
    default long networkKeyVersion(int keyId) {
        return networkVersion();
    }

    /**
     * Draws inputs for up to {@code executions} executions of {@code pattern} from the network into
     * the job's inventory, at most what the job still owes for each key.
     *
     * @param pattern flattened pattern
     * @param executions positive executions to stock up for
     * @return {@code true} if anything was drawn
     */
    default boolean drawInputs(FlatPattern pattern, long executions) {
        return false;
    }

    /**
     * Returns ordered provider bindings currently serving {@code patternId}.
     *
     * @param patternId dense pattern ID
     * @return list of provider bindings (never {@code null})
     */
    List<ProviderBinding> providersFor(int patternId);

    /**
     * Whether the binding's provider is busy ({@code ICraftingProvider.isBusy}: items left in its send
     * list). A busy provider takes no push of any pattern, so it is skipped as a whole for the tick.
     *
     * @param binding target provider binding
     * @return {@code true} if busy
     */
    default boolean providerBusy(ProviderBinding binding) {
        return false;
    }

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
     * Whether the job's inventory can supply one execution of a slow-lane {@code pattern} now. A sink
     * may take those inputs out at once, so that {@link #pushSlowSingle} pushes them without a second
     * search; the executor then calls {@link #releaseSlowInputs} when the task's step ends.
     *
     * @param pattern flattened pattern
     * @return {@code true} if one execution's inputs are available
     */
    boolean slowInputsReady(FlatPattern pattern);

    /**
     * How many executions of a slow-lane {@code pattern} the job's inventory covers now, at most
     * {@code max}: the batch {@link #pushSlowBatch} may push in this step.
     *
     * @param pattern flattened pattern
     * @param max upper bound
     * @return covered executions in {@code [0, max]}
     */
    default long slowInputsCover(FlatPattern pattern, long max) {
        return slowInputsReady(pattern) ? max : 0L;
    }

    /** Ends a task's step: inputs chosen or taken by {@link #slowInputsReady} and pushed nowhere are forgotten. */
    default void releaseSlowInputs() {
    }

    /**
     * Pushes up to {@code max} executions of a slow-lane {@code pattern} into one provider; fewer means the
     * provider (or the network's energy) takes no more in this tick.
     *
     * @param binding target provider binding
     * @param pattern flattened pattern
     * @param max positive upper bound
     * @return executions pushed (inputs, energy and expected outputs then booked)
     */
    default long pushSlowBatch(ProviderBinding binding, FlatPattern pattern, long max) {
        long pushed = 0L;
        while (pushed < max && slowInputsReady(pattern) && pushSlowSingle(binding, pattern)) {
            pushed++;
        }
        return pushed;
    }

    /**
     * The executions the last {@link #pushSlowBatch} handed to its provider, also when it threw: the sink
     * booked them, and the executor takes them off the task. The default knows none.
     *
     * @return executions handed over by the last slow push
     */
    default long slowPushedSoFar() {
        return 0L;
    }

    /** A booked push found the job's inventory short of an input: counted, nothing else changes. */
    default void inventoryShort() {
    }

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
