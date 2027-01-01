package com.syaru.ae2craftingoptimizer.compat.mekanism;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import java.util.List;
import java.util.Set;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.api.chemical.BasicChemicalTank;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalTank;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.common.capabilities.fluid.BasicFluidTank;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;
import net.minecraftforge.fml.ModList;

/**
 * The room in the tanks a face of a Mekanism machine shows, told from what is in them. A tank takes no more than it has
 * room for, and nothing beside another fluid or chemical; whether it takes anything at all is asked as always. Tanks of a
 * class that takes in its own way tell nothing.
 */
final class MekTanks {
    private static final String MERGED = "mekanism.api.chemical.merged.ChemicalTankWrapper";
    private static final Set<String> TAKES = Set.of("insert", "getNeeded", "isEmpty");
    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return !Foreign.TANK && (declaredBy(type, BasicFluidTank.class) || declaredBy(type, BasicChemicalTank.class)
                    || merged(type));
        }
    };

    private MekTanks() {
    }

    /** What the tanks of {@code face} have room for of {@code what}, no item; {@link Long#MAX_VALUE} where that is not known. */
    static long room(TileEntityMekanism tile, Direction face, AEKey what) {
        if (what instanceof AEFluidKey fluid) {
            return fluids(tile.getFluidTanks(face), fluid);
        }
        return Chemicals.LOADED ? Chemicals.room(tile, face, what) : Long.MAX_VALUE;
    }

    /** Whether {@code what} is in a tank of {@code face} and none of its kind of tanks there is empty. */
    static boolean seated(TileEntityMekanism tile, Direction face, AEKey what) {
        if (!(what instanceof AEFluidKey fluid)) {
            return Chemicals.LOADED && Chemicals.seated(tile, face, what);
        }
        boolean held = false;
        for (IExtendedFluidTank tank : tile.getFluidTanks(face)) {
            if (tank.isEmpty()) {
                return false;
            }
            held |= fluid.matches(tank.getFluid());
        }
        return held;
    }

    private static long fluids(List<IExtendedFluidTank> tanks, AEFluidKey what) {
        long room = 0L;
        for (int i = 0; i < tanks.size(); i++) {
            IExtendedFluidTank tank = tanks.get(i);
            if (!PLAIN.get(tank.getClass())) {
                return Long.MAX_VALUE;
            }
            if (tank.isEmpty() || what.matches(tank.getFluid())) {
                room += Math.max(0, tank.getNeeded());
            }
        }
        return room;
    }

    /** One chemical of Mekanism's merged tank: its tank's own answers, where the other chemicals leave it free. */
    private static boolean merged(Class<?> type) {
        Class<?> parent = type.getSuperclass();
        return parent != null && MERGED.equals(parent.getName());
    }

    private static boolean declaredBy(Class<?> type, Class<?> owner) {
        if (!owner.isAssignableFrom(type)) {
            return false;
        }
        for (var method : type.getMethods()) {
            Class<?> by = method.getDeclaringClass();
            if (TAKES.contains(method.getName()) && !method.isBridge() && by != owner && !by.isInterface()) {
                return false;
            }
        }
        return true;
    }

    /** Linked only with Applied Mekanistics, whose keys name the chemicals. */
    private static final class Chemicals {
        static final boolean LOADED = ModList.get() != null && ModList.get().isLoaded("appmek");

        private Chemicals() {
        }

        static long room(TileEntityMekanism tile, Direction face, AEKey what) {
            if (!(what instanceof MekanismKey key)) {
                return Long.MAX_VALUE;
            }
            return switch (key.getForm()) {
                case MekanismKey.GAS -> room(tile.getGasTanks(face), key.getStack());
                case MekanismKey.INFUSION -> room(tile.getInfusionTanks(face), key.getStack());
                case MekanismKey.PIGMENT -> room(tile.getPigmentTanks(face), key.getStack());
                case MekanismKey.SLURRY -> room(tile.getSlurryTanks(face), key.getStack());
                default -> Long.MAX_VALUE;
            };
        }

        static boolean seated(TileEntityMekanism tile, Direction face, AEKey what) {
            if (!(what instanceof MekanismKey key)) {
                return false;
            }
            return switch (key.getForm()) {
                case MekanismKey.GAS -> seated(tile.getGasTanks(face), key.getStack());
                case MekanismKey.INFUSION -> seated(tile.getInfusionTanks(face), key.getStack());
                case MekanismKey.PIGMENT -> seated(tile.getPigmentTanks(face), key.getStack());
                case MekanismKey.SLURRY -> seated(tile.getSlurryTanks(face), key.getStack());
                default -> false;
            };
        }

        private static boolean seated(List<? extends IChemicalTank<?, ?>> tanks, ChemicalStack<?> what) {
            boolean held = false;
            for (IChemicalTank<?, ?> tank : tanks) {
                if (tank.isEmpty()) {
                    return false;
                }
                held |= tank.getType() == what.getType();
            }
            return held;
        }

        private static long room(List<? extends IChemicalTank<?, ?>> tanks, ChemicalStack<?> what) {
            long room = 0L;
            for (int i = 0; i < tanks.size(); i++) {
                IChemicalTank<?, ?> tank = tanks.get(i);
                if (!PLAIN.get(tank.getClass())) {
                    return Long.MAX_VALUE;
                }
                if (tank.isEmpty() || tank.getType() == what.getType()) {
                    long free = Math.max(0L, tank.getNeeded());
                    room = room > Long.MAX_VALUE - free ? Long.MAX_VALUE : room + free;
                }
            }
            return room;
        }
    }

    /** Hooks of mods nobody read on the way into a tank, by which one may take more; read once, after every mod's mixins were applied. */
    private static final class Foreign {
        static final boolean TANK = ForeignMixins.tanksVetoed(BasicFluidTank.class.getName())
                || ForeignMixins.tanksVetoed(BasicChemicalTank.class.getName());

        private Foreign() {
        }
    }
}
