package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OrderedRecipeOwners;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;
import mekanism.common.lib.inventory.HashedItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;

public final class MachineRecipeHashes {
    public static final Object DEFERRED_KEY = new Object();

    private static final boolean DEDICATED_SERVER = FMLEnvironment.dist == Dist.DEDICATED_SERVER;
    private static final AtomicReferenceFieldUpdater<MachineRecipeHashes, Thread> OWNER_UPDATER =
            AtomicReferenceFieldUpdater.newUpdater(MachineRecipeHashes.class, Thread.class, "ownerThread");

    private final AtomicLongArray bitsA = new AtomicLongArray(64);
    private final AtomicLongArray bitsB = new AtomicLongArray(64);
    private volatile Thread ownerThread;
    private volatile boolean opaque;

    public void recordRegister(Object key, Map<?, ?> map) {
        if (this.opaque) {
            return;
        }
        if (!DEDICATED_SERVER || !OrderedRecipeOwners.ready() || map == null || map.getClass() != HashMap.class
                || key == null || key.getClass() != HashedItem.class) {
            this.opaque = true;
            return;
        }
        Thread current = Thread.currentThread();
        Thread owner = this.ownerThread;
        if (owner == null) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null && server.isSameThread()
                    && OWNER_UPDATER.compareAndSet(this, null, current)) {
                owner = current;
            } else {
                owner = this.ownerThread;
            }
        }
        if (owner != current) {
            this.opaque = true;
            return;
        }
        int h = key.hashCode();
        int idx1 = (h ^ (h >>> 16)) & 4095;
        int idx2 = ((h * 0x9E3779B9) ^ (h >>> 11)) & 4095;
        long mask1 = 1L << (idx1 & 63);
        long mask2 = 1L << (idx2 & 63);
        this.bitsA.getAndUpdate(idx1 >>> 6, v -> v | mask1);
        this.bitsB.getAndUpdate(idx2 >>> 6, v -> v | mask2);
    }

    public boolean canDefer(Map<?, ?> map) {
        if (!DEDICATED_SERVER || this.opaque || map == null || map.getClass() != HashMap.class) {
            return false;
        }

        if (opaque) {
            return false;
        }
        Thread current = Thread.currentThread();
        Thread owner = this.ownerThread;
        if (owner == null) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null || !server.isSameThread()
                    || !OWNER_UPDATER.compareAndSet(this, null, current)) {
                return false;
            }
        } else if (owner != current) {
            return false;
        }
        return !this.opaque;
    }

    public boolean isDefinitelyAbsent(Map<?, ?> map, int h) {
        if (!canDefer(map)) {
            return false;
        }
        if (map.isEmpty()) {
            return !this.opaque;
        }
        int idx1 = (h ^ (h >>> 16)) & 4095;
        boolean absent = (this.bitsA.get(idx1 >>> 6) & (1L << (idx1 & 63))) == 0L;
        if (!absent) {
            int idx2 = ((h * 0x9E3779B9) ^ (h >>> 11)) & 4095;
            absent = (this.bitsB.get(idx2 >>> 6) & (1L << (idx2 & 63))) == 0L;
        }
        return absent && !this.opaque;
    }

    public static int hashItemStack(ItemStack stack) {
        int h = stack.getItem().hashCode();
        if (stack.hasTag()) {
            h = 31 * h + stack.getTag().hashCode();
        }
        return h;
    }
}
