package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.function.ToLongFunction;

/**
 * Many copies in one push of a {@link RepeatPort}: its own {@code pushPattern} runs once, with one copy's inputs and all it
 * asks first, and where it adds an input to what it holds it adds as many times the amount ({@link #times}). What it holds
 * is left as that many pushes leave it, and those it tells of a change are told once: they only look again. No amount goes
 * past a long: copies beyond that are not taken, where the provider's own addition would wrap around and lose them. A push
 * that never gets to that point took one copy, or none, as it says. Server thread only.
 */
public final class Repeats {
    private static final Repeats NOW = new Repeats();
    /** The copies the push under way is for; 1 outside one. */
    private long asked = 1L;
    /** How many times each amount is added now. */
    private long times = 1L;
    /** The copies the last push began to add; 0 before it did. */
    private long begun;
    private boolean opened;

    private Repeats() {
    }

    /** Pushes up to {@code copies} copies of {@code inputs}, one copy's, into {@code provider}; the copies it took. */
    public static long push(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs, long copies) {
        NOW.asked = copies;
        NOW.begun = 0L;
        NOW.opened = false;
        try {
            boolean took = provider.pushPattern(details, inputs);
            return NOW.opened || !took ? NOW.begun : 1L;
        } finally {
            NOW.asked = 1L;
            NOW.times = 1L;
        }
    }

    /** Whether the last push got to where the provider adds its inputs: it took what it could then, and no more fits. */
    public static boolean opened() {
        return NOW.opened;
    }

    /** The copies the last push had begun to add when it threw; 1 where it had not got there, as any push. */
    public static long stranded() {
        return Math.max(1L, NOW.begun);
    }

    /**
     * The provider is about to add {@code inputs}, one copy's, to the amounts {@code stored}: whether it may, each then
     * {@link #times} over. False when not one copy more fits.
     */
    public static boolean begin(KeyCounter[] inputs, ToLongFunction<AEKey> stored) {
        if (NOW.asked <= 1L) {
            // Any other push, one made while the provider of this one tells of its change too.
            NOW.times = 1L;
            return true;
        }
        NOW.times = fitting(inputs, stored, NOW.asked);
        NOW.begun = NOW.times;
        NOW.opened = true;
        NOW.asked = 1L;
        return NOW.times > 0L;
    }

    /** How many times the provider adds each amount now. */
    public static long times() {
        return NOW.times;
    }

    /** The provider has added the inputs. */
    public static void end() {
        NOW.times = 1L;
    }

    /** The most copies, {@code copies} at most, that leave every stored amount a long. */
    private static long fitting(KeyCounter[] inputs, ToLongFunction<AEKey> stored, long copies) {
        KeyCounter one = new KeyCounter();
        for (KeyCounter input : inputs) {
            one.addAll(input);
        }
        long fitting = copies;
        for (Object2LongMap.Entry<AEKey> entry : one) {
            if (entry.getLongValue() > 0L) {
                long room = Long.MAX_VALUE - Math.max(0L, stored.applyAsLong(entry.getKey()));
                fitting = Math.min(fitting, room / entry.getLongValue());
            }
        }
        return fitting;
    }
}
