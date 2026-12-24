package com.syaru.ae2craftingoptimizer.runtime.target;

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
 * {@link AcoTargetCapacity}) first, then AE2's own ME storage capability, then its tanks: the platform's fluid handler
 * and the handlers of any other kind of tank an optional integration reads ({@link ExtraTanks}, {@link TankGroups}). One
 * reusable view per slot, looked up at its first use in the tick, so a lookup allocates nothing and a target no
 * bulk push uses costs no lookup.
 */
public final class TargetSpaces {
    private final TargetCells[] cells;
    private final ForgeTanks[] tanks;
    private final ExtraTanks[] extras;
    private final TankGroups[] groups;
    private final BlockEntity[] blocks;
    private final Direction[] faces;

    public TargetSpaces(int slots) {
        this.cells = new TargetCells[slots];
        this.tanks = new ForgeTanks[slots];
        this.extras = new ExtraTanks[slots];
        this.groups = new TankGroups[slots];
        this.blocks = new BlockEntity[slots];
        this.faces = new Direction[slots];
    }

    /** Forgets every slot's view and block. */
    public void clear() {
        Arrays.fill(cells, null);
        Arrays.fill(blocks, null);
    }

    /**
     * Whether a block a slot was looked up on was removed since (broken or replaced in this tick): the targets
     * resolved with it are stale, as AE2's push, which looks up its adapters at each call, would not reach it.
     */
    public boolean anyRemoved() {
        for (BlockEntity block : blocks) {
            if (block != null && block.isRemoved()) {
                return true;
            }
        }
        return false;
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
        return tanks(slot, block, face);
    }

    /** The target's tanks: its fluid handler's and those of another kind an integration reads, either, both or none. */
    private TargetCells tanks(int slot, BlockEntity block, Direction face) {
        LazyOptional<IFluidHandler> fluids = block.getCapability(ForgeCapabilities.FLUID_HANDLER, face);
        TargetCells fluid = fluids.isPresent() ? tanks(slot).bind(fluids.orElseThrow(IllegalStateException::new)) : null;
        ExtraTanks other = extras(slot);
        boolean shown = other != null && other.bind(block, face);
        return TankGroups.of(groups(slot), fluid, shown ? other : null);
    }

    /** The slot's view of other tanks, made at its first use; null without an integration ({@link ExtraTanks.Sources}). */
    private ExtraTanks extras(int slot) {
        if (extras[slot] == null) {
            extras[slot] = ExtraTanks.Sources.create();
        }
        return extras[slot];
    }

    private TankGroups groups(int slot) {
        if (groups[slot] == null) {
            groups[slot] = new TankGroups();
        }
        return groups[slot];
    }

    private ForgeTanks tanks(int slot) {
        if (tanks[slot] == null) {
            tanks[slot] = new ForgeTanks();
        }
        return tanks[slot];
    }
}
