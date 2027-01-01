package com.syaru.ae2craftingoptimizer.runtime.bulk;

/** What one bulk push handed over so far, and how far the insert in flight came, should a target throw in it. */
final class Handover {
    private long delivered;
    private int completedAt;
    private long stranded;
    private int reached;

    /** A push begins: no insert in flight, {@link #stranded} is 0. */
    void reset() {
        delivered = 0L;
        completedAt = -1;
        stranded = 0L;
        reached = 0;
    }

    /** An insert of {@code copies} copies begins, no key of them handed over yet. */
    void begin(long copies) {
        stranded = copies;
        reached = 0;
    }

    /** Key {@code key} of the insert in flight is handed over now. */
    void key(int key) {
        reached = key + 1;
    }

    /** The insert in flight returned: target {@code index} took {@code copies} copies, in part or not. */
    void end(int index, long copies) {
        stranded = 0L;
        reached = 0;
        delivered += copies;
        completedAt = copies > 0L ? index : completedAt;
    }

    long delivered() {
        return delivered;
    }

    int completedAt() {
        return completedAt;
    }

    /** The copies of an insert a target threw in, 0 when every insert returned. */
    long stranded() {
        return stranded;
    }

    /** How many keys of the {@link #stranded} copies the insert began to hand over, in key order. */
    int reached() {
        return reached;
    }
}
