package com.syaru.ae2craftingoptimizer.runtime;

/**
 * A skip that one call hands to the very next call it makes of the same method, and to no other: armed
 * just before the call, spent at that call's head (whatever it is spent on), cleared once the call
 * returns or throws. A call nested inside the next one (the same key or another) finds it spent.
 */
public final class NestedSkip {
    private boolean armed;

    /** The next call is to skip. */
    public void arm() {
        armed = true;
    }

    /** At a call's head: whether this call is the one armed for; the skip is spent either way. */
    public boolean spend() {
        boolean skip = armed;
        armed = false;
        return skip;
    }

    /** The armed call returned or threw: nothing is left armed. */
    public void disarm() {
        armed = false;
    }
}
