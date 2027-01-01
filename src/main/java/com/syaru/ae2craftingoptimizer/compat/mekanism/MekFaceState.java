package com.syaru.ae2craftingoptimizer.compat.mekanism;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import com.syaru.ae2craftingoptimizer.runtime.target.ItemSlots;
import com.syaru.ae2craftingoptimizer.runtime.target.SideState;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.tile.base.CapabilityTileEntity;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.interfaces.ISideConfiguration;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;

/**
 * A face of a Mekanism machine, any add-on's included. The handlers of one with a side configuration change with that
 * alone, which {@code TargetStamp} watches. Any other (a port, a reactor's controller) shows them itself: Mekanism hands out
 * the same optional until it takes it back, so the same optionals are the same handlers.
 */
public final class MekFaceState {
    private static final Capability<?>[] SHOWN = {ForgeCapabilities.ITEM_HANDLER, ForgeCapabilities.FLUID_HANDLER,
        ForgeCapabilities.ENERGY, Capabilities.GAS_HANDLER, Capabilities.INFUSION_HANDLER, Capabilities.PIGMENT_HANDLER,
        Capabilities.SLURRY_HANDLER};
    /** Whether a machine's class leaves it to Mekanism which capabilities its faces show. */
    private static final ClassValue<Boolean> OWN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return ISideConfiguration.class.isAssignableFrom(type) && mekanisms(type);
        }
    };

    private MekFaceState() {
    }

    public static SideState of(BlockEntity block, Direction face) {
        if (!(block instanceof TileEntityMekanism tile) || MekRates.limited(tile)) {
            return null;
        }
        ItemSlots slots = MekItemSlots.of(tile, face);
        return OWN.get(tile.getClass()) ? new Configured(tile, face, slots, MekContents.of(tile, face)) : new Shown(tile, face, shown(tile, face), slots);
    }

    private static boolean mekanisms(Class<?> type) {
        for (var method : type.getMethods()) {
            if (method.getReturnType() == LazyOptional.class && method.getParameterCount() == 2
                    && method.getParameterTypes()[1] == Direction.class && !method.getDeclaringClass().isInterface()
                    && method.getDeclaringClass() != CapabilityTileEntity.class) {
                return false;
            }
        }
        return true;
    }

    private static LazyOptional<?>[] shown(TileEntityMekanism tile, Direction face) {
        LazyOptional<?>[] shown = new LazyOptional<?>[SHOWN.length];
        for (int i = 0; i < shown.length; i++) {
            shown[i] = tile.getCapability(SHOWN[i], face);
        }
        return shown;
    }

    private record Configured(TileEntityMekanism tile, Direction face, ItemSlots slots, Changes changes) implements SideState {
        @Override
        public boolean same() {
            return true;
        }

        @Override
        public long room(AEKey what) {
            return what instanceof AEItemKey ? SideState.super.room(what) : MekTanks.room(tile, face, what);
        }

        @Override
        public boolean seated(AEKey what) {
            return MekTanks.seated(tile, face, what);
        }

        @Override
        public boolean typesApart() {
            return true;
        }
    }

    private record Shown(TileEntityMekanism tile, Direction face, LazyOptional<?>[] before, ItemSlots slots)
            implements SideState {
        @Override
        public boolean same() {
            for (int i = 0; i < before.length; i++) {
                if (tile.getCapability(SHOWN[i], face) != before[i]) {
                    return false;
                }
            }
            return true;
        }

        /** A tank may be one for fluids and chemicals alike. */
        @Override
        public boolean typesApart() {
            return false;
        }
    }
}
