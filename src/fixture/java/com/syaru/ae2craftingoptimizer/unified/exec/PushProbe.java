package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;

/** Fixture access to a push's receipt and the booking that reads it ({@link PushReceipt}, {@link CpuTakes}). */
public final class PushProbe {
    private final PushReceipt receipt = new PushReceipt();

    public PushProbe reset() {
        receipt.reset();
        return this;
    }

    /** {@code took} copies went through AE2's push, then one more was handed to it ({@code inFlight}) and threw. */
    public PushProbe perCopy(int took, boolean inFlight) {
        for (int i = 0; i < took; i++) {
            receipt.handing();
            receipt.handed(true);
        }
        if (inFlight) {
            receipt.handing();
        }
        return this;
    }

    public PushProbe bulk(long pushed, long stranded, int keys) {
        receipt.bulk(pushed, stranded, keys);
        return this;
    }

    public long taken() {
        return receipt.taken();
    }

    public long stranded() {
        return receipt.stranded();
    }

    public long strandedAt(int index) {
        return receipt.strandedAt(index);
    }

    /**
     * Takes {@code copies} copies of {@code amounts} of {@code keys} (ids {@code ids}) out of {@code table} as a
     * push does, then books them against this receipt; whether the take went.
     */
    public boolean book(BigCountTable table, AEKey[] keys, int[] ids, long[] amounts, long copies) {
        CopyInputs inputs = new CopyInputs();
        for (int i = 0; i < keys.length; i++) {
            inputs.add(keys[i], amounts[i], ids[i], -1);
        }
        if (!CpuTakes.takeAll(table, inputs, copies)) {
            return false;
        }
        CpuTakes.finish(table, inputs, copies, receipt);
        return true;
    }
}
