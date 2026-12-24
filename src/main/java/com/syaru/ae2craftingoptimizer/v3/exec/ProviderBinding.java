package com.syaru.ae2craftingoptimizer.v3.exec;

/**
 * Lightweight descriptor of one pattern provider serving one pattern.
 */
public final class ProviderBinding {

    private final int providerId;
    private final int providerIdentity;
    private final boolean fastBatchCapable;
    private final boolean overloadPending;
    private final boolean wholeBatches;

    /**
     * Creates a provider binding.
     *
     * @param providerId non-negative id of this binding within its job's sink
     * @param providerIdentity the provider's identity, the same for every pattern it serves
     * @param fastBatchCapable {@code true} if direct N-way batch sink is safe (not Thunderbolt-only, etc.)
     * @param overloadPending {@code true} if ae2lt / Thunderbolt overload state is currently active
     */
    public ProviderBinding(
            final int providerId,
            final int providerIdentity,
            final boolean fastBatchCapable,
            final boolean overloadPending) {
        this(providerId, providerIdentity, fastBatchCapable, overloadPending, false);
    }

    private ProviderBinding(final int providerId, final int providerIdentity, final boolean fastBatchCapable,
            final boolean overloadPending, final boolean wholeBatches) {
        this.providerId = providerId;
        this.providerIdentity = providerIdentity;
        this.fastBatchCapable = fastBatchCapable;
        this.overloadPending = overloadPending;
        this.wholeBatches = wholeBatches;
    }

    /** This binding of a provider that takes batches which count as one operation of the CPU ({@link #wholeBatches}). */
    public ProviderBinding inWholeBatches() {
        return new ProviderBinding(this.providerId, this.providerIdentity, this.fastBatchCapable, this.overloadPending, true);
    }

    /** Whether the provider takes batches that count as one operation of the CPU, however many crafts they are. */
    public boolean wholeBatches() {
        return this.wholeBatches;
    }

    public int providerId() {
        return this.providerId;
    }

    public int providerIdentity() {
        return this.providerIdentity;
    }

    public boolean fastBatchCapable() {
        return this.fastBatchCapable;
    }

    public boolean overloadPending() {
        return this.overloadPending;
    }

    /**
     * The negative-cache key of this provider and {@code patternId}: a refusal skips only this pair.
     *
     * @param patternId the pushed pattern
     * @return packed pair key
     */
    public long pairKey(final int patternId) {
        return TickGuardState.pairKey(this.providerId, patternId);
    }

    /**
     * The negative-cache key of the whole provider, used only when it is busy.
     *
     * @return packed provider key
     */
    public long busyKey() {
        return TickGuardState.busyKey(this.providerIdentity);
    }
}
