package com.syaru.ae2craftingoptimizer.runtime.target;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Where a push target is: the face of the block entity at a place. */
public record TargetPlace(Level level, BlockPos pos, Direction face, BlockEntity block) {
}
