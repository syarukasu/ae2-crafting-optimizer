package com.lhy.ae2utility.card;

/** Restores what a context held before. Compile-only signature of AE2 Utility 1.20.1.3. Never bundled. */
public final class NbtTearScope implements AutoCloseable {
    private NbtTearScope() {
    }

    @Override
    public void close() {
        throw new AssertionError();
    }
}
