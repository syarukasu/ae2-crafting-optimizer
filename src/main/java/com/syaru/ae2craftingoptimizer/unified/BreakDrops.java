package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.util.Platform;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Where a broken CPU's items go that its network did not take: dropped into the world as AE2's
 * {@code CraftingBlockEntity.breakCluster} drops its own inventory ({@code AEKey.addDrops}, then
 * {@code Platform.spawnDrops}). What a key cannot drop is reported back: AE2 drops at most about a
 * thousand stacks of an item ("Tried dropping an excessive amount of items, ignoring") and no fluid
 * or other non-item key at all.
 */
@FunctionalInterface
public interface BreakDrops {
    /** Drops up to {@code amount} of {@code key}; returns how much of it was dropped (0 to {@code amount}). */
    long drop(AEKey key, long amount);

    /** Drops at {@code pos} in {@code level} as AE2 does. */
    static BreakDrops at(Level level, BlockPos pos) {
        return (key, amount) -> {
            List<ItemStack> stacks = new ArrayList<>();
            key.addDrops(amount, stacks, level, pos);
            Platform.spawnDrops(level, pos, stacks);
            return dropped(key, amount, stacks);
        };
    }

    /**
     * How much of {@code amount} the stacks {@code addDrops} made carry: the matching item count for an
     * item key; for any other key all of it if it made stacks (its own drop form), else nothing.
     */
    static long dropped(AEKey key, long amount, List<ItemStack> stacks) {
        if (!(key instanceof AEItemKey item)) {
            return stacks.isEmpty() ? 0 : amount;
        }
        long sum = 0;
        for (ItemStack stack : stacks) {
            sum += item.matches(stack) ? stack.getCount() : 0;
        }
        return Math.min(sum, amount);
    }
}
