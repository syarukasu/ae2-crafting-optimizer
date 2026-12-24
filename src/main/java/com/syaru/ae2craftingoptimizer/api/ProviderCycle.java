package com.syaru.ae2craftingoptimizer.api;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * AE2's own round robin over the providers of one pattern (its {@code CraftingProviderList}), whose place ACO's engine reads
 * and moves: there is one for the grid, whoever pushes, so every craft of the pattern goes on where the last one stopped.
 */
public interface ProviderCycle {
    /** The index, in AE2's list, of the provider whose turn is next. */
    int aco$at();

    /** The turn is at {@code index} of AE2's list, counted round it. */
    void aco$at(int index);

    /** AE2's endless iterator over its list, which says where it stands. */
    final class Turn<T> implements Iterator<T> {
        private final List<T> providers;
        private int at;

        public Turn(List<T> providers) {
            this.providers = providers;
        }

        public int at() {
            return at;
        }

        /** The turn is at {@code index}, counted round the list where it is shorter than it was when the index was read. */
        public void at(int index) {
            at = providers.isEmpty() ? 0 : Math.floorMod(index, providers.size());
        }

        @Override
        public boolean hasNext() {
            return !providers.isEmpty();
        }

        @Override
        public T next() {
            if (providers.isEmpty()) {
                throw new NoSuchElementException();
            }
            T provider = providers.get(at);
            at = at + 1 < providers.size() ? at + 1 : 0;
            return provider;
        }
    }
}
