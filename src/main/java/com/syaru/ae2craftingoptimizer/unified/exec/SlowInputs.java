package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import java.util.function.IntPredicate;
import net.minecraft.world.level.Level;

/**
 * A task step's slow-lane inputs: the copy {@link InputResolver} chose and how many copies the choice
 * still covers. As in AE2, a push's copies leave the job's inventory before the provider is called, one
 * subtraction per key, and what the provider was not handed comes back after it ({@link CpuTakes}). A
 * step resolves at most a few times; every provider of the step pushes from the same choice.
 */
final class SlowInputs {
    private final BigCountTable table;
    private final InputResolver resolver;
    private final Resolution resolution = new Resolution();
    private int patternId = -1;
    private long covered;
    private long reserved;

    SlowInputs(BigCountTable table) {
        this(table, new ReservedTakes(new JobNeeds(null)));
    }

    /** The inputs of a job whose slots take what {@code rule} allows ({@link InputResolver.Rule}). */
    SlowInputs(BigCountTable table, InputResolver.Rule rule) {
        this.table = table;
        this.resolver = new InputResolver(table, resolution, rule);
    }

    /** Chooses anew the inputs of pattern {@code id}; returns the copies covered, at most {@code max}. */
    long cover(int id, IPatternDetails details, Level level, long max) {
        Diag.count(Diag.Counter.SLOW_RESOLVES);
        covered = resolver.resolve(details, level, max);
        patternId = covered > 0L ? id : -1;
        return covered;
    }

    /** The copies the step's choice for pattern {@code id} still covers, choosing anew when it covers none. */
    long covering(int id, IPatternDetails details, Level level, long max) {
        return patternId == id && covered > 0L ? Math.min(covered, max) : cover(id, details, level, max);
    }

    /** Whether the choice pushed last covers more copies: the next push of the step is of the same inputs. */
    boolean covers() {
        return covered > 0L;
    }

    /** The copies the step's choice covers, at most {@code max}, the keys {@code reused} accepts given back by each copy. */
    long reusing(long max, IntPredicate reused) {
        return resolver.copies(max, reused);
    }

    /** The held keys of {@code key}'s family. */
    Iterable<AEKey> variants(AEKey key) {
        return resolver.variants(key);
    }

    Resolution resolution() {
        return resolution;
    }

    /** Takes {@code copies} copies out of the job's inventory before a push, all or none: whether it did. */
    boolean reserve(long copies) {
        Diag.count(Diag.Counter.SLOW_TAKES);
        boolean taken = resolver.take(copies);
        reserved = taken ? copies : 0L;
        covered -= reserved;
        return taken;
    }

    /** Publish only the amounts the push consumed. Keep the remaining choice for the next provider. */
    void finish(PushReceipt receipt) {
        long copies = reserved;
        reserved = 0L;
        if (copies > 0L) {
            CpuTakes.finish(table, resolution.merged(), copies, receipt);
            resolver.pushed(receipt.taken());
            covered += copies - receipt.taken() - receipt.stranded();
        }
    }

    /** {@code copies} copies of the choice went as one batch, booked elsewhere: the next push chooses anew. */
    void batched(long copies) {
        resolver.pushed(copies);
        forget();
    }

    /** The step ended: the next one chooses anew. */
    void forget() {
        patternId = -1;
        covered = 0L;
    }
}
