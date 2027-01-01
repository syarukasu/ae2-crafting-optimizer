package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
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
     * How the job's tasks fold for its passes ({@link PassFold}): which share a byproduct, and the assembler
     * turns of a CPU with competing jobs. A sink without groups folds nothing.
     */
    default PassFold passFold() {
        return PassFold.NONE;
    }

    /**
     * This task's initial share of a common input; asked only of a task the fold marks alternating. Unused
     * stock is free again in the same tick.
     */
    default long firstBatch(int index, long available) {
        return available;
    }

    /**
     * The executions of a task, at most {@code available}, that leave the tasks which give back what they take one
     * execution's need of it; asked only of a task the fold marks seeded.
     */
    default long leaveSeeds(int index, long available) {
        return available;
    }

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
     * Before {@code task} is dealt over {@code providers}: its cursor goes where the round robin over the pattern's
     * providers stands, which AE2 keeps for the whole grid, so that an order goes on where the one before stopped. By
     * default each task has its own.
     */
    default void joinCycle(TaskState task, List<ProviderBinding> providers) {
    }

    /** After {@code task} was dealt over {@code providers}: the round robin goes on where its cursor stands. */
    default void leaveCycle(TaskState task, List<ProviderBinding> providers) {
    }

    /** {@code turns} providers of {@code task}'s pattern had their turn and got nothing, as the task lacked its inputs. */
    default void passTurns(TaskState task, long turns) {
        List<ProviderBinding> providers = providersFor(task.patternId());
        if (providers.size() > 1) {
            joinCycle(task, providers);
            task.advanceCursor(turns, providers.size());
            leaveCycle(task, providers);
        }
    }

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
     * Pushes {@code batchCount} executions into {@code binding} in one bulk operation. Their inputs left
     * the job's inventory before the call, as AE2 extracts a copy's inputs before {@code pushPattern};
     * the executor puts them back when it returns {@code false}. Should it throw, the sink puts back what
     * it knows never left.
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
     * Hands a provider that takes whole batches ({@link ProviderBinding#wholeBatches}) one of them: inputs, energy and
     * expected outputs are then booked. It counts as one operation, however many executions it is. The default has none.
     *
     * @param most how many executions the job's stock covers and the job's other tasks leave, positive
     * @param left the task's executions left, as far as the job's other tasks leave seeds: a batch whose crafts give back the
     *        tool they take may be of more than {@code most}, up to these
     * @return executions pushed, or 0 where the provider takes no batch now
     */
    default long pushWhole(ProviderBinding binding, FlatPattern pattern, long most, long left) {
        return 0L;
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

    /**
     * Whether the last slow push ended with the provider refusing one more copy of the very inputs the next push would hand
     * it. AE2's push loop asks it once more and hears the same.
     */
    default boolean refusedMore() {
        return false;
    }

    /**
     * Whether every machine beside {@code binding}'s provider is as full as the last push of {@code pattern} left it: a push
     * would take nothing, and is not made.
     */
    default boolean stillFull(ProviderBinding binding, FlatPattern pattern) {
        return false;
    }

    /** A fast push found the job's inventory short of an input it took: counted; the push does not go. */
    default void inventoryShort() {
    }

    /**
     * Whether the job gave up the fast lane of {@code binding}'s target: it threw on a fast push, so what it holds is
     * not known. Every push of the job there then takes the slow lane. The default never does.
     *
     * @param binding the provider about to be pushed to
     * @return {@code true} once the fast lane of that target was given up
     */
    default boolean fastDemoted(final ProviderBinding binding) {
        return false;
    }

    /**
     * A fast push found the job's stock or the network's energy short of what the step booked, before or
     * after it went: counted and logged, so a booking error is not hidden. Nothing else changes; the push
     * took only what was there. The default keeps nothing.
     *
     * @param reason what was found, for the log
     */
    default void bookingDrift(String reason) {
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
     * @return {@code true} if the network paid it in full
     */
    boolean consumeEnergy(FlatPattern pattern, long executedCount);

    /**
     * Whether the push of {@code pattern} that just returned nothing stopped for the network's energy alone, on the
     * fast lane or the slow one: AE2's push loop then breaks off the task's providers for the tick, without the
     * provider having refused anything.
     */
    default boolean starved(FlatPattern pattern, boolean fastLane) {
        return false;
    }
}
