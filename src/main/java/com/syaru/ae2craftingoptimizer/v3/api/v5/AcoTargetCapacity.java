package com.syaru.ae2craftingoptimizer.v3.api.v5;

/**
 * Target capacity shape contract: what a block entity that pattern providers push into promises about its space.
 * Implemented by the block entity itself; ACO asks it once per server tick for the face a provider pushes into, and
 * trusts nothing else about a target it does not read itself.
 *
 * <p>{@link Shape#INDEPENDENT_PER_KEY} promises, for that face: each key has room of its own, so inserting any amount
 * of one key never changes what any other key can be inserted (no slot, tank, byte or type budget is shared between
 * keys); and inserting {@code n} times an amount leaves the same contents as one insert of {@code n} times it. A push
 * of whole copies then takes {@code min(fit(key) / amount(key))} copies in one insert per key, exactly as AE2's push of
 * one copy at a time would. A target that cannot keep both promises declares {@link Shape#UNDECLARED}.
 */
public interface AcoTargetCapacity {

    /** The capacity shape of one face. */
    enum Shape {
        /** Every key has room of its own; inserts add up (see the type's description). */
        INDEPENDENT_PER_KEY,
        /** Nothing promised: ACO reads the target's tanks where it can and otherwise pushes as it would without this. */
        UNDECLARED
    }

    /**
     * The shape of the face a provider pushes into; {@code face} is the {@code net.minecraft.core.Direction} of this
     * block's side that faces the provider.
     */
    Shape capacityShape(Object face);
}
