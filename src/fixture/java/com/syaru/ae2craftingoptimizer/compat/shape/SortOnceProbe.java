package com.syaru.ae2craftingoptimizer.compat.shape;

import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;

/** {@code SortOnceShape} and the selection of {@code CraftingSortOnceMixin}, for the fixture. */
public final class SortOnceProbe {
    private static final String MIXIN = SortOnceShape.MIXIN;

    private SortOnceProbe() {
    }

    /** Why the mixin does not apply to the classes {@code lookup} reads, or "". */
    public static String problem(Function<String, InputStream> lookup) {
        String problem = SortOnceShape.problem(lookup);
        if (problem.isEmpty() != AcoCompatMixinPlugin.compatible("mixin." + MIXIN, lookup)) {
            throw new AssertionError("the plugin decides as the shape check: " + problem);
        }
        return problem;
    }

    /** On by default, off by its own name or its feature name in one line, and absent with AE2 absent. */
    public static void options() throws IOException {
        Path config = Files.createTempFile("aco-sort-once", ".properties");
        try {
            Map<String, String> ae2 = Map.of("ae2", "15.4.10");
            check(CompatOptions.read(config, ae2).disabled(MIXIN).isEmpty(), "on by default");
            check("not installed".equals(CompatOptions.read(config, Map.of()).disabled(MIXIN)), "AE2 absent");
            for (String line : new String[] {MIXIN + "=false", "craftingSortOnce=false"}) {
                Files.writeString(config, line + "\n", StandardCharsets.UTF_8);
                check("configuration".equals(CompatOptions.read(config, ae2).disabled(MIXIN)), "one line: " + line);
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
