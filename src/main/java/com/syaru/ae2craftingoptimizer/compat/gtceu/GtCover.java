package com.syaru.ae2craftingoptimizer.compat.gtceu;

import com.gregtechceu.gtceu.api.cover.CoverBehavior;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.feature.IAutoOutputFluid;
import com.gregtechceu.gtceu.api.machine.feature.IAutoOutputItem;
import com.gregtechceu.gtceu.common.cover.FluidFilterCover;
import com.gregtechceu.gtceu.common.cover.ItemFilterCover;
import com.gregtechceu.gtceu.common.cover.ShutterCover;
import net.minecraft.core.Direction;

/** The cover on one face of a GTCEu machine, or null, its filter, and the modes the face's handlers are made by. */
record GtCover(CoverBehavior cover, Object filter, int mode) {

    static GtCover of(MetaMachine machine, Direction face, CoverBehavior cover) {
        return new GtCover(cover, filter(cover), mode(machine, face) | mode(cover));
    }

    /** Whether the face still has this cover, set as it was. */
    boolean stands(MetaMachine machine, Direction face) {
        CoverBehavior now = machine.getCoverContainer().getCoverAtSide(face);
        return now == cover && filter(now) == filter && (mode(machine, face) | mode(now)) == mode;
    }

    private static Object filter(CoverBehavior cover) {
        if (cover instanceof ItemFilterCover items) {
            return items.getItemFilter();
        }
        return cover instanceof FluidFilterCover fluids ? fluids.getFluidFilter() : null;
    }

    /** Whether the face takes nothing in as an output side. */
    private static int mode(MetaMachine machine, Direction face) {
        int items = machine instanceof IAutoOutputItem output && output.getOutputFacingItems() == face
                && !output.isAllowInputFromOutputSideItems() ? 1 : 0;
        int fluids = machine instanceof IAutoOutputFluid output && output.getOutputFacingFluids() == face
                && !output.isAllowInputFromOutputSideFluids() ? 2 : 0;
        return items | fluids;
    }

    /** What the cover is asked while the handlers are made. */
    private static int mode(CoverBehavior cover) {
        if (cover instanceof ItemFilterCover items) {
            return items.getFilterMode().ordinal() << 6 | items.getAllowFlow().ordinal() << 2;
        }
        if (cover instanceof FluidFilterCover fluids) {
            return fluids.getFilterMode().ordinal() << 6 | fluids.getAllowFlow().ordinal() << 2;
        }
        return cover instanceof ShutterCover shutter && shutter.isWorkingEnabled() ? 4 : 0;
    }
}
