package com.syaru.ae2craftingoptimizer.compat.mekanism;

import java.util.List;
import mekanism.api.chemical.IChemicalTank;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.component.config.slot.ChemicalSlotInfo;
import mekanism.common.tile.component.config.slot.EnergySlotInfo;
import mekanism.common.tile.component.config.slot.FluidSlotInfo;
import mekanism.common.tile.component.config.slot.ISlotInfo;

/**
 * Whether Mekanism's {@code TileComponentEjector.eject(type, info)} would emit nothing ({@code MekEjectorMixin}): it
 * gathers, for each output data type of the configuration, the non-empty tanks (chemical types), fluid tanks or energy
 * containers of that type's slot info, and emits only those; it changes nothing else. So when every such tank or
 * container of every output data type is empty, the call would only allocate its sets and map, and skipping it is
 * exact. Every data type is looked at, a superset of the configuration's own ({@code getSupportedDataTypes}), and the
 * output sides are not consulted: both can only answer "not idle" more often, which leaves the call to Mekanism.
 */
public final class EjectorIdle {
    private static final DataType[] TYPES = DataType.values();

    private EjectorIdle() {
    }

    /** Whether {@code eject(type, info)} would emit nothing this tick. */
    public static boolean idle(TransmissionType type, ConfigInfo info) {
        for (DataType data : TYPES) {
            if (data.canOutput() && !idleSlot(type, info.getSlotInfo(data))) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code slot} holds nothing Mekanism would emit for {@code type} (the same slot kinds it looks at). */
    private static boolean idleSlot(TransmissionType type, ISlotInfo slot) {
        if (type.isChemical() && slot instanceof ChemicalSlotInfo<?, ?, ?> chemical) {
            return emptyTanks(chemical.getTanks());
        }
        if (type == TransmissionType.FLUID && slot instanceof FluidSlotInfo fluid) {
            return emptyFluids(fluid.getTanks());
        }
        return idleEnergy(type, slot);
    }

    private static boolean idleEnergy(TransmissionType type, ISlotInfo slot) {
        return type != TransmissionType.ENERGY || !(slot instanceof EnergySlotInfo energy)
                || emptyContainers(energy.getContainers());
    }

    private static boolean emptyTanks(List<? extends IChemicalTank<?, ?>> tanks) {
        for (int i = 0; i < tanks.size(); i++) {
            if (!tanks.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static boolean emptyFluids(List<IExtendedFluidTank> tanks) {
        for (int i = 0; i < tanks.size(); i++) {
            if (!tanks.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static boolean emptyContainers(List<IEnergyContainer> containers) {
        for (int i = 0; i < containers.size(); i++) {
            if (!containers.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }
}
