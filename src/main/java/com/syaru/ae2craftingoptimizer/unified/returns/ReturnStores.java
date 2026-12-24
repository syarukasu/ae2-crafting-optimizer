package com.syaru.ae2craftingoptimizer.unified.returns;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

/** The {@link ReturnStore} of the running server; an unsaved one while no server runs (fixtures). */
public final class ReturnStores {
    private static ReturnStore active = new ReturnStore();

    private ReturnStores() {
    }

    static ReturnStore active() {
        return active;
    }

    /** Moves {@code leftovers} of a job on {@code grid} into the store; they are empty afterwards. */
    public static void stash(IGrid grid, Level level, BigCountTable leftovers) {
        active.stash(grid, level, leftovers);
    }

    /** The automatic returns due in {@code serverTick} (every {@link ReturnStore#RETRY_PERIOD} ticks). */
    public static void retry(long serverTick) {
        active.retry(serverTick);
    }

    /** Loads the server's store; call when the server has started. */
    public static void attach(MinecraftServer server) {
        active = ReturnStore.of(server);
    }

    /** Forgets the server's store when it stops. */
    public static void detach() {
        active = new ReturnStore();
    }

    /** How much of {@code key} waits to be returned, over every entry. */
    public static BigInteger pending(AEKey key) {
        int id = KeyIndex.GLOBAL.lookup(key);
        BigInteger total = BigInteger.ZERO;
        for (ReturnEntry entry : active.entries()) {
            total = id < 0 ? total : total.add(entry.items().getBig(id));
        }
        return total;
    }

    /** The ids of the waiting entries, oldest first. */
    public static int[] ids() {
        IntArrayList ids = new IntArrayList();
        for (ReturnEntry entry : active.entries()) {
            ids.add(entry.id());
        }
        return ids.toIntArray();
    }

    /** {@code /aco returns claim}: whether entry {@code id} existed (then returned into {@code grid}). */
    public static boolean claim(int id, IGrid grid, ResourceKey<Level> level, BlockPos pos) {
        return active.claim(id, grid, level, pos) != null;
    }
}
