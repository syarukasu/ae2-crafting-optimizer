package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import java.util.function.IntFunction;

/**
 * Proof that the keys of one type in a copy cannot compete for a target's space, from the tanks it reports. A key
 * fills only tanks that hold it or empty tanks that accept it. So keys compete only for empty tanks: within one
 * reported store, no empty tank may accept two keys; across stores (faces of one block may show the same tanks),
 * only one store may have keys that reach an empty tank at all. And each key's SIMULATE answer must be what its
 * tanks hold for it. Then every key's fit is its own, and the copies that fit are what each key fits alone, as
 * AE2's push per copy would find them. Anything else proves nothing.
 */
final class TankModel {
    /** Stands for "keys of several stores reach empty tanks". */
    private static final TankView NONE = new NoTanks();

    private TankModel() {
    }

    /** Whether the keys of the type of key {@code index} keep to their own space ({@code views}: by key). */
    static boolean independent(CopyInputs inputs, int index, IntFunction<TankView> views) {
        Object type = inputs.key(index).getType();
        for (int key = 0; key < inputs.size(); key++) {
            if (inputs.key(key).getType() == type && !reported(inputs, key, views.apply(key))) {
                return false;
            }
        }
        TankView spilling = spillingStore(inputs, views);
        return spilling != NONE && (spilling == null || !contested(inputs, spilling, views));
    }

    /** Whether {@code key}'s tanks are reported and agree with its SIMULATE answer. */
    private static boolean reported(CopyInputs inputs, int key, TankView view) {
        return view != null && agrees(inputs, key, view);
    }

    /**
     * The one store whose keys reach an empty tank, null when none does, {@link #NONE} when keys of two stores do
     * (which might be one store seen from two faces).
     */
    private static TankView spillingStore(CopyInputs inputs, IntFunction<TankView> views) {
        TankView spilling = null;
        for (int key = 0; key < inputs.size() && spilling != NONE; key++) {
            spilling = merge(spilling, spills(inputs, key, views.apply(key)));
        }
        return spilling;
    }

    /** {@code view} when key {@code key} reaches an empty tank of it, else null. */
    private static TankView spills(CopyInputs inputs, int key, TankView view) {
        return view != null && reachesEmpty(inputs.key(key), view) ? view : null;
    }

    /** The store keys spill into so far, with one more: the same store, {@link #NONE} for a second one. */
    private static TankView merge(TankView so, TankView more) {
        if (more == null || so == null) {
            return so == null ? more : so;
        }
        return so == more ? so : NONE;
    }

    /**
     * The free space of the tanks holding key {@code index}, which no other key can fill, when its reported tanks
     * agree with its SIMULATE answer; else -1. As many copies as fit there never touch an empty tank.
     */
    static long ownSpace(CopyInputs inputs, int index, IntFunction<TankView> views) {
        TankView view = views.apply(index);
        if (view == null || !agrees(inputs, index, view)) {
            return -1L;
        }
        AEKey what = inputs.key(index);
        long space = 0L;
        for (int tank = 0; tank < view.tanks(); tank++) {
            space = what.equals(view.held(tank)) ? plus(space, Math.max(0L, view.space(tank))) : space;
        }
        return space;
    }

    private static boolean reachesEmpty(AEKey key, TankView view) {
        for (int tank = 0; tank < view.tanks(); tank++) {
            if (view.held(tank) == null && view.accepts(tank, key)) {
                return true;
            }
        }
        return false;
    }

    /** Whether an empty tank of {@code store} accepts two or more of the keys filling it. */
    private static boolean contested(CopyInputs inputs, TankView store, IntFunction<TankView> views) {
        for (int tank = 0; tank < store.tanks(); tank++) {
            if (store.held(tank) == null && takers(inputs, store, views, tank) > 1) {
                return true;
            }
        }
        return false;
    }

    private static int takers(CopyInputs inputs, TankView store, IntFunction<TankView> views, int tank) {
        int count = 0;
        for (int key = 0; key < inputs.size(); key++) {
            count += views.apply(key) == store && store.accepts(tank, inputs.key(key)) ? 1 : 0;
        }
        return count;
    }

    /** Whether the target's SIMULATE answer for {@code key} is what the reported tanks hold for it. */
    private static boolean agrees(CopyInputs inputs, int key, TankView view) {
        AEKey what = inputs.key(key);
        long space = 0L;
        for (int tank = 0; tank < view.tanks(); tank++) {
            AEKey held = view.held(tank);
            boolean usable = what.equals(held) || held == null && view.accepts(tank, what);
            space = usable ? plus(space, Math.max(0L, view.space(tank))) : space;
        }
        return inputs.fit(key) == Math.min(space, inputs.requested(key));
    }

    private static long plus(long a, long b) {
        long sum = a + b;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    /** A store with no tank. */
    private static final class NoTanks implements TankView {
        @Override
        public int tanks() {
            return 0;
        }

        @Override
        public AEKey held(int tank) {
            return null;
        }

        @Override
        public long space(int tank) {
            return 0L;
        }

        @Override
        public boolean accepts(int tank, AEKey key) {
            return false;
        }
    }
}
