package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.Arrays;

/**
 * What one push of whole copies of {@link CopyInputs} learns of its targets, target by target: the space each declares
 * or whose tanks are read ({@link TankRooms}), and what a first copy into a target showed of keys sharing its space
 * ({@link Sizes}). It belongs to the push (a provider's bulk push, an AdvancedAE batch), not to the copy: the copy
 * is the same for every target, and each push starts knowing nothing ({@link #reset}).
 */
public final class CopyTargets {
    private final CopyInputs inputs;
    private final Sizes tanks = new Sizes();
    private final TankRooms rooms = new TankRooms();
    /** Per key, what it took on its face before the key being inserted in a first copy; -1 when not read. */
    private long[] cross = new long[0];
    /** The target looked at last keeps keys of different types apart. */
    private boolean apart;

    /** What the pushes of copies of {@code inputs} learn of their targets. */
    public CopyTargets(CopyInputs inputs) {
        this.inputs = inputs;
    }

    /** The copy whose targets these are. */
    public CopyInputs inputs() {
        return inputs;
    }

    /** A push begins: no target measured or read yet. */
    public void reset() {
        tanks.reset(inputs.size());
        rooms.reset();
    }

    /**
     * Looks at target {@code target}'s space ({@link TargetCells}) before its next chunk, once: what it declares, or its
     * tanks read once for the copy's tank keys ({@link TankRooms}). {@link #jointCopies} and {@link #capped} of that
     * target then go by it.
     */
    public void space(int target, TargetCells cells) {
        space(target, cells, false);
    }

    /** {@link #space} of a target that keeps keys of different types apart ({@code typesApart}): no first copy has to show it. */
    public void space(int target, TargetCells cells, boolean typesApart) {
        apart = typesApart;
        rooms.look(target, cells, inputs);
    }

    /**
     * The chunk of target {@code target} of {@code joint} copies all keys fit: one copy where the target may not take
     * more at once exactly as AE2's push per copy (an ME storage and keys of several types, a target whose first copy
     * is still to be checked or that showed other than it read), else {@code joint}.
     */
    public long capped(int target, long joint) {
        return rooms.cap(target, joint, inputs);
    }

    /** Whether the next copy into target {@code target} is its first, checked by {@link #beforeCopy}/{@link #afterCopy}. */
    public boolean verifying(int target) {
        return rooms.pending(target);
    }

    /** Reads the target's tanks just before its first copy. */
    public void beforeCopy(TargetCells cells) {
        rooms.before(cells, inputs);
    }

    /** Checks target {@code target} after its first copy went in: trusted for batches, or one copy at a time. */
    public void afterCopy(int target, TargetCells cells, PatternProviderTarget sim) {
        rooms.after(target, cells, sim, inputs);
    }

    /**
     * The whole copies of key {@code index} sure to fit on target {@code target} beside the other keys of its
     * type, of {@code fit}, what the target takes of it alone (SIMULATE, which does not fill the target). A key
     * alone of its type has the target to itself. Items of one type share the target's free slots: each key is
     * sure of an equal share of the whole free slots, each of what one slot takes ({@code slots}: a stack, or more in a
     * drawer or an enlarged slot), none when there are fewer such slots than keys (room left in a
     * key's own part-filled stack is not counted: AE2's insert fills a target's slots in slot order, so an empty slot
     * before that stack can take the key first and leave another key short). Slots of more than an int are counted one by
     * one instead ({@link SlotRooms#sure}). A key whose share is less than a copy, as in a machine with one slot for each
     * ingredient, is sure of what goes on top of it where AE2's insert puts it first ({@link SlotRooms#onTop}). Other
     * types share tanks or buffers whose bounds a simulation does not show: until one whole copy went into the target
     * ({@code seated}) at most one copy, which a machine with one tank queues in part as AE2's push does. That copy shows the space ({@link #measured}): a
     * shared budget is divided among the keys of the type; anything else (tanks, whose room a fit does not tell apart
     * from the room another key may take): one copy at a time. A target's tanks are read instead where its handler
     * shows them ({@link #space}). A target that declares room of its own per key ({@link TargetCells#INDEPENDENT})
     * gives every key its whole fit; a target whose tanks were read gives a tank key the room no other key of the copy
     * can take. With keys of several types, no type has the target to itself until one copy went in ({@code seated}):
     * that copy shows whether a key of one type takes room from a key of another ({@link #crossAfter}), and a target
     * where it does takes one copy at a time, as AE2's push per copy.
     */
    public long jointCopies(int target, int index, long fit, boolean seated, SlotRooms slots) {
        long copies = jointOfType(target, index, fit, seated, slots);
        return probing(target, seated) ? Math.min(copies, 1L) : copies;
    }

