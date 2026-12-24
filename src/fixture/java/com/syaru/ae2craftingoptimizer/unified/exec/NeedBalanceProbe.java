package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import java.math.BigInteger;

/**
 * Fixture access to one key's {@link NeedBalance} as {@link JobNeeds} makes it: the job holds {@code held} of key
 * {@code keyId}, the other tasks need {@code others}, and the pattern being chosen is {@code details} with
 * {@code remaining} executions left.
 */
public final class NeedBalanceProbe {
    private final NeedBalance balance = new NeedBalance();

    public NeedBalanceProbe(BigInteger held, BigInteger others, IPatternDetails details, BigInteger remaining,
            int keyId) {
        BigCountTable table = new BigCountTable();
        table.addBig(keyId, held);
        PatternNeeds own = new PatternNeeds(new TaskState(0, remaining), details, -1);
        balance.own(own, keyId);
        if (balance.held(table, keyId, AmountMath.clampToLong(others))) {
            balance.exact(held, others, own);
        }
    }

    /** {@link NeedBalance#room}. */
    public long room(long thisCopy) {
        return balance.room(thisCopy);
    }

    /** {@link NeedBalance#copies}. */
    public long copies(long perCopy, long max) {
        return balance.copies(perCopy, max);
    }

    /** The long path's largest amount ({@link NeedBalance#LIMIT}). */
    public static long limit() {
        return NeedBalance.LIMIT;
    }
}
