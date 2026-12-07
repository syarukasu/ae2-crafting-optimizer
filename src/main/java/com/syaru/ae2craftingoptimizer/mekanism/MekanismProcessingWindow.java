package com.syaru.ae2craftingoptimizer.mekanism;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import mekanism.common.tile.factory.TileEntityFactory;
import mekanism.common.tile.prefab.TileEntityProgressMachine;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Reads the processing window from the receiver already bound by the provider. */
final class MekanismProcessingWindow {
    private static final String EXTRAS_FACTORY =
            "com.jerry.mekanism_extras.common.tile.factory.TileEntityItemStackToItemStackExtraFactory";

    private record ExtraReader(MethodHandle required, MethodHandle progress) {}

    private static final ClassValue<ExtraReader> EXTRA_READERS = new ClassValue<>() {
        @Override
        protected ExtraReader computeValue(Class<?> type) {
            if (!EXTRAS_FACTORY.equals(type.getName())) return null;
            try {
                var lookup = MethodHandles.publicLookup();
                var required = lookup.findVirtual(type, "getTicksRequired", MethodType.methodType(int.class))
                        .asType(MethodType.methodType(int.class, BlockEntity.class));
                var progress = lookup.findGetter(type, "progress", int[].class)
                        .asType(MethodType.methodType(int[].class, BlockEntity.class));
                return new ExtraReader(required, progress);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    };

    private MekanismProcessingWindow() {}

    static int safeDelay(BlockEntity machine) {
        if (machine instanceof TileEntityFactory<?> factory) {
            return safeDelay(factory.getTicksRequired(), factory.progress);
        }
        if (machine instanceof TileEntityProgressMachine<?> processing) {
            return safeDelay(processing.getTicksRequired(), processing.getOperatingTicks());
        }
        var reader = EXTRA_READERS.get(machine.getClass());
        if (reader == null) return 0;
        try {
            return safeDelay((int) reader.required().invokeExact(machine),
                    (int[]) reader.progress().invokeExact(machine));
        } catch (Throwable unavailable) {
            if (unavailable instanceof Error error && !(error instanceof LinkageError)) throw error;
            return 0;
        }
    }

    static int safeDelay(int required, int progress) {
        if (progress < 0 || progress >= required) return 0;
        // The machine might still get its processing pass in the current tick.
        return required - progress - 1;
    }

    static int safeDelay(int required, int[] progress) {
        if (progress == null || progress.length == 0) return 0;
        int delay = safeDelay(required, 0);
        for (int lane : progress) {
            delay = Math.min(delay, safeDelay(required, lane));
            if (delay < 2) return delay;
        }
        return delay;
    }
}
