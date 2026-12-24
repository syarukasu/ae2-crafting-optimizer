package com.syaru.ae2craftingoptimizer.compat.machines;

/**
 * ApoEx uses a plain thread-local with a null initial value. The server thread has its own slot.
 * All other threads retain ordinary ThreadLocal semantics. Forge's lifecycle and the first
 * initialization of the optional mod's context may occur in either order.
 */
public final class TileContext extends ThreadLocal<Object> {
    private static volatile Thread owner;
    private static volatile TileContext installed;
    private Object tile;

    private TileContext() {
    }

    /** Called only when the optional context initializes. Never publish a getter for the server slot. */
    public static ThreadLocal<Object> create() {
        TileContext slot = new TileContext();
        installed = slot;
        return slot;
    }

    public static void attach() {
        TileContext slot = installed;
        if (slot != null) {
            slot.remove();
        }
        owner = Thread.currentThread();
    }

    public static void detach() {
        TileContext slot = installed;
        if (slot != null) {
            slot.tile = null;
        }
        owner = null;
    }

    @Override
    public Object get() {
        return Thread.currentThread() == owner ? tile : super.get();
    }

    @Override
    public void set(Object value) {
        if (Thread.currentThread() == owner) {
            tile = value;
        } else {
            super.set(value);
        }
    }

    @Override
    public void remove() {
        if (Thread.currentThread() == owner) {
            tile = null;
        } else {
            super.remove();
        }
    }
}
