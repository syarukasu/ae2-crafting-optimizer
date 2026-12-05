package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.inventories.InternalInventory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.IdentityHashMap;

/** Routes a Matrix inventory callback to the same first lane as its native identity scan. */
public final class AssemblerMatrixInventoryRoutes {
    private static final String CRAFTING_THREAD = "com.glodblock.github.extendedae.common.me.CraftingThread";
    private static final AssemblerMatrixInventoryRoutes UNAVAILABLE = new AssemblerMatrixInventoryRoutes(null, null);

    private final MethodHandle threads;
    private final MethodHandle inventory;
    private Object[] indexedThreads;
    private IdentityHashMap<InternalInventory, Integer> firstLanes;
    /** Last resolved callback for {@link #indexedThreads}; consecutive successes reuse one lane inventory. */
    private InternalInventory lastChanged;
    private int lastLane;
    /** Set while the lane index is rebuilt; a re-entrant callback takes the native scan. */
    private boolean indexing;

    private AssemblerMatrixInventoryRoutes(MethodHandle threads, MethodHandle inventory) {
        this.threads = threads;
        this.inventory = inventory;
    }

    public static AssemblerMatrixInventoryRoutes create(MethodHandles.Lookup host) {
        try {
            Class<?> crafter = host.lookupClass();
            Class<?> lane = Class.forName(CRAFTING_THREAD, false, crafter.getClassLoader());
            var threads = host.findGetter(crafter, "threads", lane.arrayType())
                    .asType(MethodType.methodType(Object[].class, Object.class));
            var inventory = host.findVirtual(lane, "getInternalInventory",
                            MethodType.methodType(InternalInventory.class))
                    .asType(MethodType.methodType(InternalInventory.class, Object.class));
            return new AssemblerMatrixInventoryRoutes(threads, inventory);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return UNAVAILABLE;
        }
    }

    public int firstLane(Object crafter, InternalInventory changed, int from) {
        if (threads == null || from != 0 || indexing) return from;
        try {
            Object[] current = (Object[]) threads.invokeExact(crafter);
            if (current == indexedThreads && changed != null && changed == lastChanged) return lastLane;
            if (current != indexedThreads) {
                lastChanged = null;
                indexing = true;
                try {
                    var routes = new IdentityHashMap<InternalInventory, Integer>(current.length);
                    for (int i = 0; i < current.length; i++) {
                        var laneInventory = (InternalInventory) inventory.invokeExact(current[i]);
                        routes.putIfAbsent(laneInventory, i);
                    }
                    firstLanes = routes;
                    indexedThreads = current;
                } finally {
                    indexing = false;
                }
            }
            int lane = firstLanes.getOrDefault(changed, current.length);
            lastChanged = changed;
            lastLane = lane;
            return lane;
        } catch (Error failure) {
            throw failure;
        } catch (Throwable unavailable) {
            return from;
        }
    }
}
