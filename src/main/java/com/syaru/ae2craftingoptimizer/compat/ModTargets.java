package com.syaru.ae2craftingoptimizer.compat;

import com.syaru.ae2craftingoptimizer.compat.machines.GtCapabilities;
import com.syaru.ae2craftingoptimizer.compat.mekanism.MekanismFaces;
import com.syaru.ae2craftingoptimizer.runtime.target.SinkTargets;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fml.ModList;

/**
 * The direct-insertable targets of Mekanism and GTCEu ({@link SinkTargets#install}). Neither mod's classes are looked at
 * before the first target is classified, nor ever when the mod is absent.
 */
public final class ModTargets {
    private static final boolean MEKANISM_LOADED = loaded("mekanism");
    private static final boolean GTCEU_LOADED = loaded("gtceu");

    private ModTargets() {
    }

    /**
     * The {@link SinkTargets} kind of {@code blockEntity} entered through {@code face}, or {@link SinkTargets#REJECT}.
     */
    public static int kind(BlockEntity blockEntity, Direction face) {
        int mekanism = MEKANISM_LOADED ? MekanismFaces.kind(blockEntity, face) : SinkTargets.REJECT;
        return mekanism != SinkTargets.REJECT ? mekanism : gtceuKind(blockEntity);
    }

    private static int gtceuKind(BlockEntity blockEntity) {
        return GTCEU_LOADED && GtCapabilities.Machines.isMachine(blockEntity) ? SinkTargets.GTCEU : SinkTargets.REJECT;
    }

    private static boolean loaded(String modId) {
        ModList mods = ModList.get();
        if (mods == null || !mods.isLoaded(modId)) {
            return false;
        }
        try {
            return "mekanism".equals(modId) ? MekanismFaces.watched() : GtCapabilities.Machines.watched();
        } catch (NoClassDefFoundError | NoSuchFieldError incompatible) {
            return false;
        }
    }
}
