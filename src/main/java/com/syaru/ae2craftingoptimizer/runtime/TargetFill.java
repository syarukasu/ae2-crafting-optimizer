package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import java.util.function.IntFunction;

/**
 * Fills the targets of a bulk push ({@link ProviderBulk}) with whole copies of its inputs. A chunk is
 * what every key is sure to fit beside the keys of its type, which may share the target's space (two
 * items in one inventory): an equal share of the whole free stacks for items, the whole fit for a key alone
 * of its type; for other types one copy first, then the fit divided among them. So a chunk fits jointly, and the next chunk is probed against what
 * is left, until not one more copy fits. A key the target does not take in full is queued on its side, as AE2's
 * push queues a remainder; the provider is then busy and takes nothing more.
 */
final class TargetFill {
    private final CopyInputs inputs;
    private long delivered;
    private int completedAt;
    private long stranded;
    private int reached;
    /** The targets (bit per index) that took one whole measured copy in this push: their keys are seated. */
    private int seated;

    TargetFill(CopyInputs inputs) {
        this.inputs = inputs;
    }

    /** No insert in flight: {@link #stranded} is 0. */
    void reset() {
        delivered = 0L;
        completedAt = -1;
        stranded = 0L;
        reached = 0;
        seated = 0;
        inputs.resetTanks();
    }

    /** Whether target {@code index} took one whole copy in this push ({@link CopyInputs#jointCopies}). */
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
     * ({@link CopyInputs#jointCopies}, {@code keysSeated} once the target took one whole copy in this push);
     * when that is none but one whole copy of every key fits alone, one copy, as AE2's push per copy.
     */
    long chunk(BulkTargets targets, int index, long ask, boolean keysSeated) {
        if (probe(targets.target(index), ask) <= 0L) {
            return 0L;
        }
        TankView view = targets.view(index);
        IntFunction<TankView> views = key -> view;
        long joint = ask;
        for (int i = 0; i < inputs.size() && joint > 0L; i++) {
            joint = Math.min(joint, inputs.jointCopies(index, i, keysSeated, views));
        }
        return joint > 0L ? joint : 1L;
    }

    /** Asks the target for every key alone (SIMULATE, recorded): the whole copies all of them fit alone. */
    private long probe(PatternProviderTarget target, long ask) {
        long single = ask;
        for (int i = 0; i < inputs.size() && single > 0L; i++) {
            long request = inputs.request(i, ask);
            long fit = target.insert(inputs.key(i), request, Actionable.SIMULATE);
            inputs.probed(i, fit, request);
            single = Math.min(single, Math.max(fit, 0L) / inputs.amount(i));
        }
        return single;
    }

    /** Whether a copy into target {@code index} measures its tanks: the first, and each while their size is not seen. */
    private boolean measures(int index, long copies) {
        return copies == 1L && (!seated(index) || inputs.unseenAny(index));
    }

    /** Where an insert goes: the provider, its targets, the target's index, and the target when it measures. */
    private record Slot(BulkPort port, BulkTargets targets, int index, PatternProviderTarget probe) {
    }

    /** One key's copies into the slot's target, measured when it measures; whether the target took them whole. */
    private boolean insertKey(Slot slot, int key, long copies) {
        long amount = copies * inputs.amount(key);
        long before = inputs.partnerFit(key, slot.probe());
        long inserted = slot.targets().target(slot.index()).insert(inputs.key(key), amount, Actionable.MODULATE);
        inputs.measured(slot.index(), key, before, slot.probe());
        if (inserted < amount) {
            slot.port().aco$bulkQueue(inputs.key(key), amount - Math.max(inserted, 0L), slot.targets().side(slot.index()));
            return false;
        }
        return true;
    }

    /** AE2's {@code adapterAcceptsAll} for one copy: the target takes some of every key. */
    boolean acceptsAny(PatternProviderTarget target) {
        for (int i = 0; i < inputs.size(); i++) {
            if (target.insert(inputs.key(i), inputs.amount(i), Actionable.SIMULATE) <= 0L) {
                return false;
            }
        }
        return true;
    }

    /**
     * Inserts {@code copies} copies on side {@code index}. Any excess joins the send list on that side. The first
     * copy into a target measures its tank size for keys sharing it ({@link CopyInputs#measured}), and so does every
     * single copy while that size is not seen, until a copy shows it.
     * Should the target or the send list throw, the copies and the keys begun stay known ({@link #stranded}).
     */
    void insert(BulkPort port, BulkTargets targets, int index, long copies) {
        PatternProviderTarget target = targets.target(index);
        stranded = copies;
        boolean whole = true;
        Slot slot = new Slot(port, targets, index, measures(index, copies) ? target : null);
        for (int i = 0; i < inputs.size(); i++) {
            reached = i + 1;
            whole &= insertKey(slot, i, copies);
        }
        seated |= whole && slot.probe() != null ? 1 << index : 0;
        stranded = 0L;
        reached = 0;
        delivered += copies;
        completedAt = index;
    }
}
