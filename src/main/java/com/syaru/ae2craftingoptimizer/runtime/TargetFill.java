package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import net.minecraft.core.Direction;

/**
 * Fills the targets of a bulk push ({@link ProviderBulk}) with whole copies of its inputs. A chunk is
 * what every key fits alone, divided among the keys of its type, which may share the target's space (two
 * items in one inventory): so a chunk fits jointly, and the next chunk is probed against what is left,
 * until not one more copy fits. A key the target does not take in full is queued on its side, as AE2's
 * push queues a remainder; the provider is then busy and takes nothing more.
 */
final class TargetFill {
    private final CopyInputs inputs;

    TargetFill(CopyInputs inputs) {
        this.inputs = inputs;
    }

    /** Whole copies inserted into {@code target} of {@code port}, at most {@code ask}. */
    long full(BulkPort port, PatternProviderTarget target, Direction side, long ask) {
        long done = 0L;
        while (done < ask && !port.aco$bulkBusy()) {
            long chunk = chunk(target, ask - done);
            if (chunk <= 0L) {
                return done;
            }
            insert(port, target, side, chunk);
            done += chunk;
        }
        return done;
    }

    /**
     * The copies that fit jointly: each key's fit alone divided by the keys of its type; when that is
     * none but one whole copy of every key fits alone, one copy.
     */
    private long chunk(PatternProviderTarget target, long ask) {
        long joint = ask;
        long single = ask;
        for (int i = 0; i < inputs.size() && single > 0L; i++) {
            int same = inputs.sameType(i);
            long amount = inputs.amount(i);
            long request = AmountMath.saturatingMultiply(AmountMath.saturatingMultiply(ask, same), amount);
            long fits = target.insert(inputs.key(i), request, Actionable.SIMULATE) / amount;
            single = Math.min(single, fits);
            joint = Math.min(joint, fits / same);
        }
        return joint > 0L || single <= 0L ? Math.max(joint, 0L) : 1L;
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

    /** Inserts {@code copies} copies; whatever the target does not take joins the send list on {@code side}. */
    void insert(BulkPort port, PatternProviderTarget target, Direction side, long copies) {
        for (int i = 0; i < inputs.size(); i++) {
            long amount = copies * inputs.amount(i);
            long inserted = target.insert(inputs.key(i), amount, Actionable.MODULATE);
            if (inserted < amount) {
                port.aco$bulkQueue(inputs.key(i), amount - Math.max(inserted, 0L), side);
            }
        }
    }
}
