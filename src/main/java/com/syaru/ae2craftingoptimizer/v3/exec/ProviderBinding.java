package com.syaru.ae2craftingoptimizer.v3.exec;

/**
 * Lightweight descriptor of one pattern provider + adjacent target pairing.
 */
public final class ProviderBinding {

    private final int providerId;
    private final int targetId;
    private final boolean fastBatchCapable;
    private final boolean overloadPending;

    /**
     * Creates a provider binding.
     *
     * @param providerId unique provider ID within the grid
     * @param targetId unique adjacent target machine / side ID
     * @param fastBatchCapable {@code true} if direct N-way batch sink is safe (not Thunderbolt-only, etc.)
     * @param overloadPending {@code true} if ae2lt / Thunderbolt overload state is currently active
     */
    public ProviderBinding(
            final int providerId,
            final int targetId,
            final boolean fastBatchCapable,
            final boolean overloadPending) {
        this.providerId = providerId;
        this.targetId = targetId;
        this.fastBatchCapable = fastBatchCapable;
        this.overloadPending = overloadPending;
    }

    public int providerId() {
        return this.providerId;
    }

    public int targetId() {
        return this.targetId;
    }

    public boolean fastBatchCapable() {
        return this.fastBatchCapable;
    }

    public boolean overloadPending() {
        return this.overloadPending;
    }

    /**
     * Packs {@code (providerId, targetId)} into a single {@code long} key for zero-alloc negative caching.
     *
     * @return packed 64-bit pair key
     */
    public long pairKey() {
        return (((long) this.providerId) << 32) | (this.targetId & 0xFFFF_FFFFL);
    }
}
