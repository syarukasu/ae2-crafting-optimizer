package com.syaru.ae2craftingoptimizer.compat.advancedae;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.compat.shape.ShapeChecks;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.audit.PushHooks;
import com.syaru.ae2craftingoptimizer.runtime.bulk.IdleHooks;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRooms;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;

/**
 * A batch of one processing pattern into one AdvancedAE provider ({@link AdvDirectionalPort}), as successive calls of
 * its {@code pushPattern} would go while each copy fits whole: copy {@code j} goes to target {@code (rotation + j) mod
 * count} of its round robin list, each key of a directional {@code AdvProcessingPattern} into the face its pattern
 * names, each key of any other processing pattern into the target's default face, as the provider's own push does. Per
 * pass the batch takes the copies every target in turn surely takes whole ({@link CopyTargets#jointCopies}; one copy
 * per target in the first pass, which measures the space keys share), inserts each target's share of each key in one
 * call, and passes again on what is left; it stops when no whole copy is sure to fit, and the step pushes on per copy.
 * The provider then holds what its push per copy leaves: the same amounts per face, round robin index, send side and
 * direction map. Should a face take less than its estimate, the rest is queued on that target's side, as the
 * provider's push queues a remainder, and the batch stops: nothing is lost.
 */
public final class AdvDirectionalBatch {
    private final CopyTargets measures;
    private Direction[] faces = new Direction[0];
    private long delivered;
    private long stranded;
    private int reached;
    private int shortAt;

    /** Batches of {@code inputs}, the copy its step chose. */
    public AdvDirectionalBatch(CopyInputs inputs) {
        this.measures = new CopyTargets(inputs);
    }

    /**
     * Whether {@code details} may go by batch into {@code port}: an {@code AdvProcessingPattern} itself, directional
     * with every input key naming a face or without directions, or an {@code AEProcessingPattern} itself; the provider
     * open, unlocked and not blocking, no foreign mixin on the classes whose push this reproduces. Resolves no target.
     */
    public static boolean ready(AdvDirectionalPort port, IPatternDetails details) {
        return AdvBatchPatterns.batchable(details) && port.aco$open(details) && port.aco$plain() && Vetoes.clear();
    }

    /** Tells hooks that count each push of the {@code copies} the last batch handed over; it told them of one. */
    public void tell(AdvDirectionalPort port, IPatternDetails details) {
        if (delivered > 1L && Vetoes.counted()) {
            port.aco$repeated(details, delivered - 1L);
        }
    }

    /** Whether the first and last copy of a batch go through the provider's own push ({@code PushHooks.EDGED}). */
    public static boolean edged(AdvDirectionalPort port) {
        return Vetoes.edged() && !Vetoes.IDLE.now(port, port.aco$host());
    }

    /** Pushes up to {@code copies} whole copies of {@code details} into {@code port}; returns the copies pushed. */
    public long push(AdvDirectionalPort port, IPatternDetails details, long copies, long tick) {
        delivered = 0L;
        stranded = 0L;
        reached = 0;
        shortAt = -1;
        measures.reset();
        AdvTargets targets = port.aco$targets().resolve(port, tick);
        if (!faced(details) || targets.machine() || targets.count() == 0) {
            return 0L;
        }
        int rotation = port.aco$rotation();
        try {
            passes(port, targets, rotation, Math.min(copies, inputs().maxCopies()));
        } catch (RuntimeException | Error failure) {
            quietly(() -> finish(port, details, targets, rotation), failure);
            throw failure;
        }
        finish(port, details, targets, rotation);
        return delivered;
    }

