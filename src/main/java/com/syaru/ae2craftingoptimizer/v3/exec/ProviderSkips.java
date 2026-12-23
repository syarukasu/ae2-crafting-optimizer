package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;

/**
 * Which providers one dispatch of a task skips ({@link TaskDispatch}): a provider busy or that refused the pattern this
 * tick, and every provider once a push stopped for the network's energy alone. AE2's push loop meets the energy before
 * it asks a provider, and breaks off the task's providers there: nothing is refused, so no pair is marked, and no
 * other provider of the task is asked in this dispatch.
 */
final class ProviderSkips {
    private final BatchExecutor owner;
    private final BatchSink sink;
    private boolean starved;

    ProviderSkips(final BatchExecutor owner, final BatchSink sink) {
        this.owner = owner;
        this.sink = sink;
    }

    /** A dispatch begins: nothing stopped for energy yet. */
    void begin() {
        this.starved = false;
    }

    /** Whether the provider or the pair is skipped for the tick; a busy provider is skipped from now on. */
    boolean skipped(final ProviderBinding binding, final long pair) {
        final TickGuardState guard = this.owner.guard();
        if (this.starved || guard.isRejected(binding.busyKey()) || guard.isRejected(pair)) {
            return true;
        }
        if (this.sink.providerBusy(binding)) {
            guard.markRejected(binding.busyKey());
            return true;
        }
        return false;
    }

    /**
     * A push of {@code pattern} took nothing: the provider refused it, and its pair is skipped for the tick, unless the
     * network's energy paid for no copy.
     */
    void refused(final FlatPattern pattern, final long pair, final boolean fastLane) {
        if (this.sink.starved(pattern, fastLane)) {
            this.starved = true;
        } else {
            this.owner.guard().markRejected(pair);
        }
    }
}
