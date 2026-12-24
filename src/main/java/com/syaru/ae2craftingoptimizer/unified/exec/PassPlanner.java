package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.AssemblyTurns;
import com.syaru.ae2craftingoptimizer.v3.exec.PassFold;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;

/**
 * Plans one job's passes once ({@link PassFold}): the byproduct shares of its tasks ({@link InputShare}) are
 * indexed when the job is made, with what each leaves for the tasks that go round
 * ({@link LoopSeed}), and the assembler turns are made when its CPU starts running other jobs
 * beside it and dropped when it stops; no pass decides either anew. A task outside every share group is
 * never asked for a first batch.
 */
final class PassPlanner {
    private final UnifiedJob job;
    private final InputShare[] shares;
    private final LoopSeed[] seeds;
    private PassFold fold;

    PassPlanner(UnifiedJob job) {
        this.job = job;
        this.shares = InputShare.index(job.tasks());
        this.seeds = LoopSeed.index(job.tasks());
        this.fold = new PassFold(marks(shares), marks(seeds), null);
    }

    private static long[] marks(Object[] rows) {
        long[] marks = PassFold.bits(rows.length);
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] != null) {
                PassFold.mark(marks, i);
            }
        }
        return marks;
    }

    /** The crafts of task {@code index}, at most {@code available}, that leave the job's loops their seeds. */
    long leaveSeeds(int index, long available) {
        LoopSeed seed = index < seeds.length ? seeds[index] : null;
        return seed == null ? available : seed.allow(job.cpuInventory(), available);
    }

    /** The CPU runs other jobs beside this one ({@code competing}) or not: the turns follow, kept while it does. */
    void prepare(boolean competing) {
        if (!competing) {
            fold = fold.withTurns(null);
        } else if (fold.turns() == null) {
            fold = fold.withTurns(new AssemblyTurns(job.tasks(),
                    id -> PatternIds.details(id) instanceof IMolecularAssemblerSupportedPattern));
        }
    }

    PassFold fold() {
        return fold;
    }

    /** The first batch of task {@code index}: its share of each byproduct it consumes, at most {@code available}. */
    long firstBatch(int index, long available) {
        long batch = available;
        for (InputShare slot = index < shares.length ? shares[index] : null; slot != null; slot = slot.next()) {
            batch = Math.min(batch, slot.allow(job.cpuInventory(), batch));
        }
        return batch;
    }

    /** What the assembler turns of this tick accepted (0 when the job does not compete). */
    long assembled() {
        return fold.turns() == null ? 0L : fold.turns().accepted();
    }
}
