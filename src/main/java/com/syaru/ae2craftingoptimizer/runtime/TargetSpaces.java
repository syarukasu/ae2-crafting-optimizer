package com.syaru.ae2craftingoptimizer.runtime;

import appeng.capabilities.Capabilities;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoTargetCapacity;
import java.util.Arrays;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fluids.capability.IFluidHandler;

/**
 * The space of the targets of one provider in one server tick ({@link TargetCells}), looked up as AE2's
 * {@code PatternProviderTargetCache} picks what it inserts into: a declaration of the block entity itself (API v5
 * {@link AcoTargetCapacity}) first, then AE2's own ME storage capability, then the platform's fluid handler. One
 * reusable view per slot, looked up at its first use in the tick, so a lookup allocates nothing and a target no
 * bulk push uses costs no lookup.
 */
public final class TargetSpaces {
    private final TargetCells[] cells;
    private final ForgeTanks[] tanks;
    private final BlockEntity[] blocks;
    private final Direction[] faces;

    public TargetSpaces(int slots) {
        this.cells = new TargetCells[slots];
        this.tanks = new ForgeTanks[slots];
        this.blocks = new BlockEntity[slots];
        this.faces = new Direction[slots];
    }

    /** Forgets every slot's view and block. */
    public void clear() {
        Arrays.fill(cells, null);
        Arrays.fill(blocks, null);
    }

    /** The view of slot {@code slot}, looked up at its first use in the tick; {@link TargetCells#NONE} without one. */
    public TargetCells cells(int slot) {
        if (cells[slot] == null) {
            BlockEntity block = blocks[slot];
            cells[slot] = block == null ? TargetCells.NONE : find(slot, block, faces[slot]);
        }
        return cells[slot];
    }

    /** Slot {@code slot} is face {@code face} of {@code block}, looked up when first used. */
    public void lookUp(int slot, BlockEntity block, Direction face) {
        cells[slot] = null;
        blocks[slot] = block;
        faces[slot] = face;
    }

    /** Keeps {@code view} (a fixture's target) in slot {@code slot}. */
    public void keep(int slot, TargetCells view) {
        cells[slot] = view;
        blocks[slot] = null;
    }

    private TargetCells find(int slot, BlockEntity block, Direction face) {
        if (block instanceof AcoTargetCapacity declared
                && declared.capacityShape(face) == AcoTargetCapacity.Shape.INDEPENDENT_PER_KEY) {
            return TargetCells.DECLARED;
        }
        if (block.getCapability(Capabilities.STORAGE, face).isPresent()) {
            return TargetCells.ME;
        }
        LazyOptional<IFluidHandler> fluids = block.getCapability(ForgeCapabilities.FLUID_HANDLER, face);
        return fluids.isPresent() ? tanks(slot).bind(fluids.orElseThrow(IllegalStateException::new)) : TargetCells.NONE;
    }

    private ForgeTanks tanks(int slot) {
        if (tanks[slot] == null) {
            tanks[slot] = new ForgeTanks();
        }
        return tanks[slot];
    }
}
