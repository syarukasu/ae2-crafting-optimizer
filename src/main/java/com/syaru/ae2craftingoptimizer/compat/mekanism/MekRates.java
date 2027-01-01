package com.syaru.ae2craftingoptimizer.compat.mekanism;

import java.util.List;
import java.util.Set;
import mekanism.api.chemical.BasicChemicalTank;
import mekanism.common.capabilities.fluid.BasicFluidTank;
import mekanism.common.tile.base.TileEntityMekanism;

/**
 * Whether a tank of a machine limits what one insert takes: several inserts then get more in than one of as much, so the
 * machine is filled as any unknown one is. Mekanism's own tank blocks, and those made after them, limit only what goes in
 * from an item in the block, never what comes through a face.
 */
final class MekRates {
    private static final String RATE = "getRate";
    private static final Set<String> INSIDE = Set.of("mekanism.common.capabilities.fluid.FluidTankFluidTank",
            "mekanism.common.capabilities.chemical.ChemicalTankChemicalTank",
            "com.jerry.mekanism_extras.common.capabilities.fluid.ExtraFluidTankFluidTank",
            "com.jerry.mekanism_extras.common.capabilities.chemical.ExtraChemicalTankChemicalTank",
            "com.jerry.meklm.common.capabilities.chemical.LargeChemicalTankChemicalTank");
    private static final ClassValue<Boolean> LIMITED = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            Class<?> parent = type.getSuperclass();
            boolean own = type == BasicFluidTank.class || type == BasicChemicalTank.class || parent == null;
            return !own && (!INSIDE.contains(type.getName()) && declaresRate(type) || LIMITED.get(parent));
        }
    };

    private MekRates() {
    }

    static boolean limited(TileEntityMekanism tile) {
        return limited(tile.getFluidTanks(null)) || limited(tile.getGasTanks(null)) || limited(tile.getInfusionTanks(null))
                || limited(tile.getPigmentTanks(null)) || limited(tile.getSlurryTanks(null));
    }

    private static boolean limited(List<?> tanks) {
        for (Object tank : tanks) {
            if (LIMITED.get(tank.getClass())) {
                return true;
            }
        }
        return false;
    }

    private static boolean declaresRate(Class<?> type) {
        try {
            for (var method : type.getDeclaredMethods()) {
                if (method.getName().equals(RATE)) {
                    return true;
                }
            }
            return false;
        } catch (LinkageError unknown) {
            return true;
        }
    }
}
