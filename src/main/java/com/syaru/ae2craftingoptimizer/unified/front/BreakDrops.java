package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.util.Platform;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Where a broken CPU's items go that its network did not take: dropped into the world as AE2's
 * {@code CraftingBlockEntity.breakCluster} drops its own inventory ({@code AEKey.addDrops}, then
 * {@code Platform.spawnDrops}). What a key cannot drop is reported back: AE2 drops at most about a
 * thousand stacks of an item ("Tried dropping an excessive amount of items, ignoring") and no fluid
 * or other non-item key at all. A non-item key is never dropped here: what its {@code addDrops} would
 * make (nothing for AE2's fluids, anything for another mod's key) cannot be weighed against the amount,
 * so all of it is reported back, to be kept in the ReturnStore whole.
 */
@FunctionalInterface
public interface BreakDrops {
    /** Drops up to {@code amount} of {@code key}; returns how much of it was dropped (0 to {@code amount}). */
    long drop(AEKey key, long amount);

    /** Drops at {@code pos} in {@code level} as AE2 does. */
    static BreakDrops at(Level level, BlockPos pos) {
        return at(level, pos, stacks -> Platform.spawnDrops(level, pos, stacks));
    }

    /** The spawn operation owns the stacks. Vanilla splits them until they are empty. */
    static BreakDrops at(Level level, BlockPos pos, Consumer<List<ItemStack>> spawn) {
        return (key, amount) -> {
            if (!(key instanceof AEItemKey)) {
                return 0;
            }
            List<ItemStack> stacks = new ArrayList<>();
            key.addDrops(amount, stacks, level, pos);
            long count = dropped(key, amount, stacks);
            spawn.accept(stacks);
            return count;
        };
    }

    /**
     * How much of {@code amount} the stacks {@code addDrops} made carry: the matching item count for an
     * item key; nothing for any other key, whatever it made.
     */
    static long dropped(AEKey key, long amount, List<ItemStack> stacks) {
        if (!(key instanceof AEItemKey item)) {
            return 0;
        }
        long sum = 0;
        for (ItemStack stack : stacks) {
            sum += item.matches(stack) ? stack.getCount() : 0;
        }
        return Math.min(sum, amount);
    }
}
