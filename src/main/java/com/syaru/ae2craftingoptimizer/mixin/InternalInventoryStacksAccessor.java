package com.syaru.ae2craftingoptimizer.mixin;

import appeng.util.inv.AppEngInternalInventory;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The slots of AE2's plain inventory and the test of its change events, for a writer that sets cells
 * without firing an event and applies the event's effect itself ({@code MatrixThreadMixin}).
 */
@Mixin(value = AppEngInternalInventory.class, remap = false)
public interface InternalInventoryStacksAccessor {
    @Accessor("stacks")
    NonNullList<ItemStack> aco$stacks();

    /** Whether a change is already being reported: AE2 fires no nested event then. */
    @Accessor("notifyingChanges")
    boolean aco$notifying();

    /** Whether the inventory reports changes to its host at all (server side, or client events on). */
    @Invoker("eventsEnabled")
    boolean aco$events();
}
