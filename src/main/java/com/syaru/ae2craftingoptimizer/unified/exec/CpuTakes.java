package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import java.math.BigInteger;

/**
 * Inputs leaving and coming back to a job's CPU inventory, in AE2's order: a push's inputs are taken
 * out before the provider is called, as {@code CraftingCpuLogic.executeCrafting} extracts a copy's
 * inputs before {@code pushPattern}, and what the provider was not handed goes back, as AE2 reinjects
 * them. Amounts are exact beyond a long.
 *
 * <p>Stranded inputs are those a push began to hand over when its provider or target threw, with no copy
 * completed for them. They stay out, as AE2 puts nothing back when {@code pushPattern} throws, so nothing
 * a target or a send list holds is counted twice; the keys the push never reached come back. No energy
 * is drawn, no output is awaited and the task keeps the copies, as AE2 draws, awaits and counts a copy
 * only once its push returned.</p>
 */
final class CpuTakes {
    private CpuTakes() {
    }

    /**
     * Takes {@code copies} copies of every key of {@code inputs}, all or none: whether the inventory held
     * them; one it does not hold is counted ({@link Diag.Counter#BATCH_STOCK_ERRORS}) and nothing leaves.
     */
    static boolean takeAll(BigCountTable table, CopyInputs inputs, long copies) {
        if (copies <= 0L || copies > inputs.maxCopies()) {
            return false;
        }
        for (int i = 0; i < inputs.size(); i++) {
            if (!table.hasAtLeastLong(inputs.keyId(i), inputs.amount(i) * copies)) {
                Diag.count(Diag.Counter.BATCH_STOCK_ERRORS);
                return false;
            }
        }
        for (int i = 0; i < inputs.size(); i++) {
            table.adjustReservation(inputs.keyId(i), -inputs.amount(i) * copies);
        }
        return true;
    }

    /** Settle a provisional debit against real pushes. A refusal never publishes a change or a supply. */
    static void finish(BigCountTable table, CopyInputs inputs, long copies, PushReceipt push) {
        long stranded = push.stranded();
        if (stranded > 0L) {
            Diag.count(Diag.Counter.BATCH_STRANDED);
        }
        long taken = push.taken();
        for (int i = 0; i < inputs.size(); i++) {
            long sent = taken + push.strandedAt(i);
            int id = inputs.keyId(i);
            if (sent < copies) {
                table.adjustReservation(id, inputs.amount(i) * (copies - sent));
            }
            if (sent > 0L) {
                table.markDirty(id);
            }
        }
    }

    /** Stranded copies of a direct pattern: counted, and the keys from {@code reached} on come back. */
    static void stranded(BigCountTable table, com.syaru.ae2craftingoptimizer.v3.core.FlatPattern flat, int reached,
            long copies) {
        if (copies <= 0L) {
            return;
        }
        Diag.count(Diag.Counter.BATCH_STRANDED);
        for (int i = Math.max(reached, 0); i < flat.inputCount(); i++) {
            add(table, flat.inputKeyId(i), flat.inputPerExec(i), copies);
        }
    }

    /** Puts back {@code copies} copies of every input of a fast-lane pattern. */
    static void giveBack(BigCountTable table, com.syaru.ae2craftingoptimizer.v3.core.FlatPattern pattern,
            long copies) {
        for (int i = 0; i < pattern.inputCount() && copies > 0L; i++) {
            add(table, pattern.inputKeyId(i), pattern.inputPerExec(i), copies);
        }
    }

    /** Adds {@code copies} times {@code perCopy} of key {@code id}; a key without an id is held by no inventory. */
    private static void add(BigCountTable table, int id, long perCopy, long copies) {
        long amount = AmountMath.exactOrNegative(perCopy, copies);
        if (id >= 0 && amount >= 0L) {
            table.restoreLong(id, amount);
        } else if (id >= 0) {
            table.restoreBig(id, product(perCopy, copies));
        }
    }

    private static BigInteger product(long perCopy, long copies) {
        return BigInteger.valueOf(perCopy).multiply(BigInteger.valueOf(copies));
    }
}
