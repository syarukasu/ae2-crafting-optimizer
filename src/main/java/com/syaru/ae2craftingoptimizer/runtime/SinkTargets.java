package com.syaru.ae2craftingoptimizer.runtime;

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

    /** Whether {@code kind} may take {@code pattern}: an ME interface only with a single key. */
    public static boolean takes(int kind, FlatPattern pattern) {
        return kind != REJECT && (kind != INTERFACE || pattern.inputCount() == 1);
    }
}
