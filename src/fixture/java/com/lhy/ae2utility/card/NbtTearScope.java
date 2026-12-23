package com.lhy.ae2utility.card;

/** Restores what a context held before. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public final class NbtTearScope implements AutoCloseable {
    private final Runnable restore;

    private NbtTearScope(Runnable restore) {
        this.restore = restore;
    }

    static <T> NbtTearScope enter(ThreadLocal<T> context, T value) {
        T before = context.get();
        context.set(value);
        return new NbtTearScope(() -> context.set(before));
    }

    @Override
    public void close() {
        restore.run();
    }
}
