package com.syaru.ae2craftingoptimizer.compat.mekanism;

import com.syaru.ae2craftingoptimizer.compat.shape.TargetUpdates;
import com.syaru.ae2craftingoptimizer.runtime.target.SinkTargets;
import java.util.EnumSet;
import java.util.Set;
import mekanism.api.RelativeSide;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.component.TileComponentConfig;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.interfaces.ISideConfiguration;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Mekanism targets; loaded only when Mekanism is installed. */
public final class MekanismFaces {
    private static final Set<DataType> OUTPUT_ONLY = EnumSet.of(DataType.OUTPUT, DataType.OUTPUT_1, DataType.OUTPUT_2);

    private MekanismFaces() {
    }

    public static boolean watched() {
        return TargetUpdates.class.isAssignableFrom(TileComponentConfig.class);
    }

    /**
     * {@link SinkTargets#MEKANISM} for a Mekanism machine whose {@code face} is not configured as an
     * output-only side for any substance; {@link SinkTargets#REJECT} otherwise.
     */
    public static int kind(BlockEntity blockEntity, Direction face) {
        if (!(blockEntity instanceof TileEntityMekanism)) {
            return SinkTargets.REJECT;
        }
        if (!(blockEntity instanceof ISideConfiguration sided)) {
            return SinkTargets.MEKANISM;
        }
        RelativeSide side = RelativeSide.fromDirections(sided.getDirection(), face);
        return outputOnly(sided.getConfig(), side) ? SinkTargets.REJECT : SinkTargets.MEKANISM;
    }

    private static boolean outputOnly(TileComponentConfig config, RelativeSide side) {
        for (TransmissionType type : config.getTransmissions()) {
            if (outputOnly(type, config.getConfig(type), side)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code side} is configured as an output-only side of {@code type} (energy excluded). */
    static boolean outputOnly(TransmissionType type, ConfigInfo info, RelativeSide side) {
        return type != TransmissionType.ENERGY && info != null && OUTPUT_ONLY.contains(info.getDataType(side));
    }
}
