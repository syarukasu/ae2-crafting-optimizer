package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Predicate;

/** Fixture access to the ME pattern buffer's batch gates and its compat options. */
public final class GtBufferProbe {
    private GtBufferProbe() {
    }

    public static boolean exact(Object buffer) {
        return GtBufferPorts.exact(buffer);
    }

    public static boolean keeps(Predicate<Class<?>> vetoed) {
        return GtBufferPorts.keeps(vetoed);
    }

    /** {@code standIn} is both the buffer's host and its slot access. */
    public static <T extends GtBufferHost & GtBufferAccess> boolean admits(T standIn, IPatternDetails details) {
        return GtBufferPorts.admits(standIn, standIn, details);
    }

    public static long headroom(long stored, long amount, long limit) {
        return GtBufferBatch.headroom(stored, amount, limit);
    }

    /** Why {@code mixin} stays off under the settings in {@code file} with {@code versions} installed; "" if on. */
    public static String disabled(Path file, Map<String, String> versions, String mixin) {
        return CompatOptions.read(file, versions).disabled(mixin);
    }
}
