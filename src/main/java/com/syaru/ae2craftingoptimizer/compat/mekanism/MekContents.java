package com.syaru.ae2craftingoptimizer.compat.mekanism;

import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import java.util.List;
import java.util.Set;
import mekanism.api.chemical.BasicChemicalTank;
import mekanism.common.capabilities.fluid.BasicFluidTank;
import mekanism.common.inventory.slot.BasicInventorySlot;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;

/** The changes of what a face of a Mekanism machine shows, noted by its slots and tanks themselves ({@link Changes.Teller}). */
final class MekContents {
    private static final Set<Class<?>> OWNERS = Set.of(BasicInventorySlot.class, BasicFluidTank.class, BasicChemicalTank.class);
    /** One chemical of a merged tank, which tells for the tank it stands for. */
    private static final String MERGED = "mekanism.api.chemical.merged.ChemicalTankWrapper";
    private static final ClassValue<Boolean> TELLS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Class<?> owner = type.getMethod("onContentsChanged").getDeclaringClass();
                return Changes.Teller.class.isAssignableFrom(type) && (OWNERS.contains(owner) || MERGED.equals(owner.getName()));
            } catch (NoSuchMethodException none) {
                return false;
            }
        }
    };

    private MekContents() {
    }

    /** Where the changes of all slots and tanks of {@code face} are noted from now on; null where one of them tells of none. */
    static Changes of(TileEntityMekanism tile, Direction face) {
        if (!(tile instanceof Changes.Teller machine)) {
            return null;
        }
        Changes changes = machine.aco$changes() == null ? new Changes() : machine.aco$changes();
        machine.aco$tells(changes);
        boolean all = true;
        for (List<?> shown : List.of(tile.getInventorySlots(face), tile.getFluidTanks(face), tile.getGasTanks(face),
                tile.getInfusionTanks(face), tile.getPigmentTanks(face), tile.getSlurryTanks(face))) {
            for (Object container : shown) {
                all &= tell(container, changes);
            }
        }
        return all ? changes : null;
    }

    private static boolean tell(Object container, Changes changes) {
        if (!TELLS.get(container.getClass()) || !(container instanceof Changes.Teller teller)) {
            return false;
        }
        teller.aco$tells(changes);
        return teller.aco$changes() == changes;
    }
}
