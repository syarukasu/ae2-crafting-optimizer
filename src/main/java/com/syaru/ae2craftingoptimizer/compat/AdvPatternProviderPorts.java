package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.BulkTargets;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.PatternProviderPorts;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

/**
 * The bulk port of AdvancedAE's {@code AdvPatternProviderLogic} (its mixin delegates here), for a provider
 * with exactly one target. Its {@code pushPattern} pushes AE2's processing pattern as AE2 15.4's does,
 * except after a push: it clears its direction map, and its round robin goes {@code %= targets} then
 * {@code ++}, so with one target it is 1 after any copy. A bulk push into its one target then leaves it
 * exactly as that many calls of its own push would. With more targets (whose order its round robin decides
 * differently from AE2's), a crafting machine beside it, its directional patterns, a send list, an inactive
 * node, blocking, a crafting lock, or a foreign mixin, it keeps its own push.
 */
public final class AdvPatternProviderPorts {
    private static final String LOGIC = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
    /** The members its push runs through: a subclass declaring any of them pushes its own way. */
    private static final Set<String> PUSH = Set.of("pushPattern", "pushInputsDirectionally", "getActiveSides",
            "findAdapter", "adapterAcceptsAll", "adapterAcceptsItem", "addToSendList", "sendStacksOut", "isBusy",
            "isBlocking", "getCraftingLockedReason", "resetCraftingLock", "onPushPatternSuccess",
            "rearrangeRoundRobin");
    private static final ClassValue<Boolean> KEEPS_PUSH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return keepsPush(type);
        }
    };

    private AdvPatternProviderPorts() {
    }

    /**
     * Whether a bulk push of {@code details} may start as far as the provider and the pattern go (see the
     * class comment); its targets are asked only after this ({@link #single}), so a provider that keeps its
     * own push resolves none.
     */
    public static boolean ready(Object provider, IPatternDetails details) {
        return KEEPS_PUSH.get(provider.getClass()) && admits(provider, details);
    }

    /** {@link #ready} for a provider whose class keeps AdvancedAE's push (fixtures stand in for it). */
    static boolean admits(Object provider, IPatternDetails details) {
        return provider instanceof AdvProviderAccess access && PatternProviderPorts.plainPattern(details)
                && open(provider, access, details);
    }

    /** {@code type} is AdvancedAE's provider, or a subclass declaring none of its push members. */
    static boolean keepsPush(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (LOGIC.equals(c.getName())) {
                return true;
            }
            if (declaresPush(c)) {
                return false;
            }
        }
        return false;
    }

    private static boolean declaresPush(Class<?> type) {
        try {
            for (var method : type.getDeclaredMethods()) {
                if (PUSH.contains(method.getName())) {
                    return true;
                }
            }
            return false;
        } catch (LinkageError | SecurityException unreadable) {
            return true;
        }
    }

    /** Its push gates: an empty send list, an active node, the pattern listed, no lock, no foreign mixin. */
    private static boolean open(Object provider, AdvProviderAccess access, IPatternDetails details) {
        return !ForeignMixins.providerVetoed(provider.getClass()) && !access.aco$advBusy()
                && access.aco$advMainNode().isActive() && configPlain(access)
                && access.aco$advPatterns().contains(details);
    }

    static boolean configPlain(AdvProviderAccess access) {
        return !access.aco$advBlocking() && access.aco$advLockReason() == LockCraftingMode.NONE
                && access.aco$advConfig().getSetting(Settings.LOCK_CRAFTING_MODE) == LockCraftingMode.NONE;
    }

    /** One target and no crafting machine beside: its round robin then picks the same target every copy. */
    public static boolean single(BulkTargets targets) {
        return targets.count() == 1 && !targets.hasMachine();
    }

    /** Its targets of server tick {@code tick}, as its push walks its active sides, resolved once in it. */
    public static BulkTargets targets(Object provider, BulkTargets cache, long tick) {
        if (!cache.resolvedAt(tick) && provider instanceof AdvProviderAccess access) {
            cache.begin(tick);
            for (Direction side : access.aco$advActiveSides()) {
                resolve(access, cache, side);
            }
        }
        return cache;
    }

    private static void resolve(AdvProviderAccess access, BulkTargets cache, Direction side) {
        if (access.aco$advMachineAt(side)) {
            cache.markMachine();
        }
        PatternProviderTarget target = access.aco$advFindAdapter(side);
        if (target != null) {
            cache.add(side, target);
        }
    }

    /** Whether a crafting machine faces {@code side} of {@code host}; without a level it counts as one. */
    static boolean machineAt(AdvPatternProviderLogicHost host, Direction side) {
        BlockEntity entity = host == null ? null : host.getBlockEntity();
        Level level = entity == null ? null : entity.getLevel();
        if (level == null) {
            return true;
        }
        BlockPos pos = entity.getBlockPos().relative(side);
        return ICraftingMachine.of(level, pos, side.getOpposite(), level.getBlockEntity(pos)) != null;
    }

    public static int rotation(Object provider) {
        return provider instanceof AdvProviderAccess access ? access.aco$advRoundRobin() : 0;
    }

    /** Whether its send list holds items; a provider without one reads as busy. */
    public static boolean busy(Object provider) {
        return !(provider instanceof AdvProviderAccess access) || access.aco$advBusy();
    }

    /**
     * Queues a remainder on {@code side}. Its push appends the remainder and only then sets the side and
     * clears its direction map; both are set first here, so a target that throws later never leaves a send
     * list without a side.
     */
    public static void queue(Object provider, AEKey what, long amount, Direction side) {
        if (provider instanceof AdvProviderAccess access) {
            access.aco$advSetSendDirection(side);
            access.aco$advSetDirectionMap(null);
            access.aco$advAppendToSendList(what, amount);
        }
    }

    /**
     * What its push does after each of {@code copies} copies into the target on {@code side}: crafting lock
     * reset (its lock mode is none), send side set, direction map cleared, send list sent out, round robin
     * {@code %= 1} then {@code ++}.
     */
    public static void pushed(Object provider, Direction side, long copies) {
        if (provider instanceof AdvProviderAccess access && copies > 0L) {
            access.aco$advResetCraftingLock();
            access.aco$advSetSendDirection(side);
            access.aco$advSetDirectionMap(null);
            access.aco$advSendStacksOut();
            access.aco$advSetRoundRobin(afterCopies(access.aco$advRoundRobin(), copies));
        }
    }

    /**
     * A call of its push refused at its one target: its round robin went {@code %= 1} before the target
     * refused, which is 0 for every int.
     */
    public static void refused(Object provider) {
        if (provider instanceof AdvProviderAccess access) {
            access.aco$advSetRoundRobin(0);
        }
    }

    /** Its round robin after {@code copies} copies into its one target: each copy takes it {@code % 1}, then adds one. */
    static int afterCopies(int index, long copies) {
        return copies > 0L ? 1 : index;
    }
}
