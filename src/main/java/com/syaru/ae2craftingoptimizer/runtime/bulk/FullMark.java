package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import com.syaru.ae2craftingoptimizer.runtime.target.KeptTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.SideState;
import net.minecraft.world.level.Level;

/**
 * That every machine beside a provider was full for a pattern, and until when that stands: for as long as the provider
 * pushes into the same machines, each of them stands as it did, and none of them noted a change of its contents ({@link
 * Changes}). Looked at again after a second at the latest, should a machine change past its own setters.
 */
public final class FullMark {
    private static final long LASTS = 20L;
    private static final int UNSEEN = -1;
    private KeptTargets.Kept[] machines = new KeptTargets.Kept[1];
    private int[] counts = new int[1];
    /** Per machine, a key it had no room for. */
    private AEKey[] keys = new AEKey[1];
    private int size;
    private long until = Long.MIN_VALUE;

    /** {@code count} machines are about to be noted ({@link #note}). */
    void begin(int count) {
        if (machines.length < count) {
            machines = new KeptTargets.Kept[count];
            counts = new int[count];
            keys = new AEKey[count];
        }
        size = count;
        until = Long.MIN_VALUE;
    }

    /** Machine {@code index} has no room for {@code key}. */
    void note(int index, KeptTargets.Kept machine, AEKey key) {
        machines[index] = machine;
        counts[index] = count(machine);
        keys[index] = key;
    }

    /** All the machines noted are full as of tick {@code tick}. */
    void from(long tick) {
        until = tick + LASTS;
    }
    /**
     * Whether the machines are still full in tick {@code tick}, where the provider's sides are still the same. One that changed,
     * or was not looked at for a second, is looked at again: it is full for as long as it has no room for that key.
     */
    boolean stands(Level level, long tick) {
        if (until == Long.MIN_VALUE || until - tick > LASTS) {
            return false;
        }
        boolean late = tick >= until;
        boolean still = true;
        for (int i = 0; i < size && still; i++) {
            still = stands(i, level, late);
        }
        until = still && late ? tick + LASTS : until;
        return still;
    }

    private boolean stands(int index, Level level, boolean late) {
        KeptTargets.Kept machine = machines[index];
        if (!machine.stamp().unchanged(level)) {
            return false;
        }
        int now = count(machine);
        boolean asks = late || now != counts[index] || now == UNSEEN;
        if (asks && !fullAgain(machine.state(), keys[index])) {
            return false;
        }
        counts[index] = now;
        return true;
    }

    private static boolean fullAgain(SideState state, AEKey key) {
        return state.room(key) <= 0L && state.same();
    }

    /** {@link #UNSEEN} where the machine does not tell of its changes. */
    private static int count(KeptTargets.Kept machine) {
        Changes changes = machine.state().changes();
        return changes == null ? UNSEEN : changes.count();
    }
}
