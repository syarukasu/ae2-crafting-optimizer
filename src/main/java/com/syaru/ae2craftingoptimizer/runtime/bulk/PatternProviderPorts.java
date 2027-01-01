package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.stacks.AEKey;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.extendedae_plus.api.crafting.ScaledProcessingPattern;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.audit.PushHooks;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetPlace;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The bulk port of AE2's {@link PatternProviderLogic} (its mixin delegates here): AE2's push gates, the
 * provider's targets of the tick, and the state AE2 leaves after a push, through the provider's own
 * private helpers ({@link ProviderAccess}).
 */
public final class PatternProviderPorts {
    private static final boolean PATTERN_VETOED = ForeignMixins.patternVetoed(AEProcessingPattern.class);

    private PatternProviderPorts() {
    }

    /**
     * AE2's gates of {@code pushPattern} before its crafting lock (empty send list, active node, the pattern listed), and
     * what a bulk push needs beyond them: a class that keeps AE2's push and AE2's processing pattern, whose external push
     * is plain. The crafting lock and blocking mode are the push's own ({@link #limit}, {@link #blocking}).
     */
    public static boolean ready(Object provider, IPatternDetails details) {
        return provider instanceof PatternProviderLogic logic && provider instanceof ProviderAccess access
                && (plainPattern(details) || scaled(logic, details)) && open(logic, access, details);
    }

    private static boolean open(PatternProviderLogic logic, ProviderAccess access, IPatternDetails details) {
        return batches(logic, access) && idle(access)
                && logic.getAvailablePatterns().contains(Listed.of(details));
    }

    /** Whether a batch stands for the provider's pushes: all of them, or those between its first and last ({@link #edged}). */
    private static boolean batches(PatternProviderLogic logic, ProviderAccess access) {
        return Lanes.standard(logic) || edged(logic) && !logic.isBlocking()
                && !FactoryProviders.own(access.aco$host().getClass());
    }

    /** Whether the first and last copy of a batch go through the provider's own push ({@link PushHooks#EDGED}). */
    public static boolean edged(Object provider) {
        return PlainProviders.edged(provider.getClass());
    }

    /** Whether hooks act on the first and last copy of a batch of {@code details} now ({@link IdleHooks}). */
    public static boolean ends(Object provider, IPatternDetails details) {
        return edged(provider) && (Listed.scaled(details) || !(provider instanceof ProviderAccess access
                && Idle.HOOKS.get(provider.getClass()).now(provider, access.aco$host().getBlockEntity())));
    }

    /** The adapter on {@code side}: of those {@code pushing} now found in this tick, else the one {@code targets} keeps. */
    public static PatternProviderTarget found(Object provider, BulkTargets targets, BulkTargets pushing, Direction side) {
        return pushing == null ? kept(provider, targets, side) : found(pushing, side);
    }

    /** The adapter found on {@code side} in this tick ({@link BulkTargets#found}). */
    public static PatternProviderTarget found(BulkTargets targets, Direction side) {
        return targets.found(side);
    }

    /** AE2's own look-up of the adapter on {@code side}. */
    public static PatternProviderTarget look(Object provider, Direction side) {
        return provider instanceof ProviderAccess access ? access.aco$findAdapter(side) : null;
    }

    /** The adapter kept for {@code side} from an earlier push of a job ({@link BulkTargets#kept}), or null. */
    public static PatternProviderTarget kept(Object provider, BulkTargets targets, Direction side) {
        return targets != null && lends(provider) && provider instanceof ProviderAccess access
                ? targets.kept(side, access.aco$host().getBlockEntity().getLevel()) : null;
    }

    /**
     * Whether the provider's own push may use the adapters found in the tick: its host stands in the world, not in an
     * assembly that finds its machines itself, and no hook of a mod ACO has not read is on the look-up.
     */
    public static boolean lends(Object provider) {
        return provider instanceof ProviderAccess access && Lent.LOOKUPS
                && !FactoryProviders.own(access.aco$host().getClass());
    }

