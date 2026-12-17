package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;

/**
 * A batch of one directional AdvancedAE processing pattern ({@code AdvProcessingPattern}) into one AdvancedAE
 * provider ({@link AdvDirectionalPort}), as successive calls of its {@code pushPattern} would go while each copy
 * fits whole: copy {@code j} goes to target {@code (rotation + j) mod count} of its round robin list, each key
 * into the face its pattern names. Per pass the batch takes the copies every target in turn can take whole
 * (each key's share of what fits beside the keys of its type, which may share one inventory: whole free stacks for
 * items, for other types one copy until the target took one; one copy per target in the first pass), inserts each target's share of each key in
 * one call, and passes again on what is left; it stops when no whole copy is sure to fit, and the step pushes on per
 * copy, as the provider's own push. The provider then holds what its push per copy
 * leaves: the same amounts per face, its round robin index, its send side and direction map after
 * {@code sendStacksOut}. Should a face take less than its estimate (faces sharing one inventory), the rest is
 * queued on that target's side, as the provider's push queues a remainder, and the batch stops: nothing is lost.
 */
public final class AdvDirectionalBatch {
    private static final String[] AUDITED = {"net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1",
        "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern", "appeng.crafting.pattern.AEProcessingPattern"};
    private final CopyInputs inputs;
    private Direction[] faces = new Direction[0];
    private long delivered;
    private long stranded;
    private int reached;
    private int shortAt;

    /** Batches of {@code inputs}, the copy its step chose. */
    public AdvDirectionalBatch(CopyInputs inputs) {
        this.inputs = inputs;
    }

    /**
     * Whether {@code details} may go by batch into {@code port}: a directional {@code AdvProcessingPattern} itself
     * whose every input key names a face, the provider open, unlocked and not blocking, no foreign mixin on the
     * classes whose push this reproduces. Resolves no target.
     */
    public static boolean ready(AdvDirectionalPort port, IPatternDetails details) {
        return details instanceof AdvProcessingPattern pattern && directional(pattern) && port.aco$open(details)
                && port.aco$plain() && Vetoes.CLEAR;
    }

    private static boolean directional(AdvProcessingPattern pattern) {
        return pattern.getClass() == AdvProcessingPattern.class && pattern.directionalInputsSet() && mapped(pattern);
    }

