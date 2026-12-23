package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Server-wide dense ids of the patterns that v3 jobs run, each with its flat form for the v3 executor.
 * Like the key ids of {@code KeyIndex.GLOBAL}, they stay valid when a job's CPU moves between grids, and like them
 * they are forgotten when the server stops ({@link ServerIds}). Server thread only.
 */
public final class PatternIds {
    private static final KeyIndex<IPatternDetails> IDS = new KeyIndex<>();
    private static final ObjectArrayList<FlatPattern> FLATS = new ObjectArrayList<>();

    private PatternIds() {
    }

    /** The id of {@code details}, assigning one (and building its flat form) on first sight. */
    public static int id(IPatternDetails details) {
        int id = IDS.idOf(details);
        while (FLATS.size() <= id) {
            FLATS.add(null);
        }
        if (FLATS.get(id) == null) {
            FLATS.set(id, Flats.of(id, details));
        }
        return id;
    }

    /** The pattern of {@code id}, or null. */
    public static IPatternDetails details(int id) {
        return id >= 0 && id < IDS.size() ? IDS.keyOf(id) : null;
    }

    /** Forgets every pattern and its flat form, once no job runs any more (the server stopped): ids start from 0 again. */
    static void clear() {
        IDS.clear();
        FLATS.clear();
    }

    /** The flat form of {@code id}, or null. */
    public static FlatPattern flat(int id) {
        return id >= 0 && id < FLATS.size() ? FLATS.get(id) : null;
    }
}
