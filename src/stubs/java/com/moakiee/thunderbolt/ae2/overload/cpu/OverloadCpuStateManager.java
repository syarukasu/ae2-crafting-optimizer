package com.moakiee.thunderbolt.ae2.overload.cpu;

/** Compile-only signature of the installed mod's class (read from its 1.20.1 source); never bundled. */
public class OverloadCpuStateManager {
    public static final OverloadCpuStateManager INSTANCE = new OverloadCpuStateManager();

    public synchronized boolean hasAnyPending(Object logic) {
        throw new UnsupportedOperationException(String.valueOf(logic));
    }
}
