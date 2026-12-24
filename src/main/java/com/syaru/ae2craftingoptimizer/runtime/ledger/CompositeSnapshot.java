package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.KeyCounter;

/** A borrowed front buffer. AE2 alone writes it and decides whether a rebuild changed its contents. */
public final class CompositeSnapshot {
    private KeyCounter published;
    private long revision;
    private int depth;

    public void begin() {
        depth++;
    }

    /** Only a successful outer return may expose the buffer. A failed rebuild stays on vanilla. */
    public void complete(KeyCounter front, boolean changed) {
        if (changed || depth != 1 || published == null) {
            revision++;
        }
        published = front;
        depth--;
    }

    public void invalidate() {
        published = null;
        revision++;
    }

    long revision() {
        return revision;
    }

    KeyCounter published() {
        return depth == 0 ? published : null;
    }

    /** Internal bridge to AE2's own, already published external storage cache. */
    public interface View {
        CompositeSnapshot aco$cache();

        boolean aco$canReadCache();
    }
}