    /** Every possible key of every input names a face. */
    private static boolean mapped(AdvProcessingPattern pattern) {
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            for (GenericStack possible : input.getPossibleInputs()) {
                if (pattern.getDirectionSideForInputKey(possible.what()) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Pushes up to {@code copies} whole copies of {@code details} into {@code port}; returns the copies pushed. */
    public long push(AdvDirectionalPort port, IPatternDetails details, long copies, long tick) {
        delivered = 0L;
        stranded = 0L;
        reached = 0;
        shortAt = -1;
        AdvTargets targets = port.aco$targets().resolve(port, tick);
        if (!faced(details) || targets.machine() || targets.count() == 0) {
            return 0L;
        }
        int rotation = port.aco$rotation();
        try {
            passes(port, targets, rotation, Math.min(copies, inputs.maxCopies()));
        } catch (RuntimeException | Error failure) {
            quietly(() -> finish(port, details, targets, rotation), failure);
            throw failure;
        }
        finish(port, details, targets, rotation);
        return delivered;
    }

    /** The face of every key of the copy, as {@code getDirectionSideForInputKey} names it; false if one names none. */
    private boolean faced(IPatternDetails details) {
        if (!(details instanceof AdvProcessingPattern pattern)) {
            return false;
        }
        if (faces.length != inputs.size()) {
            faces = new Direction[inputs.size()];
        }
        for (int i = 0; i < faces.length; i++) {
            faces[i] = pattern.getDirectionSideForInputKey(inputs.key(i));
            if (faces[i] == null) {
                return false;
            }
        }
        return faces.length > 0;
    }

    /**
     * The first pass gives each target one copy at most: a copy that does not fit whole into faces sharing one
     * inventory (fewer slots than keys) is then queued exactly as the provider's own push queues it.
     */
    private void passes(AdvDirectionalPort port, AdvTargets targets, int rotation, long want) {
        int count = targets.count();
        long pass = 1L;
        while (pass > 0L && shortAt < 0 && delivered < want) {
            int start = (int) ((Math.floorMod(rotation, count) + delivered % count) % count);
            pass = Math.min(limit(port, targets, start, want - delivered), delivered == 0L ? count : Long.MAX_VALUE);
            if (pass > 0L) {
                insertAll(port, targets, start, pass);
            }
        }
    }

    /** The copies from {@code start} on that every target takes whole in its turn, at most {@code want}. */
    private long limit(AdvDirectionalPort port, AdvTargets targets, int start, long want) {
        int count = targets.count();
        long pass = want;
        for (int offset = 0; offset < count; offset++) {
            long ask = shares(want, offset, count);
            long fits = ask == 0L ? 0L : joint(port, targets, (start + offset) % count, ask);
            if (fits < ask) {
                pass = Math.min(pass, firstMiss(fits, offset, count));
            }
        }
        return pass;
    }

    /** The copy at which the target {@code offset} turns on, taking {@code fits} whole copies, first misses. */
    private static long firstMiss(long fits, int offset, int count) {
        return fits > (Long.MAX_VALUE - offset) / count ? Long.MAX_VALUE : fits * count + offset;
    }

    /** Of {@code copies} copies from a turn on, those of the target {@code offset} turns later. */
    private static long shares(long copies, int offset, int count) {
        return copies > offset ? (copies - offset - 1L) / count + 1L : 0L;
    }

    /**
     * The whole copies target {@code index} is sure to take into its faces: each key's share of what fits beside
     * the other keys of its type ({@link CopyInputs#jointCopies}), its keys seated once it took a copy.
     */
    private long joint(AdvDirectionalPort port, AdvTargets targets, int index, long ask) {
        long joint = ask;
        for (int i = 0; i < faces.length && joint > 0L; i++) {
            PatternProviderTarget face = targets.face(port, index, faces[i]);
            if (face == null) {
                return 0L;
            }
            long fit = face.insert(inputs.key(i), inputs.request(i, ask), Actionable.SIMULATE);
            joint = Math.min(joint, inputs.jointCopies(i, fit, seated(port, targets.count(), index)));
        }
        return Math.max(joint, 0L);
    }

    /** Whether target {@code index} took a whole copy: copy j goes to (rotation + j) mod count; a shortfall stops. */
    private boolean seated(AdvDirectionalPort port, int count, int index) {
        return delivered > Math.floorMod(index - Math.floorMod(port.aco$rotation(), count), count);
    }

    private void insertAll(AdvDirectionalPort port, AdvTargets targets, int start, long pass) {
        int count = targets.count();
        for (int offset = 0; offset < count && shortAt < 0; offset++) {
            long share = shares(pass, offset, count);
            if (share == 0L) {
                return;
            }
            int index = (start + offset) % count;
            stranded = share;
            boolean shortfall = insert(port, targets, index, share);
            delivered += share;
            stranded = 0L;
            reached = 0;
            shortAt = shortfall ? index : -1;
        }
    }

    /** Each key's share into its face; what a face does not take is queued. Whether a face took less. */
    private boolean insert(AdvDirectionalPort port, AdvTargets targets, int index, long share) {
        boolean shortfall = false;
        for (int i = 0; i < faces.length; i++) {
            reached = i + 1;
            long amount = share * inputs.amount(i);
            long inserted = targets.face(port, index, faces[i]).insert(inputs.key(i), amount, Actionable.MODULATE);
            if (inserted < amount) {
                port.aco$queue(inputs.key(i), amount - Math.max(inserted, 0L));
                shortfall = true;
            }
        }
        return shortfall;
    }

    /** The provider's state after the copies pushed, as after its own push of the last of them. */
    private void finish(AdvDirectionalPort port, IPatternDetails pattern, AdvTargets targets, int rotation) {
        if (delivered <= 0L) {
            return;
        }
        int count = targets.count();
        int last = (int) ((Math.floorMod(rotation, count) + (delivered - 1L) % count) % count);
        port.aco$finished(pattern, targets.side(shortAt >= 0 ? shortAt : last), last + 1);
    }

    /** Books the copies a throwing face left delivered, keeping the first failure. */
    private static void quietly(Runnable finish, Throwable failure) {
        try {
            finish.run();
        } catch (RuntimeException | Error secondary) {
            if (secondary != failure) {
                failure.addSuppressed(secondary);
            }
        }
    }

    /** The copies the last {@link #push} put into the provider, also when a face threw. */
    public long delivered() {
        return delivered;
    }

    /** The copies a face threw in while they were inserted, none of them {@link #delivered}. */
    public long stranded() {
        return stranded;
    }

    /** How many keys of the {@link #stranded} copies the throwing insert began, in key order. */
    public int reached() {
        return reached;
    }

    /** Read once, after the mixins of every mod were applied. */
    private static final class Vetoes {
        static final boolean CLEAR = clear();

        private Vetoes() {
        }

        private static boolean clear() {
            boolean clear = !ForeignMixins.advProviderVetoed("net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic");
            for (String name : AUDITED) {
                clear &= !ForeignMixins.classVetoed(name);
            }
            return clear;
        }
    }
}
