package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.inventories.InternalInventory;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.util.inv.AppEngInternalInventory;
import com.syaru.ae2craftingoptimizer.compat.MatrixViews;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Pre-cache matrix: what a crafting thread's {@code acceptJob} leaves, for a batch push. That method sets
 * the plan, its push side and {@code forcePlan}, then fills the grid through {@code setItemDirect}, whose
 * change event reaches {@code recalculatePlan}: with {@code forcePlan} set and a plan held, it only sets
 * {@code reboot}. Here the cells go straight into the slots and {@code reboot} is set as that event would
 * (events enabled, none in progress). {@code aco$counted} is its crafter's {@code usedThread} test for this thread,
 * through the same two calls. No behaviour change to the thread's own methods.
 */
@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.me.CraftingThread", remap = false)
public abstract class MatrixThreadMixin implements MatrixViews.Worker {
    @Shadow
    private ItemStack myPattern;
    @Shadow
    @Final
    private AppEngInternalInventory gridInv;
    @Shadow
    private IMolecularAssemblerSupportedPattern myPlan;
    @Shadow
    private boolean forcePlan;
    @Shadow
    private Direction pushDirection;
    @Shadow
    private boolean reboot;

    @Shadow
    public abstract void updateSleepiness();

    @Shadow
    public abstract IMolecularAssemblerSupportedPattern getCurrentPattern();

    @Shadow
    public abstract InternalInventory getInternalInventory();

    @Override
    public boolean aco$free() {
        return myPattern.isEmpty() && gridInv.isEmpty();
    }

    @Override
    public boolean aco$counted() {
        return getCurrentPattern() != null || !getInternalInventory().isEmpty();
    }

    @Override
    public void aco$load(AECraftingPattern plan, CraftingSlots grid) {
        forcePlan = true;
        myPlan = plan;
        pushDirection = Direction.DOWN;
        InternalInventoryStacksAccessor slots = (InternalInventoryStacksAccessor) gridInv;
        grid.place(slots.aco$stacks());
        if (slots.aco$events() && !slots.aco$notifying()) {
            reboot = true;
        }
    }

    @Override
    public void aco$wake() {
        updateSleepiness();
    }
}
