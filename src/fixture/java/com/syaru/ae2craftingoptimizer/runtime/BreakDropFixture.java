package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.BreakDrops;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEItemKey;
import java.util.List;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Platform.spawnDrops hands the list to Containers.dropItemStack, which empties each supplied stack. */
public final class BreakDropFixture {
    private BreakDropFixture() {
    }

    public static void main(String[] args) {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        CompoundTag tag = new CompoundTag();
        tag.putString("label", "cpu return");
        AEItemKey key = AEItemKey.of(Items.IRON_INGOT, tag);
        for (long amount : new long[] {1, 63, 64, 65, 4096, 65000, Long.MAX_VALUE}) {
            checkDrop(key, amount);
        }
        check(BreakDrops.dropped(key, 10, List.of(new ItemStack(Items.IRON_INGOT, 4))) == 0L, "NBTag differs");
        check(BreakDrops.at(null, BlockPos.ZERO, items -> {
            throw new AssertionError("non-item passed to spawn");
        }).drop(new FixtureSupport.Key("non_item"), 91L) == 0L, "all non-items stay in returns");
        System.out.println("CPU break drop fixture passed (destructive spawn, tags, huge overflow, no double return)");
    }

    private static void checkDrop(AEItemKey key, long requested) {
        long[] spawned = {0L};
        BreakDrops drops = BreakDrops.at(null, BlockPos.ZERO, items -> {
            for (ItemStack stack : items) {
                while (!stack.isEmpty()) {
                    ItemStack entity = stack.split(17);
                    check(key.matches(entity), "the spawned item keeps its tag");
                    spawned[0] += entity.getCount();
                }
            }
        });
        long accounted = drops.drop(key, requested);
        check(accounted == spawned[0] && accounted > 0, "drop counted exactly once: " + requested);
        check(requested - accounted == requested - spawned[0], "only the undropped rest can be claimed");
        check(accounted == Math.min(requested, 1001L * 64), "AE2 15.4.10 item drop boundary");
    }
}
