package com.syaru.ae2craftingoptimizer.big;

import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import net.minecraft.world.level.Level;

/**
 * Drives the big orders of every CPU that has some, once per server tick. CPUs are registered when
 * they get an order or load saved ones, and dropped once their orders are done or the CPU is gone.
 * Server thread only.
 */
public final class BigOrderTicker {
    private static final ReferenceLinkedOpenHashSet<BigOrderHolder> HOLDERS = new ReferenceLinkedOpenHashSet<>();
    private static final ObjectArrayList<BigOrderHolder> SCRATCH = new ObjectArrayList<>();

    private BigOrderTicker() {
    }

    public static void register(BigOrderHolder holder) {
        if (holder instanceof WindowHost) {
            HOLDERS.add(holder);
        }
    }

    public static void tick() {
        SCRATCH.clear();
        SCRATCH.addAll(HOLDERS);
        for (BigOrderHolder holder : SCRATCH) {
            WindowHost host = (WindowHost) holder;
            OrderStack orders = holder.aco$bigOrders();
            if (orders.isEmpty() || host.windowCpuGone()) {
                HOLDERS.remove(holder);
                continue;
            }
            Level level = host.windowLevel();
            if (level != null) {
                orders.tick(host, level.getGameTime());
            }
        }
        SCRATCH.clear();
    }

    /** Forgets every CPU when the server stops. */
    public static void clear() {
        HOLDERS.clear();
    }
}
