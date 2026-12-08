package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import net.minecraft.nbt.CompoundTag;

/** One big order on a CPU: what is left to make, the window in flight, and where it stands. */
public final class BigOrder {
    public static final int READY = 0;
    public static final int PLANNING = 1;
    public static final int RUNNING = 2;
    public static final int WAITING_MISSING = 3;
    public static final int WAITING_CPU = 4;
    public static final int ERROR_TOO_COMPLEX = 5;
    public static final int ERROR_UNSTAGEABLE = 6;
    public static final int ERROR_STAGING_LIMIT = 7;

    private final AEKey what;
    private BigInteger remaining;
    private long window;
    private int stagings;
    private int status;
    private long retryAt;

    public BigOrder(AEKey what, BigInteger amount) {
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("a big order needs a positive amount");
        }
        this.what = what;
        this.remaining = amount;
    }

    public AEKey what() {
        return what;
    }

    public BigInteger remaining() {
        return remaining;
    }

    /** The amount of the window in flight, 0 when none. */
    public long window() {
        return window;
    }

    public int status() {
        return status;
    }

    public boolean failed() {
        return status >= ERROR_TOO_COMPLEX;
    }

    boolean due(long now) {
        return (status == READY || status == WAITING_MISSING || status == WAITING_CPU) && now >= retryAt;
    }

    void status(int value) {
        status = value;
    }

    void waitUntil(int value, long tick) {
        status = value;
        retryAt = tick;
    }

    void started(long amount) {
        window = amount;
        status = RUNNING;
    }

    /** The window finished: its amount is made. Whether the order is complete. */
    boolean finished() {
        remaining = remaining.subtract(BigInteger.valueOf(window));
        window = 0;
        stagings = 0;
        status = READY;
        return remaining.signum() <= 0;
    }

    /** A window whose job is gone without finishing (lost on load) is planned again, nothing counted. */
    void check(boolean jobRunning) {
        if (!jobRunning) {
            window = 0;
            status = READY;
        }
    }

    /** Counts a staging round; false once the order staged too often without a window finishing. */
    boolean staged(int limit) {
        stagings++;
        return stagings <= limit;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("what", what.toTagGeneric());
        tag.putString("remaining", remaining.toString());
        tag.putLong("window", window);
        tag.putInt("stagings", stagings);
        tag.putInt("status", status == PLANNING ? READY : status);
        return tag;
    }

    static BigOrder load(CompoundTag tag) {
        AEKey what = AEKey.fromTagGeneric(tag.getCompound("what"));
        if (what == null) {
            return null;
        }
        BigOrder order = new BigOrder(what, new BigInteger(tag.getString("remaining")));
        order.window = tag.getLong("window");
        order.stagings = tag.getInt("stagings");
        order.status = tag.getInt("status");
        return order;
    }
}
