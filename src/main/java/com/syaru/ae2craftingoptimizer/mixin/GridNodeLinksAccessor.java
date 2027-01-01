package com.syaru.ae2craftingoptimizer.mixin;

import appeng.me.GridConnection;
import appeng.me.GridNode;
import com.syaru.ae2craftingoptimizer.api.NodeLinks;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The node's own list of connections, to see whether any came or went. */
@Mixin(value = GridNode.class, remap = false)
public interface GridNodeLinksAccessor extends NodeLinks {
    @Override
    @Accessor("connections")
    List<GridConnection> aco$links();
}