    /** Read at the first push, after every mod's mixins were applied. */
    private static final class Lent {
        static final boolean LOOKUPS = PushHooks.of(PatternProviderLogic.class.getName(), Set.of("findAdapter")) != PushHooks.KEPT;

        private Lent() {
        }
    }

    /** Read at a class's first batch, after every mod's mixins were applied. */
    private static final class Idle {
        static final ClassValue<IdleHooks> HOOKS = new ClassValue<>() {
            @Override
            protected IdleHooks computeValue(Class<?> type) {
                return new IdleHooks(type, PlainProviders.REPLACED);
            }
        };

        private Idle() {
        }
    }

    /**
     * The first two of AE2's {@code pushPattern} gates, shared by every lane that pushes for the provider: its send list
     * is empty and its grid node is active (powered, with a channel). AE2's {@code getProviders} keeps a provider that
     * lost its channel, and its push refuses.
     */
    static boolean idle(ProviderAccess access) {
        return !access.aco$sendsPending() && access.aco$mainNode().isActive();
    }

    /**
     * ExtendedAE Plus' several crafts of a processing pattern as one, pushed as AE2 pushes one, in a provider that has the
     * mod's hook on the push, which lets it in: the first copy of a batch goes through it ({@link #edged}).
     */
    private static boolean scaled(PatternProviderLogic logic, IPatternDetails details) {
        return Listed.scaled(details) && edged(logic) && !PATTERN_VETOED;
    }

    private static boolean plainPattern(IPatternDetails details) {
        return details.getClass() == AEProcessingPattern.class && !PATTERN_VETOED
                && details.supportsPushInputsToExternalInventory();
    }

    /** Blocking mode off and no crafting lock: a direct sink, which pushes on one side with no checks of its own. */
    static boolean configPlain(PatternProviderLogic logic) {
        return !logic.isBlocking() && logic.getCraftingLockedReason() == LockCraftingMode.NONE
                && logic.getConfigManager().getSetting(Settings.LOCK_CRAFTING_MODE) == LockCraftingMode.NONE;
    }

    /**
     * The copies one push may take by the provider's crafting lock, as AE2's push per copy: none while
     * {@code getCraftingLockedReason} names a lock, one where the lock mode locks on a push ({@code onPushPatternSuccess}
     * sets {@code LOCK_UNTIL_RESULT} or {@code LOCK_UNTIL_PULSE} after the copy, and the next copy is refused), else any.
     * {@code LOCK_WHILE_HIGH} and {@code LOCK_WHILE_LOW} only gate the push: a push changes no redstone signal.
     */
    public static long limit(Object provider) {
        if (!(provider instanceof PatternProviderLogic logic) || logic.getCraftingLockedReason() != LockCraftingMode.NONE) {
            return 0L;
        }
        LockCraftingMode mode = logic.getConfigManager().getSetting(Settings.LOCK_CRAFTING_MODE);
        return mode == LockCraftingMode.LOCK_UNTIL_RESULT || mode == LockCraftingMode.LOCK_UNTIL_PULSE ? 1L : Long.MAX_VALUE;
    }

    /** Whether the provider is in blocking mode. */
    public static boolean blocking(Object provider) {
        return provider instanceof PatternProviderLogic logic && logic.isBlocking();
    }

    /** AE2's blocking check of a target: whether it holds an input of one of the provider's patterns. */
    public static boolean holds(Object provider, PatternProviderTarget target) {
        return provider instanceof ProviderAccess access && target.containsPatternInput(access.aco$patternInputs());
    }

    /** Whether the tick's targets may take a bulk push: some target, and no machine beside but AE2's assembler. */
    public static boolean pushable(BulkTargets targets) {
        return targets.count() > 0 && !targets.hasForeignMachine();
    }

