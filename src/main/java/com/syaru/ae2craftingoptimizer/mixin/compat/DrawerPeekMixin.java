package com.syaru.ae2craftingoptimizer.mixin.compat;

import appeng.api.stacks.AEItemKey;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;
import com.syaru.ae2craftingoptimizer.compat.DrawerLookup;
import com.syaru.ae2craftingoptimizer.compat.DrawerPeek;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "com.jaquadro.minecraft.storagedrawers.capabilities.DrawerItemHandler", remap = false)
public abstract class DrawerPeekMixin implements DrawerPeek {
    @Shadow
    @Final
    private IDrawerGroup group;

    @Shadow
    protected abstract boolean isSuspended();

    @Override
    public boolean aco$excludes(int slot, AEItemKey wanted) {
        if (!DrawerLookup.platform(this)) {
            return false;
        }
        return aco$unavailable() || DrawerLookup.excludes(group, slot, wanted);
    }

    private boolean aco$unavailable() {
        return !group.isGroupValid() || isSuspended();
    }
}
