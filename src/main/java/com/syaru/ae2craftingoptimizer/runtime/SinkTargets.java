package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.helpers.InterfaceLogicHost;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fml.ModList;

/** The whitelist of direct-insertable push targets. Everything else stays on the slow lane. */
public final class SinkTargets {
    public static final int REJECT = 0;
    public static final int MEKANISM = 1;
    public static final int GTCEU = 2;
    public static final int INTERFACE = 3;
    private static final boolean MEKANISM_LOADED = loaded("mekanism");
    private static final boolean GTCEU_LOADED = loaded("gtceu");

    private SinkTargets() {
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
        int mekanism = MEKANISM_LOADED ? MekanismFaces.kind(blockEntity, face) : REJECT;
        return mekanism != REJECT ? mekanism : gtceuKind(blockEntity);
    }

    private static int gtceuKind(BlockEntity blockEntity) {
        return GTCEU_LOADED && GtTargets.isMachine(blockEntity) ? GTCEU : REJECT;
    }

    /** Whether {@code kind} may take {@code pattern}: an ME interface only with a single key. */
    public static boolean takes(int kind, FlatPattern pattern) {
        return kind != REJECT && (kind != INTERFACE || pattern.inputCount() == 1);
    }

    private static boolean loaded(String modId) {
        ModList mods = ModList.get();
        if (mods == null || !mods.isLoaded(modId)) {
            return false;
        }
        try {
            return "mekanism".equals(modId) ? MekanismFaces.watched() : GtTargets.watched();
        } catch (NoClassDefFoundError | NoSuchFieldError incompatible) {
            return false;
        }
    }
}
