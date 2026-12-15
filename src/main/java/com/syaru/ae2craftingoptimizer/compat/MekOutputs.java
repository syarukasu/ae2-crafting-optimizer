package com.syaru.ae2craftingoptimizer.compat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mekanism.api.RelativeSide;
import mekanism.common.tile.component.config.DataType;
import net.minecraft.core.Direction;

/**
 * Query the actual Mekanism configuration, including changes made earlier in the same tick.
 * The six relative sides always exist on ConfigInfo. Only immutable orientation data is shared
 * between tiles. Nonempty results must be fresh, writable enum sets, exactly as in Mekanism.
 */
public final class MekOutputs {
    private static final RelativeSide[] SIDES = RelativeSide.values();
    private static final int[] BITS = directionBits();
    private static final List<EnumSet<Direction>> SETS = directionSets();
    private final int size;
    private final EnumSet<DataType> types;

    /** The audited slotInfo is private and only grows through addSlotInfo. Replacements keep the same key. */
    public MekOutputs(Map<DataType, ?> slots) {
        size = slots.size();
        types = EnumSet.of(DataType.NONE);
        types.addAll(slots.keySet());
    }

    public boolean current(Map<DataType, ?> slots) {
        return size == slots.size();
    }

    public EnumSet<DataType> copy() {
        return types.clone();
    }

    public static Set<Direction> sides(Map<RelativeSide, DataType> live, Direction facing, DataType wanted) {
        int offset = facing.ordinal() * SIDES.length;
        int mask = 0;
        for (int i = 0; i < SIDES.length; i++) {
            if (live.get(SIDES[i]) == wanted) {
                mask |= BITS[offset + i];
            }
        }
        return mask == 0 ? Collections.emptySet() : SETS.get(mask).clone();
    }

    private static int[] directionBits() {
        Direction[] directions = Direction.values();
        int[] bits = new int[directions.length * SIDES.length];
        for (Direction facing : directions) {
            for (RelativeSide relative : SIDES) {
                int slot = facing.ordinal() * SIDES.length + relative.ordinal();
                bits[slot] = 1 << relative.getDirection(facing).ordinal();
            }
        }
        return bits;
    }

    private static List<EnumSet<Direction>> directionSets() {
        Direction[] directions = Direction.values();
        List<EnumSet<Direction>> sets = new ArrayList<>(1 << directions.length);
        for (int i = 0; i < 1 << directions.length; i++) {
            EnumSet<Direction> visible = EnumSet.noneOf(Direction.class);
            for (Direction side : directions) {
                if ((i & 1 << side.ordinal()) != 0) {
                    visible.add(side);
                }
            }
            sets.add(visible);
        }
        return List.copyOf(sets);
    }
}
