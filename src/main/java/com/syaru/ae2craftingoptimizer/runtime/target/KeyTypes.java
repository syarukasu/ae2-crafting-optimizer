package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.List;

/**
 * The key types of one copy ({@link CopyInputs}), kept as its keys are added: for each key the first key of its type
 * (its leader) and the type's second key, and for each type how many of the copy's keys it holds. A push reads them for
 * every key of every chunk; each answer is a lookup, the walk over the keys happens once per key added.
 */
final class KeyTypes {
    private final IntArrayList leaders = new IntArrayList();
    /** At a leader's index: how many keys share its type. */
    private final IntArrayList counts = new IntArrayList();
    /** At a leader's index: the type's second key, or -1. */
    private final IntArrayList seconds = new IntArrayList();
    private int types;

    void clear() {
        leaders.clear();
        counts.clear();
        seconds.clear();
        types = 0;
    }

    /** The last of {@code keys} was just added to the copy. */
    void added(List<AEKey> keys) {
        int index = keys.size() - 1;
        int leader = leaderOf(keys, index);
        leaders.add(leader);
        counts.add(leader == index ? 1 : 0);
        seconds.add(-1);
        if (leader == index) {
            types++;
            return;
        }
        counts.set(leader, counts.getInt(leader) + 1);
        if (seconds.getInt(leader) < 0) {
            seconds.set(leader, index);
        }
    }

    /** The first of the keys before {@code index} that leads the type of key {@code index}, else {@code index}. */
    private int leaderOf(List<AEKey> keys, int index) {
        Object type = keys.get(index).getType();
        for (int leader = 0; leader < index; leader++) {
            if (leaders.getInt(leader) == leader && keys.get(leader).getType() == type) {
                return leader;
            }
        }
        return index;
    }

    /** The first key of the type of key {@code index}. */
    int leader(int index) {
        return leaders.getInt(index);
    }

    /** How many keys of the copy share the type of key {@code index} (itself included). */
    int sameType(int index) {
        return counts.getInt(leaders.getInt(index));
    }

    /** The first key of the type of {@code index} other than itself, or -1 when it is alone of its type. */
    int firstOther(int index) {
        int leader = leaders.getInt(index);
        return leader != index ? leader : seconds.getInt(leader);
    }

    int types() {
        return types;
    }
}
