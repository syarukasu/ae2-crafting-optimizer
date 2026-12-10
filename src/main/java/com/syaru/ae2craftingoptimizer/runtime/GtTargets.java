package com.syaru.ae2craftingoptimizer.runtime;

import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;

/** GTCEu targets; loaded only when GTCEu is installed. */
final class GtTargets {
    private GtTargets() {
    }

    static boolean isMachine(BlockEntity blockEntity) {
        return blockEntity instanceof MetaMachineBlockEntity;
    }
}
