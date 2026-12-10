package com.syaru.ae2craftingoptimizer.v3.fixture;

import java.util.Objects;

/** Zero-dependency assertion helpers for standalone JVM fixtures. */
public final class FixtureAssert {

    private FixtureAssert() {
    }

    public static void check(final boolean condition, final String message) {
        if (!condition) {
            throw new AssertionError("Fixture assertion failed: " + message);
        }
    }

    public static void checkEquals(final Object expected, final Object actual, final String message) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(
                    message + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    public static void checkThrows(
            final Class<? extends Throwable> expectedType,
            final Runnable action,
            final String message) {
        try {
            action.run();
        } catch (final Throwable thrown) {
            if (expectedType.isInstance(thrown)) {
                return;
            }
            throw new AssertionError(
                    message + " (unexpected exception: " + thrown + ")", thrown);
        }
        throw new AssertionError(message + " (expected " + expectedType.getSimpleName() + ")");
    }
}
