package com.syaru.ae2craftingoptimizer.unified.submit;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;

/**
 * Undoes a v3 submit whose up-front draw ({@code JobDraws#drawAll}) threw, so that the submit leaves
 * nothing behind: every item already drawn goes back to the network, and what the network does not take
 * (or refuses by throwing) goes to the {@code ReturnStore}, amounts beyond a long included; nothing stays
 * owed; the CPU's storage reservation is released, the job leaves its grid's runtime, and the CPU recounts
 * its free storage. A failure of the undo itself is reported beside the draw's, never instead of it.
 * Cold path: a throwing submit only.
 */
final class SubmitRollback {
    private final MEStorage inventory;
    private final IActionSource src;
    private final BigCountTable leftovers = new BigCountTable();
    private Throwable failure;

    private SubmitRollback(IGrid grid, IActionSource src) {
        this.inventory = grid == null ? null : grid.getStorageService().getInventory();
        this.src = src;
    }

    /**
     * Undoes the submit of {@code job} on {@code host} and its grid's {@code runtime}, its not yet drawn
     * items in {@code owed}; returns what failed during the undo (to add as suppressed), or null.
     */
    static Throwable undo(UnifiedHost host, GridRuntime<?> runtime, UnifiedJob job, BigCountTable owed) {
        SubmitRollback rollback = new SubmitRollback(host.aco$grid(), host.aco$src());
        BigCountTable held = job.cpuInventory();
        for (int id = 0; id < held.capacity(); id++) {
            if (!held.isZero(id)) {
                rollback.back(id, held.getBig(id));
            }
        }
        held.clearAll();
        owed.clearAll();
        job.release(runtime.waitingMask());
        host.aco$jobs().engine().finish(job.meta().jobId());
        runtime.jobs().remove(job.meta().jobId());
        ReturnStores.active().stash(host.aco$grid(), host.aco$level(), rollback.leftovers);
        host.aco$capacityChanged();
        return rollback.failure;
    }

    /**
     * Undoes the submit of {@code job} whose up-front draw came short ({@code JobDraws#drewShort}): the network gets
     * back what was drawn, as AE2 puts back a refused job's items; a failure of that undo goes on as thrown.
     */
    static void refuse(UnifiedHost host, GridRuntime<?> runtime, UnifiedJob job, BigCountTable owed) {
        Throwable undo = undo(host, runtime, job, owed);
        if (undo instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (undo instanceof Error error) {
            throw error;
        }
    }

    /**
     * Returns items taken from the network before a job could hold them (a standard craft whose job was not made): the
     * network gets them back and the {@code ReturnStore} what it does not take; a failure of that undo is added to
     * {@code failure}, which goes on.
     */
    static void giveBack(UnifiedHost host, KeyCounter taken, Throwable failure) {
        SubmitRollback rollback = new SubmitRollback(host.aco$grid(), host.aco$src());
        for (var held : taken) {
            rollback.back(KeyIndex.GLOBAL.idOf(held.getKey()), BigInteger.valueOf(held.getLongValue()));
        }
        ReturnStores.active().stash(host.aco$grid(), host.aco$level(), rollback.leftovers);
        if (rollback.failure != null) {
            failure.addSuppressed(rollback.failure);
        }
    }

    /** Returns {@code amount} of key {@code id} to the network; what it does not store joins the leftovers. */
    private void back(int id, BigInteger amount) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        BigInteger rest = amount;
        try {
            while (inventory != null && rest.signum() > 0) {
                long chunk = AmountMath.minBigAndLong(rest, Long.MAX_VALUE);
                long stored = Math.max(0L, inventory.insert(key, chunk, Actionable.MODULATE, src));
                rest = rest.subtract(BigInteger.valueOf(Math.min(stored, chunk)));
                if (stored < chunk) {
                    break;
                }
            }
        } catch (RuntimeException | Error thrown) {
            record(thrown);
        } finally {
            leftovers.addBig(id, rest);
        }
    }

    private void record(Throwable thrown) {
        if (failure == null) {
            failure = thrown;
        } else {
            failure.addSuppressed(thrown);
        }
    }
}
