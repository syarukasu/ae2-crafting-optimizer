package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.stacks.AEKey;

/** What one machine takes of a deal ({@link SureDeal}) and has of it so far. */
final class Share {
    /** The copies dealt to it. */
    long dealt;
    private long most;
    /** Whether the last copy it takes goes in in part. */
    boolean part;
    /** The key that finds no more room after that, or null. */
    AEKey emptied;

    void clear() {
        dealt = 0L;
        most = 0L;
        part = false;
        emptied = null;
    }

    /** The machine takes {@code copies} copies, as {@code fill} told. */
    void takes(long copies, SureFill fill) {
        most = copies;
        part = fill.inPart();
        emptied = fill.emptied();
    }

    long left() {
        return most - dealt;
    }

    /** The whole copies it takes yet. */
    long whole() {
        return left() - (part ? 1L : 0L);
    }
}
