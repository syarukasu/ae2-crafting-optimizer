package com.syaru.ae2craftingoptimizer.mekanism;

import java.util.Arrays;
import net.minecraft.core.Direction;

/** The six private entries of ConfigHolder's existing face cache. */
public final class MekanismFaceSlots {
    public static final Object MISS = new Object();
    private static final Object CACHED_NULL = new Object();
    private static final int FACE_COUNT = Direction.values().length;
    private final Object[] faces = new Object[FACE_COUNT];

    public Object read(Direction side) {
        Object value = side == null ? null : faces[side.ordinal()];
        if (value == null) return MISS;
        return value == CACHED_NULL ? null : value;
    }

    public Object readWhenFacing(Direction side, Direction liveDirection, Direction cachedDirection) {
        return liveDirection == cachedDirection ? read(side) : MISS;
    }

    public void write(Direction side, Object value) {
        faces[side.ordinal()] = value == null ? CACHED_NULL : value;
    }

    public Object remove(Object key) {
        if (!(key instanceof Direction side)) return null;
        int index = side.ordinal();
        Object previous = faces[index];
        faces[index] = null;
        return previous == CACHED_NULL ? null : previous;
    }

    public void clear() {
        Arrays.fill(faces, null);
    }
}
