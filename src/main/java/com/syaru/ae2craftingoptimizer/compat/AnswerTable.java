package com.syaru.ae2craftingoptimizer.compat;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.CapabilityDispatcher;

/**
 * Yes-or-no answers kept per key for one generation ({@link FactoryInputs}): a clear from any thread ({@link #expire})
 * starts a new generation, seen before the next answer is used or kept; an answer is kept only when no clear came
 * between its question ({@link #get}) and its answer ({@link #keep}). Used on one thread (the server's); at most
 * {@link #LIMIT} answers, then they are dropped and asked again.
 */
final class AnswerTable {
    static final byte UNKNOWN = -1;
    static final int LIMIT = 1 << 14;
    /** No key: the answer is not kept. */
    static final long NONE = Long.MIN_VALUE;
    private final Long2ByteOpenHashMap kept = new Long2ByteOpenHashMap();
    private final AtomicInteger generation = new AtomicInteger();
    private int seen;
    private int asked = -1;

    AnswerTable() {
        kept.defaultReturnValue(UNKNOWN);
    }

    /** The key of table {@code table} (0 to 63), item id {@code item} (0 to 2^26 - 1) and count; {@link #NONE} outside. */
    static long key(int table, int item, int count) {
        if (table < 0 || table >= 1 << 6 || item < 0 || item >= 1 << 26 || count <= 0) {
            return NONE;
        }
        return (long) table << 58 | (long) item << 32 | (count & 0xFFFF_FFFFL);
    }

    /** A stack that is its item and count and nothing else: not empty, no tag, no serializable capability data. */
    static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && !stack.hasTag() && stack.areCapsCompatible((CapabilityDispatcher) null);
    }

    /** The answer kept for {@code key} in this generation, or {@link #UNKNOWN}. */
    byte get(long key) {
        current();
        asked = seen;
        return kept.get(key);
    }

    /** Keeps {@code answer} for {@code key}, unless a clear came since the question. */
    void keep(long key, byte answer) {
        current();
        if (asked == seen) {
            if (kept.size() >= LIMIT) {
                kept.clear();
            }
            kept.put(key, answer);
        }
        asked = -1;
    }

    /** Every answer kept so far is void (callable from any thread). */
    void expire() {
        generation.incrementAndGet();
    }

    int size() {
        return kept.size();
    }

    private void current() {
        int now = generation.get();
        if (now != seen) {
            kept.clear();
            seen = now;
        }
    }
}
