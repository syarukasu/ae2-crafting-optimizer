package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import appeng.util.Platform;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Where the items of a broken CPU go that its network does not take back: as in AE2's own
 * {@code CraftingBlockEntity.breakCluster}, they drop into the world.
 */
@FunctionalInterface
public interface BreakDrops {
    /** Drops {@code amount} of {@code key}. */
    void drop(AEKey key, long amount);

    /**
     * AE2's drop at {@code pos}, exactly as AE2 drops a broken CPU's inventory: {@code AEKey.addDrops}
     * (item stacks, at most about 1000 stacks per key, with AE2's warning beyond; keys that are not items
     * drop nothing) and {@code Platform.spawnDrops}.
     */
    static BreakDrops at(Level level, BlockPos pos) {
        return (key, amount) -> {
            List<ItemStack> stacks = new ArrayList<>();
            key.addDrops(amount, stacks, level, pos);
            Platform.spawnDrops(level, pos, stacks);
        };
    }
}