    /** The same for a craft of {@code details}: one that goes into several tanks of a target takes the provider's own push. */
    public static boolean pushable(BulkTargets targets, IPatternDetails details) {
        return pushable(targets) && !targets.splits(details);
    }

    /** The pattern the provider lists for {@code details}: of several crafts as one (ExtendedAE Plus), one craft. */
    public static IPatternDetails listed(IPatternDetails details) {
        return Listed.of(details);
    }

    /** The provider's targets of server tick {@code tick}, resolved into {@code cache} once in it. */
    public static BulkTargets targets(Object provider, BulkTargets cache, long tick) {
        if (!cache.resolvedAt(tick) && provider instanceof ProviderAccess access && !again(access, cache, tick)) {
            resolve(access, cache, tick);
        }
        return cache;
    }

    private static boolean again(ProviderAccess access, BulkTargets cache, long tick) {
        BlockEntity host = access.aco$host().getBlockEntity();
        return host.getLevel() != null && cache.again(access, host.getLevel(), host.getBlockPos(), tick);
    }

    /**
     * Whether a push of {@code inputs} is sure to take nothing, told from what the machines beside hold, before anything is
     * taken out of the job for it: AE2's push would look at each and go by. Not where the push does more than refuse: another
     * mod's hooks act on it, or it would bring AE2's round robin index back below the targets' number.
     */
    public static boolean full(Object provider, BulkTargets cache, CopyInputs inputs, IPatternDetails details, long tick,
            FullMark mark) {
        if (!(provider instanceof PatternProviderLogic logic && provider instanceof ProviderAccess access)
                || !plainPattern(details) && !scaled(logic, details) || !quiet(logic, access, details)) {
            return false;
        }
        BulkTargets targets = targets(provider, cache, tick);
        if (!targets.full(inputs)) {
            return false;
        }
        cache.mark(mark, tick);
        return true;
    }

    /** {@link #full}, where the last push of the pattern found so and nothing changed since: no input needs to be chosen for it. */
    public static boolean stillFull(Object provider, BulkTargets cache, IPatternDetails details, long tick, FullMark mark) {
        if (!(provider instanceof PatternProviderLogic logic && provider instanceof ProviderAccess access)) {
            return false;
        }
        BlockEntity host = access.aco$host().getBlockEntity();
        return mark.stands(host.getLevel(), tick) && quiet(logic, access, details)
                && cache.seen().standIn(tick, access, host.getLevel(), host.getBlockPos())
                && access.aco$roundRobin() >= 0 && access.aco$roundRobin() < Math.max(1, cache.count());
    }

    private static boolean quiet(PatternProviderLogic logic, ProviderAccess access, IPatternDetails details) {
        return Lanes.standard(logic)
                || edged(logic) && !FactoryProviders.own(access.aco$host().getClass()) && !ends(logic, details);
    }

    /**
     * As AE2's push walks the active sides: a crafting machine beside that accepts plans is asked first and, when it
     * refuses, passed over; any other side is pushed into through its adapter.
     */
    private static void resolve(ProviderAccess access, BulkTargets cache, long tick) {
        cache.begin(tick);
        BlockEntity host = access.aco$host().getBlockEntity();
        Level level = host.getLevel();
        if (level == null) {
            return;
        }
        boolean whole = true;
        int airs = 0;
        for (Direction side : cache.seen().of(access)) {
            if (cache.addKept(side, level)) {
                continue;
            }
            BlockPos pos = host.getBlockPos().relative(side);
            BlockEntity beside = level.getBlockEntity(pos);
            if (beside == null && level.getBlockState(pos).isAir()) {
                airs |= 1 << side.get3DDataValue();
            } else {
                whole &= added(access, cache, side, place(level, pos, side, beside));
            }
        }
        cache.seen().resolved(whole, airs);
    }

    private static TargetPlace place(Level level, BlockPos pos, Direction side, BlockEntity beside) {
        return new TargetPlace(level, pos, side.getOpposite(), beside);
    }

