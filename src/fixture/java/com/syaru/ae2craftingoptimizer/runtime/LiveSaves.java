package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.example.addon.MadePattern;
import net.example.addon.Seen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;

/**
 * Crafts saved midway with their CPU and gone on with on another ({@link LiveOrders}'s mixes): nothing is lost or made
 * twice, and AE2 alone never finds a job of ACO's in the saved data as one to run.
 */
final class LiveSaves {
    private static final AEKey TOP = LivePatterns.key(Items.DIAMOND);
    private static final AEKey MID = LivePatterns.key(Items.STICK);
    private static final AEKey LEAF = LivePatterns.key(Items.STONE);
    private final IPatternDetails makeMid = LivePatterns.encoded(Items.STICK, Items.STONE, 3);
    private final IPatternDetails makeTop = LivePatterns.encoded(Items.DIAMOND, Items.STICK, 2);
    private final boolean aco;

    private LiveSaves(boolean aco) {
        this.aco = aco;
    }

    static void run(boolean aco, boolean addon) throws Exception {
        LiveSaves saves = new LiveSaves(aco);
        saves.reloaded("saved", saves.makeMid, 20L);
        if (aco || addon) {
            // AE2 alone goes on with one craft of the encoded pattern for each four; an add-on saves how many it is.
            saves.reloaded("saved, scaled", new MadePattern(saves.makeMid, 4), 5L);
        }
    }

    private void reloaded(String name, IPatternDetails mids, long times) throws Exception {
        LiveWorld world = world(mids, 100L);
        CraftingCPUCluster cpu = world.cpu(0);
        check(world.submit(LiveWorld.plan(TOP, 10, Map.of(LEAF, 60L), Map.of(mids, times, makeTop, 10L)), null, cpu)
                .successful(), name + ": submitted");
        world.tick();
        world.tick();
        CompoundTag saved = new CompoundTag();
        cpu.craftingLogic.writeToNBT(saved);
        ((Object) cpu).getClass().getMethod("writeToNBT", CompoundTag.class).invoke(cpu, saved);
        check(!aco || !saved.contains("job"), name + ": AE2 alone finds no job to run in it");
        LiveWorld next = world(mids, 0L);
        next.stock.putAll(world.stock);
        CraftingCPUCluster restored = next.cpu(0);
        restored.readFromNBT(saved.copy());
        CraftingCpuLogic logic = restored.craftingLogic;
        check(restored.isBusy(), name + ": the restored CPU is busy");
        check(!aco || ((FrontLogic) (Object) logic).aco$front() != null, name + ": on ACO's engine");
        next.service.onServerEndTick();
        next.machine.addAll(world.machine);
        check(next.run(200), name + ": the craft ends after the reload: " + next.stock + " of " + saved);
        Map<String, Long> stock = new TreeMap<>();
        next.stock.forEach((key, amount) -> stock.put(((AEKey) key).getId().getPath(), amount));
        check(stock.get("diamond") == 10 && stock.get("stone") == 40 && stock.getOrDefault("stick", 0L) == 0,
                name + ": made in full, once: " + stock);
        System.out.println("LIVE " + name + ": " + stock + " pushes " + (world.pushed.size() + next.pushed.size())
                + " hooks " + Seen.CALLS);
        Seen.CALLS.clear();
    }

    private LiveWorld world(IPatternDetails mids, long leaves) throws Exception {
        LiveWorld world = new LiveWorld();
        world.stock.put(LEAF, leaves);
        world.provide(provider(world, mids));
        world.service.onServerEndTick();
        return world;
    }

    private ICraftingProvider provider(LiveWorld world, IPatternDetails mids) {
        return BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> mids == makeMid ? List.of(makeMid, makeTop) : List.of(makeMid, mids, makeTop);
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy" -> false;
            case "pushPattern" -> world.take((IPatternDetails) a[0], true);
            default -> throw new AssertionError(m.getName());
        });
    }
}
