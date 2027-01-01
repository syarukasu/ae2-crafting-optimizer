package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.helpers.InterfaceLogicHost;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** The whitelist of direct-insertable push targets. Everything else stays on the slow lane. */
public final class SinkTargets {
    public static final int REJECT = 0;
    public static final int MEKANISM = 1;
    public static final int GTCEU = 2;
    public static final int INTERFACE = 3;
    private static volatile ModKinds modKinds = (blockEntity, face) -> REJECT;
    private static volatile SideState.Reader sideStates = (blockEntity, face) -> null;

    private SinkTargets() {
    }

    /** The kinds of the machines of other mods, which the core never names. */
    @FunctionalInterface
    public interface ModKinds {
        /** The kind of {@code blockEntity} entered through {@code face}, or {@link #REJECT}. */
        int kind(BlockEntity blockEntity, Direction face);
    }

    /** Installs the kinds of other mods' machines, at mod construction; until then they are all rejected. */
    public static void install(ModKinds kinds) {
        modKinds = kinds;
    }

    /** Installs the reader of their faces, with {@link #install(ModKinds)}. */
    public static void install(SideState.Reader states) {
        sideStates = states;
    }

    /** Classifies the block entity at {@code packed}, entered through its {@code face}. */
    public static int classify(Level level, long packed, Direction face) {
        BlockPos pos = BlockPos.of(packed);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity == null || ICraftingMachine.of(level, pos, face, blockEntity) != null) {
            return REJECT;
        }
        if (blockEntity instanceof InterfaceLogicHost) {
            return INTERFACE;
        }
        return modKinds.kind(blockEntity, face);
    }

    /** What {@code face} of {@code block} shows now, to be compared later; null for a block of no mod known. */
    static SideState state(BlockEntity block, Direction face) {
        return sideStates.of(block, face);
    }

    /** Whether {@code kind} may take {@code pattern}: an ME interface only with a single key. */
    public static boolean takes(int kind, FlatPattern pattern) {
        return kind != REJECT && (kind != INTERFACE || pattern.inputCount() == 1);
    }

    /**
     * The classification of the block a pattern provider pushes into, cached per provider while its target
     * is unchanged ({@link TargetStamp}). Only the cheap verdict is cached; the AE2 adapter is fetched again
     * for every replay so that a rebuilt network or capability is never written stale.
     */
    public static final class Verdict {
        private Direction direction;
        private TargetStamp stamp;
        private int kind = SinkTargets.REJECT;

        /** The {@link SinkTargets} kind of the block next to {@code providerPos} on {@code side}. */
        public int kind(Level level, BlockPos providerPos, Direction side) {
            if (side == direction && stamp != null && stamp.unchanged(level)) {
                return kind;
            }
            direction = side;
            stamp = TargetStamp.take(level, providerPos.relative(side));
            kind = stamp == null ? SinkTargets.REJECT
                    : SinkTargets.classify(level, stamp.pos().asLong(), side.getOpposite());
            return kind;
        }
    }

    /** Per pattern provider cache of the classified push target. */
    public interface VerdictHolder {
        Verdict aco$verdict();
    }
}