    /**
     * The face of every key of the copy: for a directional pattern as {@code getDirectionSideForInputKey} names it
     * (false if one names none), else the default face (null) for each.
     */
    private boolean faced(IPatternDetails details) {
        if (faces.length != inputs().size()) {
            faces = new Direction[inputs().size()];
        }
        AdvProcessingPattern pattern = AdvBatchPatterns.directional(details);
        for (int i = 0; i < faces.length; i++) {
            faces[i] = pattern == null ? null : pattern.getDirectionSideForInputKey(inputs().key(i));
            if (pattern != null && faces[i] == null) {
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
     * the other keys of its type ({@link CopyTargets#jointCopies}), its keys seated once it took a copy; none once
     * that copy showed tanks of a size not seen (the provider's push per copy goes on from there).
     */
    private long joint(AdvDirectionalPort port, AdvTargets targets, int index, long ask) {
        measures.space(index, Spaces.of(port, targets, index, faces));
        long joint = ask;
        boolean seated = seated(port, targets.count(), index);
        for (int i = 0; i < faces.length && joint > 0L; i++) {
            PatternProviderTarget face = targets.face(port, index, faces[i]);
            if (face == null || seated && measures.unseen(index, i)) {
                return 0L;
            }
            SlotRooms slots = targets.rooms(port, index, faces[i]);
            long fit = face.insert(inputs().key(i), inputs().request(i, ask, slots), Actionable.SIMULATE);
            joint = Math.min(joint, measures.jointCopies(index, i, fit, seated, slots));
        }
        return measures.capped(index, Math.max(joint, 0L));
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

    /**
     * Each key's share into its face, the rest queued; whether a face took less. A read target's first copy is checked.
     */
    private boolean insert(AdvDirectionalPort port, AdvTargets targets, int index, long share) {
        boolean checked = share == 1L && measures.verifying(index);
        if (checked) {
            measures.beforeCopy(targets.cells(port, index, faces[0]));
        }
        boolean shortfall = intoFaces(port, targets, index, share);
        if (checked) {
            measures.afterCopy(index, targets.cells(port, index, faces[0]), targets.face(port, index, faces[0]));
        }
        return shortfall;
    }

    /**
     * Each key's share into its face; whether a face took less. A target's first copy measures the space its keys share
     * ({@link CopyTargets#measured} on the partner key's face, {@link CopyTargets#crossAfter} across key types).
     */
    private boolean intoFaces(AdvDirectionalPort port, AdvTargets targets, int index, long share) {
        boolean probe = share == 1L && !seated(port, targets.count(), index);
        CopyTargets.Faces keyFaces = probe ? key -> targets.face(port, index, faces[key]) : null;
        boolean shortfall = false;
        for (int i = 0; i < faces.length; i++) {
            reached = i + 1;
            long amount = share * inputs().amount(i);
            long before = measures.beforeKey(i, keyFaces);
            long inserted = targets.face(port, index, faces[i]).insert(inputs().key(i), amount, Actionable.MODULATE);
            measures.afterKey(index, i, before, keyFaces);
            if (inserted < amount) {
                port.aco$queue(inputs().key(i), amount - Math.max(inserted, 0L));
                shortfall = true;
            }
        }
        return shortfall;
    }

    /** The provider's state as after its own push of the last copy: at a shortfall, the target that fell short. */
    private void finish(AdvDirectionalPort port, IPatternDetails pattern, AdvTargets targets, int rotation) {
        if (delivered <= 0L) {
            return;
        }
        int count = targets.count();
        int last = shortAt >= 0 ? shortAt : (int) ((Math.floorMod(rotation, count) + (delivered - 1L) % count) % count);
        port.aco$finished(pattern, targets.side(last), last + 1);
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

    private CopyInputs inputs() {
        return measures.inputs();
    }

    /** The space of an AdvancedAE provider's target for one copy ({@link AdvDirectionalBatch}). */
    private static final class Spaces {
        private Spaces() {
        }

        /**
         * The space of target {@code index} for a copy whose keys go into {@code faces} ({@link TargetCells}): its one
         * face's when every key goes into one face; with keys on several faces, an ME storage when one of them is (keys
         * of every type may share its budget), declared independent room when every one declares it, else nothing
         * known.
         */
        static TargetCells of(AdvDirectionalPort port, AdvTargets targets, int index, Direction[] faces) {
            TargetCells first = targets.cells(port, index, faces[0]);
            boolean one = true;
            boolean storage = first.shape() == TargetCells.STORAGE;
            boolean declared = first.shape() == TargetCells.INDEPENDENT;
            for (int i = 1; i < faces.length; i++) {
                int shape = targets.cells(port, index, faces[i]).shape();
                one &= faces[i] == faces[0];
                storage |= shape == TargetCells.STORAGE;
                declared &= shape == TargetCells.INDEPENDENT;
            }
            if (one) {
                return first;
            }
            if (storage) {
                return TargetCells.ME;
            }
            return declared ? TargetCells.DECLARED : TargetCells.NONE;
        }
    }

    /**
     * What other mods' mixins leave of the push {@link AdvDirectionalBatch} reproduces ({@link PushHooks}). Read once,
     * on the first directional batch, after the mixins of every mod were applied.
     */
    private static final class Vetoes {
        private static final String MIXIN = "AdvDirectionalBatchMixin";
        private static final String PROVIDER = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
        private static final String[] AUDITED = {"net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache",
            "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1",
            "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern",
            "appeng.crafting.pattern.AEProcessingPattern"};
        /** Declared after {@link #AUDITED}, which it reads. */
        private static final int HOOKS = hooks();
        private static final IdleHooks IDLE = new IdleHooks(AdvPatternProviderLogic.class, ShapeChecks.methods(MIXIN, PROVIDER));

        private Vetoes() {
        }

        /** Whether a batch may stand for the provider's pushes. */
        static boolean clear() {
            return HOOKS != PushHooks.KEPT;
        }

        /** Whether it may not for the first and the last copy of a run. */
        static boolean edged() {
            return HOOKS == PushHooks.EDGED;
        }

        /** Whether a hook counts each push. */
        static boolean counted() {
            return Counted.PUSHES;
        }

        private static final class Counted {
            static final boolean PUSHES = PushHooks.counts(PROVIDER);

            private Counted() {
            }
        }

        private static int hooks() {
            int hooks = PushHooks.of(PROVIDER, ShapeChecks.methods(MIXIN, PROVIDER));
            for (String name : AUDITED) {
                hooks = ForeignMixins.methodsVetoed(name, ShapeChecks.methods(MIXIN, name)) ? PushHooks.KEPT : hooks;
            }
            return hooks;
        }
    }
}
