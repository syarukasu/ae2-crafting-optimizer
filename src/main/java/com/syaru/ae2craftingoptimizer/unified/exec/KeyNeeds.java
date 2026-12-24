package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * One key's rows in {@link JobNeeds}: the tasks that take the key as a slot's primary input ({@link PatternNeeds}). A
 * task's need of the key is what its remaining executions take net of what they give back, plus the most one execution
 * takes beyond what comes back before the next ({@code rem * net + min(gross, back)}): what the job must hold for the
 * task never to wait on a key something else took.
 */
final class KeyNeeds {
    private final int id;
    private final ObjectArrayList<PatternNeeds> rows = new ObjectArrayList<>();

    private KeyNeeds(int id) {
        this.id = id;
    }

    /** The rows of key {@code id} in {@code byKey}, made on first use. */
    static KeyNeeds of(Int2ObjectOpenHashMap<KeyNeeds> byKey, int id) {
        return byKey.computeIfAbsent(id, KeyNeeds::new);
    }

    void add(PatternNeeds task) {
        rows.add(task);
    }

    /** The need of every row but {@code skip}'s ({@code onlyAlone}: of the slots that take the key alone), held at a long. */
    long others(boolean onlyAlone, IPatternDetails skip) {
        long total = 0L;
        for (PatternNeeds row : rows) {
            long rem = row.task().remainingClamped();
            if (row.details() != skip && rem > 0L) {
                long gross = row.gross(id, onlyAlone);
                long back = row.back(id);
                long need = AmountMath.saturatingMultiply(rem, Math.max(0L, gross - back));
                total = sum(total, sum(need, Math.min(gross, back)));
            }
        }
        return total;
    }

    /** {@link #others} exact, beyond a long. */
    BigInteger othersExact(boolean onlyAlone, IPatternDetails skip) {
        BigInteger total = BigInteger.ZERO;
        for (PatternNeeds row : rows) {
            if (row.details() != skip && !row.task().isDone()) {
                long gross = row.gross(id, onlyAlone);
                long back = row.back(id);
                BigInteger net = BigInteger.valueOf(Math.max(0L, gross - back));
                total = total.add(row.task().remainingExecutions().multiply(net)).add(BigInteger.valueOf(Math.min(gross, back)));
            }
        }
        return total;
    }

    static long sum(long left, long right) {
        return right > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + right;
    }
}
