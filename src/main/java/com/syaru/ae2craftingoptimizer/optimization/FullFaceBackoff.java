package com.syaru.ae2craftingoptimizer.optimization;

/** Retry policy for a witnessed full receiver, scoped to the rejected input. */
public final class FullFaceBackoff<K> {
    private static final int MAX_DELAY = 64;
    private K key;
    private long amount;
    private long observedTick;
    private long nextTryTick;
    private int delay;

    public boolean blocks(K offered, long offeredAmount, long now) {
        return key == offered && amount == offeredAmount && now >= observedTick && now < nextTryTick;
    }

    public long recordFull(K offered, long offeredAmount, long now) {
        if (key != offered || amount != offeredAmount || now < observedTick) clear();
        delay = delay == 0 ? 2 : Math.min(MAX_DELAY, delay << 1);
        key = offered;
        amount = offeredAmount;
        observedTick = now;
        nextTryTick = now > Long.MAX_VALUE - delay ? Long.MAX_VALUE : now + delay;
        return nextTryTick;
    }

    public boolean isCurrent(long deadline) {
        return key != null && nextTryTick == deadline;
    }

    public void clear() {
        key = null;
        delay = 0;
    }
}
