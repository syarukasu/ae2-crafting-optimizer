package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.Actionable;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyTargets;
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
    private long delivered;
    private int completedAt;
    private long stranded;
    private int reached;
    /** The targets (bit per index) that took one whole copy in this push: their keys are seated. */
    private int seated;

    TargetFill(CopyInputs inputs) {
        this.measures = new CopyTargets(inputs);
    }

    /** No insert in flight: {@link #stranded} is 0. */
    void reset() {
        delivered = 0L;
        completedAt = -1;
        stranded = 0L;
        reached = 0;
        seated = 0;
        measures.reset();
    }

    /** Whether target {@code index} took one whole copy in this push ({@link CopyTargets#jointCopies}). */
    boolean seated(int index) {
        return (seated & (1 << index)) != 0;
    }

    long delivered() {
        return delivered;
    }

    int completedAt() {
        return completedAt;
    }

    /** The copies of an insert a target threw in, 0 when every insert returned. */
    long stranded() {
        return stranded;
    }

    /** How many keys of the {@link #stranded} copies the insert began to hand over, in key order. */
    int reached() {
        return reached;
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
        PatternProviderTarget target = targets.target(index);
        measures.space(index, targets.cells(index));
        long joint = ask;
        long single = ask;
        for (int i = 0; i < inputs().size() && single > 0L; i++) {
            long fit = target.insert(inputs().key(i), inputs().request(i, ask, targets.rooms(index)), Actionable.SIMULATE);
            single = Math.min(single, Math.max(fit, 0L) / inputs().amount(i));
            joint = Math.min(joint, measures.jointCopies(index, i, fit, keysSeated, targets.rooms(index)));
        }
        joint = measures.capped(index, Math.max(joint, 0L));
        return joint > 0L || single <= 0L ? joint : 1L;
    }

    /** AE2's {@code adapterAcceptsAll} for one copy: the target takes some of every key. */
    boolean acceptsAny(PatternProviderTarget target) {
        for (int i = 0; i < inputs().size(); i++) {
            if (target.insert(inputs().key(i), inputs().amount(i), Actionable.SIMULATE) <= 0L) {
                return false;
            }
        }
        return true;
    }

    /**
     * Inserts {@code copies} copies on side {@code index}. Any excess joins the send list on that side. The first
     * copy into a target measures whether keys sharing it share one budget ({@link CopyTargets#measured}) and whether
     * keys of different types take room from one another ({@link CopyTargets#crossAfter}); a target whose
     * tanks were read has its first copy checked against the read ({@link CopyTargets#afterCopy}).
     * Should the target or the send list throw, the copies and the keys begun stay known ({@link #stranded}).
     */
    void insert(BulkPort port, BulkTargets targets, int index, long copies) {
        PatternProviderTarget target = targets.target(index);
        boolean checked = copies == 1L && measures.verifying(index);
        if (checked) {
            measures.beforeCopy(targets.cells(index));
        }
        boolean whole = each(port, targets, index, copies);
        if (checked) {
            measures.afterCopy(index, targets.cells(index), target);
        }
        seated |= whole ? 1 << index : 0;
        stranded = 0L;
        reached = 0;
        delivered += copies;
        completedAt = index;
    }

    /** Every key's {@code copies} copies into target {@code index}; whether it took them whole. */
    private boolean each(BulkPort port, BulkTargets targets, int index, long copies) {
        PatternProviderTarget target = targets.target(index);
        Direction side = targets.side(index);
        stranded = copies;
        boolean whole = true;
        CopyTargets.Faces faces = copies == 1L && !seated(index) ? key -> target : null;
        for (int i = 0; i < inputs().size(); i++) {
            reached = i + 1;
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

    private CopyInputs inputs() {
        return measures.inputs();
    }
}
