package com.syaru.ae2craftingoptimizer.compat;

import com.syaru.ae2craftingoptimizer.compat.machines.GtCapabilities;
import com.syaru.ae2craftingoptimizer.compat.gtceu.GtFaceState;
import com.syaru.ae2craftingoptimizer.compat.mekanism.MekFaceState;
import com.syaru.ae2craftingoptimizer.compat.mekanism.MekanismFaces;
import com.syaru.ae2craftingoptimizer.runtime.target.SideState;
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

    /** What {@code face} of a machine of Mekanism's or GTCEu's, or of a mod built on them, shows now; null for any other. */
    public static SideState state(BlockEntity blockEntity, Direction face) {
        SideState mekanism = MEKANISM_LOADED ? MekFaceState.of(blockEntity, face) : null;
        return mekanism == null && GTCEU_LOADED ? GtFaceState.of(blockEntity, face) : mekanism;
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