    /**
     * Whether target {@code target} takes one copy first because keys of several types may share its space: until that
     * copy showed whether a key of one type takes room from a key of another ({@link #crossAfter}), no type has the
     * target to itself. A target that declares room of its own per key needs no such copy.
     */
    private boolean probing(int target, boolean seated) {
        return !seated && inputs.types() > 1 && !apart && !rooms.independent(target);
    }

    private long jointOfType(int target, int index, long fit, boolean seated, SlotRooms slots) {
        long amount = inputs.amount(index);
        int same = inputs.sameType(index);
        if (same == 1 || fit <= 0L || rooms.independent(target)) {
            return Math.max(fit, 0L) / amount;
        }
        if (inputs.key(index) instanceof AEItemKey item) {
            long sure = slots.sure(item, same);
            long slot = slots.of(item);
            long share = sure >= 0L ? Math.min(fit, sure) : fit / slot / same * slot;
            return (share >= amount ? share : Math.min(fit, slots.onTop(item))) / amount;
        }
        return shareOfType(target, index, fit, seated) / amount;
    }

    /**
     * What key {@code index} (not an item) surely takes of {@code fit} beside the other keys of its type: the room no
     * other key can take where the target's tanks were read ({@link TankRooms}), else as its first copy measured.
     */
    private long shareOfType(int target, int index, long fit, boolean seated) {
        if (rooms.reads(target, index, inputs)) {
            return Math.min(fit, rooms.room(index));
        }
        long tank = seated ? tanks.size(target, inputs.leader(index)) : Sizes.UNKNOWN;
        return tank < 0L ? Math.min(inputs.amount(index), fit) : fit / inputs.sameType(index);
    }

    /**
     * One copy of key {@code index} went into target {@code target}; {@code before} was {@link CopyInputs#partnerFit}
     * just before. The partner's drop tells the space: the copy exactly (one shared budget, as an ME storage, or no
     * bound at all); anything else is tanks ({@link Sizes#UNKNOWN}): a drop of a whole tank the partner could have
     * used does not tell how much of the partner's fit is room of its own tanks, so a fit cannot be shared out safely
     * (3.0.2: tanks of 27,000, oil in two of them, water and oil by 250: a share by tank size queued 12,759 of oil
     * where AE2's push per copy queues nothing).
     */
    public void measured(int target, int index, long before, PatternProviderTarget partner) {
        if (before < 0L) {
            return;
        }
        long delta = before - inputs.partnerFit(index, partner);
        long amount = inputs.amount(index);
        tanks.record(target, inputs.leader(index), delta == amount || before == Long.MAX_VALUE ? 0L
                : Sizes.UNKNOWN);
    }

    /**
     * Just before key {@code index} of a target's first copy goes in ({@code faces}; null for any other copy): reads
     * what the keys it may share space with take now ({@link #crossBefore}) and returns {@link CopyInputs#partnerFit} on
     * the partner key's face, which {@link #afterKey} then measures.
     */
    public long beforeKey(int index, Faces faces) {
        crossBefore(index, faces);
        return inputs.partnerFit(index, partnerFace(index, faces));
    }

    /** Key {@code index} of target {@code target}'s first copy went in: {@link #measured} and {@link #crossAfter}. */
    public void afterKey(int target, int index, long before, Faces faces) {
        measured(target, index, before, partnerFace(index, faces));
        crossAfter(target, index, faces);
    }

    private PatternProviderTarget partnerFace(int index, Faces faces) {
        int partner = faces == null ? -1 : inputs.partner(index);
        return partner < 0 ? null : faces.faceOf(partner);
    }

