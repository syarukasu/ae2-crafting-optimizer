package com.syaru.ae2craftingoptimizer.compat.gtceu;

import appeng.api.stacks.AEFluidKey;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.trait.ICapabilityTrait;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.misc.IOFluidHandlerList;
import com.gregtechceu.gtceu.api.transfer.fluid.CustomFluidTank;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import java.util.BitSet;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/**
 * The input tanks of a GTCEu machine or hatch ({@code NotifiableFluidTank}). Its fill puts a fluid into one tank alone,
 * while a recipe takes it out of all that hold it ({@code handleRecipeInner}): a craft spread over several tanks runs.
 */
final class GtTanks {
    private final CustomFluidTank[] tanks;

    GtTanks(CustomFluidTank... tanks) {
        this.tanks = tanks.clone();
    }

    /**
     * The tanks a push into face {@code face} of {@code block} reaches, two or more; null for anything else: another
     * mod's block, a face with a cover (its rules are GTCEu's to apply) or that takes no fluid, several fluid inputs, or
     * tanks with a fill of their own.
     */
    static GtTanks of(BlockEntity block, Direction face) {
        MetaMachine machine = block instanceof IMachineBlockEntity gt ? gt.getMetaMachine() : null;
        NotifiableFluidTank input = machine == null ? null : input(machine, face);
        boolean several = input != null && input.getStorages().length > 1;
        return several && open(machine, face) ? new GtTanks(input.getStorages()) : null;
    }

    private static boolean open(MetaMachine machine, Direction face) {
        return machine.getCoverContainer().getCoverAtSide(face) == null
                && machine.getFluidHandlerCap(face, false) instanceof IOFluidHandlerList all && all.getIo().support(IO.IN);
    }

    /** The one fluid input of face {@code face}, or null. */
    private static NotifiableFluidTank input(MetaMachine machine, Direction face) {
        MachineTrait found = null;
        for (MachineTrait trait : machine.getTraits()) {
            if (takesFluid(trait, face)) {
                if (found != null) {
                    return null;
                }
                found = trait;
            }
        }
        return found != null && found.getClass() == NotifiableFluidTank.class ? (NotifiableFluidTank) found : null;
    }

    private static boolean takesFluid(MachineTrait trait, Direction face) {
        return trait instanceof IFluidHandler && trait.hasCapability(face)
                && !(trait instanceof ICapabilityTrait sided && !sided.canCapInput());
    }

    /** Whether no tank that takes {@code key} holds {@code amount} of it, empty as it may be. */
    boolean tooSmall(AEFluidKey key, long amount) {
        FluidStack stack = key.toStack(1);
        int largest = 0;
        for (CustomFluidTank tank : tanks) {
            largest = tank.isFluidValid(stack) ? Math.max(largest, tank.getCapacity()) : largest;
        }
        return largest > 0 && amount > largest;
    }

    /** Whether the tanks have room for every fluid of {@code copy} beside each other, now or once {@code emptied}. */
    boolean hold(CopyInputs copy, boolean emptied) {
        BitSet given = new BitSet(tanks.length);
        for (int i = 0; i < copy.size(); i++) {
            if (copy.key(i) instanceof AEFluidKey key && !holds(key, copy.amount(i), given, emptied)) {
                return false;
            }
        }
        return true;
    }

    /** Room for {@code amount} of {@code key}, in {@link #fill}'s order; the empty tanks it takes are {@code given}. */
    private boolean holds(AEFluidKey key, long amount, BitSet given, boolean emptied) {
        FluidStack stack = key.toStack(1);
        long rest = emptied ? amount : amount - roomBeside(key);
        for (int i = 0; i < tanks.length && rest > 0L; i++) {
            if (!given.get(i) && (emptied || tanks[i].isEmpty()) && tanks[i].isFluidValid(stack)) {
                given.set(i);
                rest -= tanks[i].getCapacity();
            }
        }
        return rest <= 0L;
    }

    /** The room left in the tanks that hold {@code key} already. */
    private long roomBeside(AEFluidKey key) {
        long room = 0L;
        for (CustomFluidTank tank : tanks) {
            room += AEFluidKey.matches(key, tank.getFluid()) ? Math.max(0, tank.getSpace()) : 0;
        }
        return room;
    }

    /** Puts up to {@code amount} of {@code key} into the tanks that hold it, then into empty ones; what went in. */
    long fill(AEFluidKey key, long amount) {
        long beside = fill(key, amount, true);
        return beside + fill(key, amount - beside, false);
    }

    private long fill(AEFluidKey key, long amount, boolean beside) {
        long rest = amount;
        for (int i = 0; i < tanks.length && rest > 0L; i++) {
            if (beside ? AEFluidKey.matches(key, tanks[i].getFluid()) : tanks[i].isEmpty()) {
                FluidStack stack = key.toStack((int) Math.min(rest, Integer.MAX_VALUE));
                rest -= tanks[i].fill(stack, IFluidHandler.FluidAction.EXECUTE);
            }
        }
        return amount - rest;
    }
}
