package com.syaru.ae2craftingoptimizer.unified.returns;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.me.cluster.IAEMultiBlock;
import appeng.me.helpers.IGridConnectedBlockEntity;
import com.syaru.ae2craftingoptimizer.unified.exec.JobPlace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The grid at a block: a crafting CPU or quantum computer block gives its cluster's grid (the core's
 * actionable node, which AE2 and Advanced AE use themselves), any other AE2 block entity its main node's
 * grid, else the node on any side of the block's node host.
 */
public final class GridLookup {
    private GridLookup() {
    }

    public static IGrid at(Level level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        IGrid grid = entity instanceof IAEMultiBlock<?> block && block.getCluster() instanceof JobPlace place
                ? place.aco$grid() : null;
        if (grid == null && entity instanceof IGridConnectedBlockEntity connected) {
            grid = connected.getMainNode().getGrid();
        }
        return grid != null ? grid : nodeGrid(level, pos);
    }

    private static IGrid nodeGrid(Level level, BlockPos pos) {
        IInWorldGridNodeHost host = GridHelper.getNodeHost(level, pos);
        if (host == null) {
            return null;
        }
        IGridNode node = host.getGridNode(null);
        for (Direction side : Direction.values()) {
            if (node == null) {
                node = host.getGridNode(side);
            }
        }
        return node == null ? null : node.getGrid();
    }
}
