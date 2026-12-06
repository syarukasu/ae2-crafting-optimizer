package com.syaru.ae2craftingoptimizer.mekanism;

import java.util.HashSet;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Short-circuit traversal of Mekanism's native recipe buckets. */
public final class MekanismRecipeBucketSearch<T> implements Consumer<T> {
    private final Predicate<T> test;
    private boolean found;
    private T match;

    public MekanismRecipeBucketSearch(Predicate<T> test) {
        this.test = test;
    }

    public boolean findIn(HashSet<T> candidates) {
        var cursor = candidates.spliterator();
        while (!found && cursor.tryAdvance(this)) {
            // The original sequential stream also checks interference after each visited entry.
        }
        return found;
    }

    public T firstIn(HashSet<T> candidates) {
        return findIn(candidates) ? Objects.requireNonNull(match) : null;
    }

    @Override
    public void accept(T recipe) {
        if (test.test(recipe)) {
            match = recipe;
            found = true;
        }
    }
}
