package com.syaru.ae2craftingoptimizer.compat;

import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.MachineCoverContainer;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import net.minecraft.world.level.block.entity.BlockEntity;

/** GTCEu targets; loaded only when GTCEu is installed. */
final class GtTargets {
    private GtTargets() {
    }

    static boolean watched() {
        return TargetUpdates.class.isAssignableFrom(MetaMachine.class)
                && TargetUpdates.class.isAssignableFrom(MachineCoverContainer.class);
    }

    static boolean isMachine(BlockEntity blockEntity) {
        return blockEntity instanceof MetaMachineBlockEntity;
    }
}
