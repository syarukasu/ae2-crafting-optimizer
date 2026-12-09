package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import net.minecraft.world.level.Level;

/**
 * A task step's slow-lane inputs: the copy {@link InputResolver} chose and how many copies the choice
 * still covers. Nothing leaves the job's inventory until a provider took it: the copies pushed are then
 * taken at once, one subtraction per key, so a refusal or a remainder has nothing to put back and no
 * rollback can look like a supply. A step resolves at most a few times; every provider of the step
 * pushes from the same choice.
 */
final class SlowInputs {
    private final InputResolver resolver;
    private final Resolution resolution = new Resolution();
    private int patternId = -1;
    private long covered;

    SlowInputs(BigCountTable table) {
        this.resolver = new InputResolver(table, resolution);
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

    Resolution resolution() {
        return resolution;
    }

    /** {@code copies} copies went to a provider: they leave the job's inventory now. */
    void pushed(long copies) {
        Diag.count(Diag.Counter.SLOW_TAKES);
        resolver.take(copies);
        covered -= copies;
    }

    /** The step ended: the next one chooses anew. */
    void forget() {
        patternId = -1;
        covered = 0L;
    }
}
