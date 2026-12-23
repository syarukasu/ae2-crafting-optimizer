package com.syaru.ae2craftingoptimizer.mixin.compat;

import appeng.api.stacks.AEItemKey;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;
import com.syaru.ae2craftingoptimizer.compat.DrawerLookup;
import com.syaru.ae2craftingoptimizer.compat.DrawerPeek;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** {@link DrawerPeekMixin} on Storage Drawers before 12.14, which has no suspended drawers. */
@Pseudo
@Mixin(targets = "com.jaquadro.minecraft.storagedrawers.capabilities.DrawerItemHandler", remap = false)
public abstract class DrawerPeekEarlyMixin implements DrawerPeek {
    @Shadow
    @Final
    private IDrawerGroup group;

    @Override
    public boolean aco$excludes(int slot, AEItemKey wanted) {
        return DrawerLookup.platform(this)
                && (!group.isGroupValid() || DrawerLookup.excludesEarly(group, slot, wanted));
    }
}
