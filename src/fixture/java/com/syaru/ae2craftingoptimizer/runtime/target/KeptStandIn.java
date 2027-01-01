package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.function.Supplier;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/** A kept target of a stand-in machine: its types of keys apart, its item slots {@code slots}, its tank {@code tank}. */
public final class KeptStandIn {
    private KeptStandIn() {
    }

    public static KeptTargets.Kept of(PatternProviderTarget adapter, ItemSlots slots, IFluidHandler tank,
            Supplier<PatternProviderTarget> look) {
        Changes changes = new Changes();
        SideState state = new SideState() {
            @Override
            public Changes changes() {
                return changes;
            }

            @Override
            public boolean same() {
                return true;
            }

            @Override
            public boolean typesApart() {
                return true;
            }

            @Override
            public ItemSlots slots() {
                return slots;
            }

            @Override
            public long room(AEKey what) {
                if (!(what instanceof AEFluidKey fluid)) {
                    return SideState.super.room(what);
                }
                long room = 0L;
                for (int i = 0; i < tank.getTanks(); i++) {
                    FluidStack held = tank.getFluidInTank(i);
                    room += held.isEmpty() || fluid.matches(held) ? tank.getTankCapacity(i) - held.getAmount() : 0;
                }
                return room;
            }

            @Override
            public boolean seated(AEKey what) {
                boolean own = false;
                for (int i = 0; i < tank.getTanks(); i++) {
                    FluidStack held = tank.getFluidInTank(i);
                    if (held.isEmpty()) {
                        return false;
                    }
                    own |= what instanceof AEFluidKey fluid && fluid.matches(held);
                }
                return own;
            }
        };
        return new KeptTargets.Kept(null, state, KeptTarget.of(adapter, state, look), null);
    }
}
