package com.syaru.ae2craftingoptimizer.compat.mekanism;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import mekanism.api.RelativeSide;
import net.minecraft.core.Direction;

/** The 36 immutable orientations are shared. Never cache the machine's slots or its facing. */
public final class MekSides {
    private static final int SIDES = Direction.values().length;
    private static final RelativeSide[] TABLE = orientations();

    private MekSides() {
    }

    private static RelativeSide[] orientations() {
        Direction[] directions = Direction.values();
        RelativeSide[] table = new RelativeSide[SIDES * SIDES];
        for (Direction facing : directions) {
            for (Direction side : directions) {
                table[index(facing, side)] = RelativeSide.fromDirections(facing, side);
            }
        }
        return table;
    }

    private static int index(Direction facing, Direction side) {
        return facing.ordinal() * SIDES + side.ordinal();
    }

    public static <T> List<T> slots(Map<RelativeSide, List<T>> map, Direction facing, Direction side) {
        List<T> slots = map.get(TABLE[index(facing, side)]);
        return slots == null ? Collections.emptyList() : slots;
    }
}
