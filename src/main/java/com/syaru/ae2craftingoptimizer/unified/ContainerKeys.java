package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * The container items (buckets, tools) one copy of a slow-lane choice leaves, asked of AE2 only once the
 * choice is about to be pushed. A choice is made at every task visit, also by a visit whose providers then
 * take nothing; AE2's {@code getRemainingKey} fills the pattern's test grid and runs the recipe's
 * {@code getRemainingItems} each time. So the chosen templates are kept as they were taken, and the
 * remainders are asked for in the same order, with the same arguments, once per choice, before the first
 * provider gets a copy: a choice nobody takes asks nothing.
 */
final class ContainerKeys {
    private final ObjectArrayList<IPatternDetails.IInput> inputs = new ObjectArrayList<>();
    private final ObjectArrayList<AEKey> templates = new ObjectArrayList<>();
    private final LongArrayList multiples = new LongArrayList();
    private final KeyCounter counter = new KeyCounter();
    private boolean resolved;

    /** Starts a choice. */
    void clear() {
        inputs.clear();
        templates.clear();
        multiples.clear();
        counter.clear();
        resolved = false;
    }

    /** The choice takes {@code count} multiples of {@code template} for {@code input}. */
    void taken(IPatternDetails.IInput input, AEKey template, long count) {
        inputs.add(input);
        templates.add(template);
        multiples.add(count);
    }

    /** Asks AE2 for the remainders of the choice, once: what each template leaves, times its multiples. */
    void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        for (int i = 0; i < templates.size(); i++) {
            AEKey container = inputs.get(i).getRemainingKey(templates.get(i));
            if (container != null) {
                counter.add(container, multiples.getLong(i));
            }
        }
    }

    /** The container items one copy leaves. */
    KeyCounter counter() {
        resolve();
        return counter;
    }
}