    /**
     * Just before key {@code index} of a target's first copy goes in: what each key of another type takes now on its
     * own face ({@code faces}, SIMULATE). Nothing is read for a copy of one type, or without faces (not a first copy).
     */
    public void crossBefore(int index, Faces faces) {
        if (faces == null || inputs.types() < 2) {
            return;
        }
        if (cross.length < inputs.size()) {
            cross = new long[Math.max(inputs.size(), cross.length * 2)];
        }
        Arrays.fill(cross, -1L);
        for (int key = 0; key < inputs.size(); key++) {
            if (inputs.leader(key) != inputs.leader(index)) {
                cross[key] = roomOf(key, faces);
            }
        }
    }

    /**
     * Key {@code index} of target {@code target}'s first copy went in: a key of another type that now takes less than
     * just before ({@link #crossBefore}) shares the target's space with it (one budget, or slots any key may take), so
     * the target takes one copy at a time for the rest of the push ({@link TankRooms#crossShared}), as AE2's push per
     * copy. A key whose room was unbounded ({@code Long.MAX_VALUE}) is bound by nothing the copy took.
     */
    public void crossAfter(int target, int index, Faces faces) {
        if (faces == null || inputs.types() < 2) {
            return;
        }
        for (int key = 0; key < inputs.size(); key++) {
            if (shrank(key, faces)) {
                rooms.crossShared(target);
                return;
            }
        }
    }

    /** Whether key {@code key}, read before ({@link #crossBefore}) on a bounded room, takes less now. */
    private boolean shrank(int key, Faces faces) {
        long before = cross[key];
        return before >= 0L && before != Long.MAX_VALUE && roomOf(key, faces) < before;
    }

    /** What key {@code key} takes now on its face (SIMULATE); 0 without one. */
    private long roomOf(int key, Faces faces) {
        PatternProviderTarget face = faces.faceOf(key);
        return face == null ? 0L : Math.max(0L, face.insert(inputs.key(key), Long.MAX_VALUE, Actionable.SIMULATE));
    }

    /** Whether a copy into target {@code target} showed tanks of a size not seen for the type of {@code index}. */
    public boolean unseen(int target, int index) {
        return !rooms.overrides(target) && tanks.size(target, inputs.leader(index)) == Sizes.UNKNOWN;
    }

    /**
     * Where each key of a copy ({@link CopyInputs}) goes into one target of a push: the target itself for a provider's bulk
     * push, the face its pattern names for an AdvancedAE batch. {@link CopyTargets#crossBefore} reads each key's room there.
     */
    @FunctionalInterface
    public interface Faces {
        /** The target, or face of it, key {@code key} of the copy goes into; null when it has none. */
        PatternProviderTarget faceOf(int key);
    }

    /**
     * What one push learned of each target's space for a key type whose keys share it ({@link CopyInputs#measured}),
     * by target index and the type's first key: {@link #UNKNOWN} for tanks, or 0 for one shared budget (also while nothing
     * was measured).
     */
    private static final class Sizes {
        /** Tanks (or any space other than one shared budget): one copy at a time. */
        static final long UNKNOWN = -1L;
        private long[] sizes = new long[0];
        private int keys;

        /** A new push of copies of {@code keyCount} keys: nothing measured yet. */
        void reset(int keyCount) {
            keys = keyCount;
            Arrays.fill(sizes, 0L);
        }

        /**
         * Records what one copy showed on {@code target} for the type led by key {@code leader}: {@link #UNKNOWN} wins over
         * a shared budget (0).
         */
        void record(int target, int leader, long size) {
            int at = target * keys + leader;
            if (at >= sizes.length) {
                sizes = Arrays.copyOf(sizes, Math.max(at + 1, sizes.length * 2));
            }
            sizes[at] = Math.min(sizes[at], size);
        }

        /** What was learned on {@code target} for the type led by key {@code leader}: UNKNOWN or 0. */
        long size(int target, int leader) {
            int at = target * keys + leader;
            return at < sizes.length ? sizes[at] : 0L;
        }
    }
}
