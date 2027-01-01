package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.Actionable;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import net.minecraft.core.Direction;

/**
 * Fills the targets of a bulk push ({@link ProviderBulk}) with whole copies of its inputs. A chunk is
 * what every key is sure to fit beside the keys of its type, which may share the target's space (two
 * items in one inventory): an equal share of the whole free stacks for items, the whole fit for a key alone
 * of its type; for other types one copy first, then the fit divided among them. So a chunk fits jointly, and the next chunk is probed against what
 * is left, until not one more copy fits. A key the target does not take in full is queued on its side, as AE2's
 * push queues a remainder; the provider is then busy and takes nothing more.
 */
final class TargetFill {
    private final CopyTargets measures;
    private final TargetAnswers answers;
    private final Handover done;
    /** The targets (bit per index) that took one whole copy in this push: their keys are seated. */
    private int seated;
    /** The key the last {@link #chunk} leaves no room for once it is in; -1 where another copy may go in, whole or in part. */
    private int emptied;

    TargetFill(CopyInputs inputs, TargetAnswers answers, Handover done) {
        this.measures = new CopyTargets(inputs);
        this.answers = answers;
        this.done = done;
    }

    /** A push begins: nothing is known of its targets. */
    void reset() {
        done.reset();
        answers.forget();
        seated = 0;
        measures.reset();
    }

    TargetAnswers answers() {
        return answers;
    }

    Handover done() {
        return done;
    }

    /** Whether target {@code index} took one whole copy in this push ({@link CopyTargets#jointCopies}). */
    boolean seated(int index) {
        return (seated & (1 << index)) != 0;
    }
    /** Whole copies inserted on side {@code index} of {@code port}, at most {@code ask}. */
    long full(BulkPort port, BulkTargets targets, int index, long ask) {
        long done = 0L;
        while (done < ask && !port.aco$bulkBusy()) {
            long chunk = chunk(targets, index, ask - done, seated(index));
            if (chunk <= 0L) {
                return done;
            }
            insert(port, targets, index, chunk);
            done += chunk;
        }
        return done;
    }

    /**
     * The copies that fit jointly: each key's share of what fits beside the other keys of its type
     * ({@link CopyTargets#jointCopies}, {@code keysSeated} once the target took one whole copy in this push), after the
     * target's space was looked at once ({@link CopyTargets#space}) and capped where it may take one copy at a time
     * ({@link CopyTargets#capped}); when that is none but one whole copy of every key fits alone, one copy, as AE2's push
     * per copy.
     */
    long chunk(BulkTargets targets, int index, long ask, boolean keysSeated) {
        boolean apart = targets.typesApart(index);
        measures.space(index, apart && inputs().onePerTank() ? TargetCells.NONE : targets.cells(index), apart);
        long joint = ask;
        long single = ask;
        for (int i = 0; i < inputs().size() && single > 0L; i++) {
            long amount = inputs().amount(i);
            long request = inputs().request(i, ask, targets.rooms(index));
            long fit = answers.fit(targets, index, i, request);
            single = Math.min(single, fit / amount);
            joint = Math.min(joint, measures.jointCopies(index, i, fit, keysSeated, targets.rooms(index)));
        }
        joint = measures.capped(index, Math.max(joint, 0L));
        long chunk = joint > 0L || single <= 0L ? joint : 1L;
        emptied = chunk > 0L ? answers.spentBy(chunk) : -1;
        return chunk;
    }

    /**
     * The key that finds no room once the last {@link #chunk} is in, or -1: what the target takes of it alone is exactly that
     * chunk. Asked of it alone, the target then mostly says that it is full ({@link #full}).
     */
    int emptied() {
        return emptied;
    }

    /**
     * Inserts {@code copies} copies on side {@code index}. Any excess joins the send list on that side. The first
     * copy into a target measures whether keys sharing it share one budget ({@link CopyTargets#measured}) and whether
     * keys of different types take room from one another ({@link CopyTargets#crossAfter}); a target whose
     * tanks were read has its first copy checked against the read ({@link CopyTargets#afterCopy}).
     * Should the target or the send list throw, the copies and the keys begun stay known ({@link Handover#stranded}).
     */
    void insert(BulkPort port, BulkTargets targets, int index, long copies) {
        PatternProviderTarget target = targets.target(index);
        answers.forget();
        targets.rooms(index).filled();
        boolean checked = copies == 1L && measures.verifying(index);
        if (checked) {
            measures.beforeCopy(targets.cells(index));
        }
        boolean whole = each(port, targets, index, copies);
        if (checked) {
            measures.afterCopy(index, targets.cells(index), target);
        }
        seated |= whole ? 1 << index : 0;
        done.end(index, copies);
    }

    /** Every key's {@code copies} copies into target {@code index}; whether it took them whole. */
    private boolean each(BulkPort port, BulkTargets targets, int index, long copies) {
        PatternProviderTarget target = targets.target(index);
        Direction side = targets.side(index);
        done.begin(copies);
        boolean whole = true;
        CopyTargets.Faces faces = copies == 1L && !seated(index) && !targets.typesApart(index)
                ? key -> target : null;
        for (int i = 0; i < inputs().size(); i++) {
            done.key(i);
            long amount = copies * inputs().amount(i);
            long before = measures.beforeKey(i, faces);
            long inserted = target.insert(inputs().key(i), amount, Actionable.MODULATE);
            measures.afterKey(index, i, before, faces);
            if (inserted < amount) {
                port.aco$bulkQueue(inputs().key(i), amount - Math.max(inserted, 0L), side);
                whole = false;
            }
        }
        return whole;
    }

    CopyInputs inputs() {
        return measures.inputs();
    }
}
