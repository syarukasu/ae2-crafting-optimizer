package com.syaru.ae2craftingoptimizer.access;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;

/** The CPU side of an existing exact physical job. The native CPU owns its link and lifecycle. */
public interface PhysicalCraftingCpuOwner {
    Level aco$getPhysicalLevel();
    IGrid aco$getPhysicalGrid();
    IActionSource aco$getPhysicalSource();
    boolean aco$isPhysicalOwnerDestroyed();
    boolean aco$isPhysicalOwnerActive();
    String aco$getPhysicalOwnerKey();
    Object aco$getPhysicalJob();
    void aco$updatePhysicalOutput(GenericStack output);
    void aco$markPhysicalOwnerDirty();
    void aco$finishPhysicalJob(boolean successful);
}
