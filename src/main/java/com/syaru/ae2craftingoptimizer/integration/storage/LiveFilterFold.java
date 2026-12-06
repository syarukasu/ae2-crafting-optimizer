package com.syaru.ae2craftingoptimizer.integration.storage;

import it.unimi.dsi.fastutil.objects.Object2LongMap;

import java.util.Iterator;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Filters an ordered stream of primitive-long entries into a sink, row by row,
 * without collecting, boxing amounts, or allocating per row.
 *
 * <p>The filter mode is sampled afresh for every row, because the sink, the
 * predicate, or the iterator may change the filter or reenter this class.
 * All state is local, so reentrant calls do not interfere with each other.
 *
 * <p>Any failure propagates immediately. Rows already transferred stay
 * transferred, and an advanced cursor is never retried or replayed.
 */
public final class LiveFilterFold {

    /** Optional storage-owner shortcut for a single leaf mutation. */
    @FunctionalInterface
    public interface FreshTransfer<K> {
        /**
         * Either returns {@code false} with no side effects, or returns
         * {@code true} after completing an add exactly equivalent to the one
         * the ordinary sink would have performed.
         */
        boolean tryTransferFresh(K key, long amount);
    }

    private LiveFilterFold() {
    }

    /**
     * Performs the transfer using only the ordinary sink.
     *
     * @return {@code false}, without touching any argument, if not eligible;
     *         {@code true} once the source has been fully consumed
     */
    public static <K> boolean visitIf(
            boolean eligible,
            Supplier<Iterator<Object2LongMap.Entry<K>>> source,
            BooleanSupplier allowsAll,
            Predicate<K> test,
            ObjLongConsumer<K> sink) {
        if (!eligible) {
            return false;
        }
        requireArguments(source, allowsAll, test, sink);
        drain(source.get(), allowsAll, test, sink, null);
        return true;
    }

    /**
     * Same contract as the ordinary overload, but offers each row accepted in
     * canonical mode to {@code fresh} first. A refused row goes to {@code sink}
     * at the same position, using the same key and amount already read.
     * Rows accepted by the predicate are never offered to {@code fresh}.
     *
     * @return {@code false}, without touching any argument, if not eligible;
     *         {@code true} once the source has been fully consumed
     */
    public static <K> boolean visitIf(
            boolean eligible,
            Supplier<Iterator<Object2LongMap.Entry<K>>> source,
            BooleanSupplier allowsAll,
            Predicate<K> test,
            ObjLongConsumer<K> sink,
            FreshTransfer<K> fresh) {
        if (!eligible) {
            return false;
        }
        requireArguments(source, allowsAll, test, sink);
        Objects.requireNonNull(fresh, "fresh");
        drain(source.get(), allowsAll, test, sink, fresh);
        return true;
    }

    private static void requireArguments(
            Object source, Object allowsAll, Object test, Object sink) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(allowsAll, "allowsAll");
        Objects.requireNonNull(test, "test");
        Objects.requireNonNull(sink, "sink");
    }

    private static <K> void drain(
            Iterator<Object2LongMap.Entry<K>> iterator,
            BooleanSupplier allowsAll,
            Predicate<K> test,
            ObjLongConsumer<K> sink,
            FreshTransfer<K> fresh) {
        while (iterator.hasNext()) {
            // The entry may be a mutable cursor, so nothing is cached across rows.
            Object2LongMap.Entry<K> entry = iterator.next();
            K key = entry.getKey();

            if (allowsAll.getAsBoolean()) {
                K acceptedKey = entry.getKey();
                long amount = entry.getLongValue();
                if (fresh == null || !fresh.tryTransferFresh(acceptedKey, amount)) {
                    sink.accept(acceptedKey, amount);
                }
            } else if (test.test(key)) {
                // The predicate may have moved or mutated the cursor: re-read key, then amount.
                K acceptedKey = entry.getKey();
                long amount = entry.getLongValue();
                sink.accept(acceptedKey, amount);
            }
        }
    }
}
