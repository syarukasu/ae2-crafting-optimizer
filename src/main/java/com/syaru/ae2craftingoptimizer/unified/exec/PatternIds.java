package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.runtime.bulk.FlatPatterns;
import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import it.unimi.dsi.fastutil.ints.Int2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.BitSet;

/**
 * Server-wide dense ids of the patterns that v3 jobs run, each with its flat form for the v3 executor.
 * Like the key ids of {@code KeyIndex.GLOBAL}, they stay valid when a job's CPU moves between grids, and like them
 * they are forgotten when the server stops ({@link Server}). Server thread only.
 */
public final class PatternIds {
    private static final KeyIndex<IPatternDetails> IDS = new KeyIndex<>();
    private static final ObjectArrayList<FlatPattern> FLATS = new ObjectArrayList<>();
    /** What a craft gives back of its own inputs, by pattern id; null where nobody asked yet. */
    private static final ObjectArrayList<FlatSide> RETURNED = new ObjectArrayList<>();

    private static final BitSet LOOSE = new BitSet();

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

    /** From now on the pattern's slots take more than their listed key (a tear card in a provider of it). */
    static void loosen(int id) {
        if (!LOOSE.get(id)) {
            LOOSE.set(id);
            FLATS.set(id, FLATS.get(id).loose());
        }
    }

    /** Whether {@code details} was loosened ({@link #loosen}). */
    static boolean loose(IPatternDetails details) {
        int id = LOOSE.isEmpty() ? -1 : IDS.lookup(details);
        return id >= 0 && LOOSE.get(id);
    }

    /** The pattern of {@code id}, or null. */
    public static IPatternDetails details(int id) {
        return id >= 0 && id < IDS.size() ? IDS.keyOf(id) : null;
    }

    /** Forgets every pattern and its flat form, once no job runs any more (the server stopped): ids start from 0 again. */
    static void clear() {
        IDS.clear();
        FLATS.clear();
        RETURNED.clear();
        LOOSE.clear();
    }

    /**
     * What a craft of the pattern {@code id} gives back of its own input keys ({@link Flats#returned}), asked of the
     * pattern once: a crafting pattern runs its recipe to answer.
     */
    static FlatSide returned(int id) {
        while (RETURNED.size() <= id) {
            RETURNED.add(null);
        }
        FlatSide known = RETURNED.get(id);
        if (known == null) {
            known = Flats.returned(details(id), flat(id));
            RETURNED.set(id, known);
        }
        return known;
    }

    /** The flat form of {@code id}, or null. */
    public static FlatPattern flat(int id) {
        return id >= 0 && id < FLATS.size() ? FLATS.get(id) : null;
    }

    /**
     * The flat form of an AE2 pattern. A plain processing pattern takes its cached direct form
     * ({@link FlatPatterns}) and may run on the fast lane, also through a direct sink; any other pattern runs
     * on the slow lane, where AE2's own input extraction (substitutes, container items) decides, so its inputs here are only the
     * first choice of each slot. They are exact (each slot takes only its one key) for AE2's processing
     * patterns, whose inputs match one key exactly, and for AE2's crafting patterns that allow no
     * substitutes and leave no container item; any other pattern (crafting with substitutes or remainders,
     * modded patterns) is not. A pattern with exact inputs may also take the fast lane, where only a
     * contract 3 adapter can claim it (a direct sink needs the direct form). Outputs are summed per key. Ids
     * are {@link KeyIndex#GLOBAL}'s.
     */
    private static final class Flats {
        private Flats() {
        }

        static FlatPattern of(int patternId, IPatternDetails details) {
            FlatPattern direct = FlatPatterns.of(details);
            if (direct != null) {
                return direct.withId(patternId);
            }
            FlatSide inputs = firstChoices(details);
            DispatchLane lane = inputs.exact() ? DispatchLane.FAST_BATCH : DispatchLane.SLOW_AE2;
            return new FlatPattern(patternId, inputs, FlatPatterns.outputs(details), lane);
        }

        private static FlatSide firstChoices(IPatternDetails details) {
            Int2LongLinkedOpenHashMap sums = new Int2LongLinkedOpenHashMap();
            boolean exact = details.getClass() == AEProcessingPattern.class || plainCrafting(details);
            for (IPatternDetails.IInput input : details.getInputs()) {
                GenericStack[] options = input.getPossibleInputs();
                exact &= options.length == 1 && input.getRemainingKey(options[0].what()) == null;
                if (options.length > 0) {
                    add(sums, options[0], input.getMultiplier());
                }
            }
            return FlatSide.of(sums.keySet().toIntArray(), sums.values().toLongArray(), exact);
        }

        /**
         * What one craft of {@code details} gives back of its own inputs: the outputs and the containers its slots' first
         * choices leave, of the keys {@code flat} takes.
         */
        static FlatSide returned(IPatternDetails details, FlatPattern flat) {
            Int2LongOpenHashMap gives = new Int2LongOpenHashMap();
            for (int i = 0; i < flat.outputCount(); i++) {
                gives.addTo(flat.outputKeyId(i), flat.outputPerExec(i));
            }
            for (IPatternDetails.IInput input : details.getInputs()) {
                GenericStack[] options = input.getPossibleInputs();
                AEKey left = options.length == 0 ? null : input.getRemainingKey(options[0].what());
                if (left != null) {
                    gives.addTo(KeyIndex.GLOBAL.idOf(left), input.getMultiplier());
                }
            }
            Int2LongLinkedOpenHashMap back = new Int2LongLinkedOpenHashMap();
            for (int i = 0; i < flat.inputCount(); i++) {
                long amount = gives.get(flat.inputKeyId(i));
                if (amount > 0L) {
                    back.put(flat.inputKeyId(i), amount);
                }
            }
            return FlatSide.of(back.keySet().toIntArray(), back.values().toLongArray());
        }

        /** An AE2 crafting pattern without substitutes: each slot then accepts its one listed key only. */
        private static boolean plainCrafting(IPatternDetails details) {
            return details.getClass() == AECraftingPattern.class && !((AECraftingPattern) details).canSubstitute;
        }

        private static void add(Int2LongLinkedOpenHashMap sums, GenericStack stack, long multiplier) {
            long amount = Math.multiplyExact(stack.amount(), multiplier);
            if (amount > 0) {
                sums.addTo(KeyIndex.GLOBAL.idOf(stack.what()), amount);
            }
        }
    }

    /**
     * The server-wide dense ids, released when the server stops. Key ids ({@link KeyIndex#GLOBAL}) and pattern ids
     * ({@link PatternIds}) live as long as the server: jobs, their tables and saved states, the waiting mask and every grid's
     * ledger read them. Once the server stopped, its CPUs, jobs, tickers and return store are gone, so nothing holds an
     * id any more; the ids are forgotten with the waits counted over them, and the keys and patterns of the world left
     * are no longer kept. A world entered again (single player) hands out ids from 0, as a fresh server does; a saved
     * job keeps its keys and patterns by name and value, not by id ({@code JobCodec}), so it reads back the same.
     */
    public static final class Server {
        private Server() {
        }

        /** Forgets every server-wide id; only after the server stopped ({@code ServerStoppedEvent}), jobs and tickers cleared. */
        public static void release() {
            WaitingBitMask.SHARED.clearAll();
            WaitingBitMask.LOGICS.clearAll();
            PatternIds.clear();
            KeyIndex.GLOBAL.clear();
        }
    }
}
