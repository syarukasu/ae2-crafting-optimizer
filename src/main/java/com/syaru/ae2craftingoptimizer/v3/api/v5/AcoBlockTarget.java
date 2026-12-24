package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.util.Objects;

/**
 * A provider's block and one block it pushes into.
 *
 * @param dimensionId the dimension's id, as {@code minecraft:overworld}
 * @param providerX the provider's block
 * @param providerY the provider's block
 * @param providerZ the provider's block
 * @param facing the side of the provider the target is on ({@code north}, {@code up}...), empty where it has none
 * @param hasTarget whether something that takes pushes is there; without one the target's block is only where it would be
 * @param targetX the target's block, the provider's own where {@code facing} is empty
 * @param targetY the target's block
 * @param targetZ the target's block
 */
public record AcoBlockTarget(String dimensionId, int providerX, int providerY, int providerZ, String facing,
        boolean hasTarget, int targetX, int targetY, int targetZ) {

    public AcoBlockTarget {
        Objects.requireNonNull(dimensionId, "dimensionId");
        Objects.requireNonNull(facing, "facing");
    }
}
