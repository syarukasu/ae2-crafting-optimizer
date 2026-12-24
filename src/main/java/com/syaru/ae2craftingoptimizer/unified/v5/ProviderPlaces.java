package com.syaru.ae2craftingoptimizer.unified.v5;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.me.InWorldGridNode;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvProviderProbe;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderProbe;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBlockTarget;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Where the providers of a grid are, and what they push into. AE2's own provider knows its block; any other is found by
 * its grid node, all of the grid's nodes read once, at the first such provider.
 */
final class ProviderPlaces {
    private final IGrid grid;
    private Reference2ObjectOpenHashMap<ICraftingProvider, InWorldGridNode> nodes;

    ProviderPlaces(IGrid grid) {
        this.grid = grid;
    }

    /** Adds {@code provider} with each block it pushes into, or by itself where there is none; nothing if it has no block. */
    void add(ICraftingProvider provider, List<AcoBlockTarget> into) {
        if (provider instanceof ProviderAccess access) {
            BlockEntity host = access.aco$host().getBlockEntity();
            add(host.getLevel(), host.getBlockPos(), access.aco$activeSides(), side -> ProviderProbe.faces(access, side), into);
            return;
        }
        InWorldGridNode node = node(provider);
        if (node == null) {
            return;
        }
        if (provider instanceof AdvDirectionalPort port) {
            add(node.getLevel(), node.getLocation(), port.aco$activeSides(), side -> AdvProviderProbe.faces(port, side), into);
        } else {
            add(node.getLevel(), node.getLocation(), Set.of(), side -> false, into);
        }
    }

    private InWorldGridNode node(ICraftingProvider provider) {
        if (nodes == null) {
            nodes = new Reference2ObjectOpenHashMap<>();
            for (IGridNode node : grid.getNodes()) {
                ICraftingProvider found = node.getService(ICraftingProvider.class);
                if (found != null && node instanceof InWorldGridNode placed) {
                    nodes.put(found, placed);
                }
            }
        }
        return nodes.get(provider);
    }

    private static void add(Level level, BlockPos pos, Set<Direction> sides, Predicate<Direction> faces,
            List<AcoBlockTarget> into) {
        if (level == null) {
            return;
        }
        String dimension = level.dimension().location().toString();
        int before = into.size();
        for (Direction side : sides) {
            if (faces.test(side)) {
                into.add(target(dimension, pos, side, true));
            }
        }
        if (into.size() == before) {
            into.add(target(dimension, pos, sides.size() == 1 ? sides.iterator().next() : null, false));
        }
    }

    private static AcoBlockTarget target(String dimension, BlockPos pos, Direction side, boolean there) {
        BlockPos at = side == null ? pos : pos.relative(side);
        return new AcoBlockTarget(dimension, pos.getX(), pos.getY(), pos.getZ(), side == null ? "" : side.getName(), there,
                at.getX(), at.getY(), at.getZ());
    }
}
