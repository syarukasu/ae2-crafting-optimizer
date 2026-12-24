package com.syaru.ae2craftingoptimizer.unified.front;

import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;

/** Fixture access to a tick's cluster driver. */
public final class DriverProbe {
    private DriverProbe() {
    }

    /** A tick's driver of {@code host}: it marks the CPU dirty only through {@link #dirty}. */
    public static QuantumJobDriver tickDriver(Object host) {
        return ClusterDriver.ticking((UnifiedHost) host);
    }

    /** Whether a tick's driver noted a change of the CPU's saved state. */
    public static boolean dirty(QuantumJobDriver driver) {
        return ((ClusterDriver) driver).dirty();
    }
}