    /** Adds what {@code access} pushes into at {@code place}, on its side {@code side}; whether that stands from tick to tick. */
    private static boolean added(ProviderAccess access, BulkTargets cache, Direction side, TargetPlace place) {
        ICraftingMachine machine = ICraftingMachine.of(place.level(), place.pos(), place.face(), place.block());
        PatternProviderTarget target = machine != null && cache.machine(machine) ? null : access.aco$findAdapter(side);
        if (target == null) {
            return false;
        }
        if (machine != null) {
            cache.add(side, target, place.block(), place.face());
            return false;
        }
        return cache.addFound(side, place, target,
                () -> access instanceof BulkPort port ? port.aco$look(side) : access.aco$findAdapter(side));
    }

    /** AE2's round robin index of the provider. */
    public static int rotation(Object provider) {
        return provider instanceof ProviderAccess access ? access.aco$roundRobin() : 0;
    }

    /** Whether the provider's send list holds items; a provider without one reads as busy. */
    public static boolean busy(Object provider) {
        return !(provider instanceof ProviderAccess access) || access.aco$sendsPending();
    }

    /** Queues a remainder on {@code side}, as AE2's push does. */
    public static void queue(Object provider, AEKey what, long amount, Direction side) {
        if (provider instanceof ProviderAccess access) {
            access.aco$addToSendList(what, amount, side);
        }
    }

    /**
     * What AE2 does after each push into a target, once for the whole batch: {@code onPushPatternSuccess(details)}, the
     * send direction, the send list sent out, the round robin index moved {@code advance} on. With no crafting lock
     * that locks on a push, {@code onPushPatternSuccess} only resets the lock, which a second call leaves as it is; a
     * lock mode that locks on a push lets a push take one copy ({@link #limit}).
     */
    public static void pushed(Object provider, IPatternDetails details, Direction side, int advance) {
        if (provider instanceof ProviderAccess access) {
            access.aco$onPushPatternSuccess(details);
            boolean sends = access.aco$sendsPending();
            access.aco$setSendDirection(sends ? side : null);
            if (sends) {
                access.aco$sendStacksOut();
            }
            access.aco$setRoundRobin(access.aco$roundRobin() + advance);
        }
    }

    /** What AE2 runs after a push, {@code times} times more where a hook counts pushes ({@link PushHooks#counts}). */
    public static void repeated(Object provider, IPatternDetails details, long times) {
        if (provider instanceof ProviderAccess access && Counted.PUSHES) {
            for (long i = 0; i < times; i++) {
                access.aco$onPushPatternSuccess(details);
            }
        }
    }

    /** Read at the first batch, after every mod's mixins were applied. */
    private static final class Counted {
        static final boolean PUSHES = PushHooks.counts(PatternProviderLogic.class.getName());

        private Counted() {
        }
    }

    /** A push that took nothing: AE2's push only reduced the round robin index. */
    public static void rotated(Object provider, int advance) {
        if (provider instanceof ProviderAccess access) {
            access.aco$setRoundRobin(access.aco$roundRobin() + advance);
        }
    }

    /**
     * The pattern a provider lists for a pattern pushed to it: the pattern itself, or, for ExtendedAE Plus' several crafts of
     * a processing pattern as one ({@code ScaledProcessingPattern}), the pattern scaled. No class of the mod is loaded
     * without it.
     */
    private static final class Listed {
        private static final String SCALED = "com.extendedae_plus.api.crafting.ScaledProcessingPattern";

        private Listed() {
        }

        static boolean scaled(IPatternDetails details) {
            return SCALED.equals(details.getClass().getName());
        }

        static IPatternDetails of(IPatternDetails details) {
            return scaled(details) ? Scaled.original(details) : details;
        }

        /** Linked only for such a pattern. */
        private static final class Scaled {
            private Scaled() {
            }

            static IPatternDetails original(IPatternDetails details) {
                return details instanceof ScaledProcessingPattern scaled ? scaled.getOriginal() : details;
            }
        }
    }
}
