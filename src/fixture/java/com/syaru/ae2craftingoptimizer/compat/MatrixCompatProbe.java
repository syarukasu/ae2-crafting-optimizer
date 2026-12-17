package com.syaru.ae2craftingoptimizer.compat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipFile;

/**
 * Selection and structural lock of the matrix batch mixins.
 * <ul>
 *   <li>The pre-cache group (four mixins) applies before ExtendedAE 1.4.17 only, together: one turned off by
 *       name turns off all four; the cached batch applies from 1.4.17 only; each is off by its own name, the
 *       {@code extendedae} alias or the mod id.</li>
 *   <li>Every check fails closed on a missing class or other bytes. The AE2 classes the pre-cache group relies on
 *       pass on AE2's production jar ({@code aco.ae2Jar}, official names) and every AE2 release jar given
 *       ({@code aco.releaseAe2Jars}: {@code libs/} and {@code -PacoLocalModsDir}, SRG names, as packs load them).
 *       ExtendedAE jars ({@code aco.eaeJars} from {@code libs/}, and those of {@code aco.compatJars}) select exactly
 *       their implementation: before 1.4.17 the pre-cache group, from 1.4.17 the cached one.</li>
 * </ul>
 */
public final class MatrixCompatProbe {
    private static final String EAE = "expatternprovider";
    private static final List<String> GROUP = MatrixShapes.PRE_CACHE_MIXINS;
    private static final String NATIVE = "MatrixNativeBatchMixin";

    private MatrixCompatProbe() {
    }

    public static void verify() throws IOException {
        selection();
        Function<String, InputStream> none = name -> null;
        for (String mixin : all()) {
            check(!ShapeChecks.of(mixin).isEmpty(), mixin + " is audited");
            check(!AcoCompatMixinPlugin.compatible(mixin, none), mixin + " fails closed without its classes");
            check(!AcoCompatMixinPlugin.compatible(mixin, name -> bytes(MatrixCompatProbe.class)),
                    mixin + " fails closed on other bytes");
        }
        for (String member : GROUP) {
            check(ShapeChecks.of(member) == ShapeChecks.of(GROUP.get(0)), "one shape list for the group");
        }
        String production = System.getProperty("aco.ae2Jar", "");
        Function<String, InputStream> ae2 = jar(production);
        check(ae2Shapes(production) == 2, "both AE2 shapes checked against the production jar");
        String releases = System.getProperty("aco.releaseAe2Jars", "");
        for (String path : releases.isBlank() ? new String[0] : releases.split(java.io.File.pathSeparator)) {
            ae2Shapes(path);
        }
        int matrices = 0;
        for (String path : eaeJars()) {
            release(path, ae2);
            matrices++;
        }
        System.out.println("Matrix batch shapes checked on " + matrices + " ExtendedAE jars");
    }

    /** ExtendedAE jars from {@code libs/} and from the compat production jars. */
    private static List<String> eaeJars() {
        List<String> jars = new ArrayList<>();
        for (String property : List.of("aco.eaeJars", "aco.compatJars")) {
            for (String path : System.getProperty(property, "").split(java.io.File.pathSeparator)) {
                String name = Path.of(path.isBlank() ? "x" : path).getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                if (!path.isBlank() && (name.startsWith("extendedae") || name.startsWith("extended-ae"))) {
                    jars.add(path);
                }
            }
        }
        return jars;
    }

    /** Every AE2 shape of the pre-cache group passes on AE2 jar {@code path}; returns how many were checked. */
    private static int ae2Shapes(String path) {
        Function<String, InputStream> ae2 = jar(path);
        int audited = 0;
        for (ClassShape shape : ShapeChecks.of(GROUP.get(0))) {
            if (shape.owner().startsWith("appeng/")) {
                String problem = shape.problem(ae2);
                System.out.println("AE2 shape " + shape.owner() + " on " + Path.of(path).getFileName() + ": "
                        + (problem.isEmpty() ? "passes" : problem));
                check(problem.isEmpty(), "AE2 shape " + shape.owner() + " on " + path + ": " + problem);
                audited++;
            }
        }
        return audited;
    }

    private static void selection() throws IOException {
        Path config = Files.createTempFile("aco-matrix", ".properties");
        try {
            CompatOptions old = CompatOptions.read(config, Map.of(EAE, "1.20-1.4.15-forge"));
            CompatOptions modern = CompatOptions.read(config, Map.of(EAE, "1.20-1.4.18-forge"));
            for (String member : GROUP) {
                check(old.disabled(member).isEmpty(), member + " on before 1.4.17");
                check("native matrix cache".equals(modern.disabled(member)), member + " off from 1.4.17");
            }
            check("pre-cache matrix".equals(old.disabled(NATIVE)) && modern.disabled(NATIVE).isEmpty(),
                    "the cached batch from 1.4.17 only");
            check(!CompatOptions.read(config, Map.of()).disabled(NATIVE).isEmpty(), "absent mod");
            for (String member : GROUP) {
                Files.writeString(config, member + "=false\n", StandardCharsets.UTF_8);
                CompatOptions toggled = CompatOptions.read(config, Map.of(EAE, "1.20-1.4.15-forge"));
                for (String other : GROUP) {
                    check("configuration".equals(toggled.disabled(other)), member + " off turns off " + other);
                }
            }
            for (String line : List.of(NATIVE + "=false", "extendedae=false", EAE + "=false")) {
                Files.writeString(config, line + "\n", StandardCharsets.UTF_8);
                check("configuration".equals(CompatOptions.read(config, Map.of(EAE, "1.4.18")).disabled(NATIVE)),
                        "one line turns the cached batch off: " + line);
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    /** An ExtendedAE jar selects exactly the implementation of its version; the other fails closed. */
    private static void release(String path, Function<String, InputStream> ae2) throws IOException {
        Function<String, InputStream> eae = jar(path);
        Function<String, InputStream> both = name -> {
            InputStream own = eae.apply(name);
            return own != null ? own : ae2.apply(name);
        };
        String version = version(path);
        boolean cached = CompatOptions.nativeMatrix(version);
        for (String member : GROUP) {
            check(AcoCompatMixinPlugin.compatible(member, both) != cached, member + " on " + version);
        }
        check(AcoCompatMixinPlugin.compatible(NATIVE, both) == cached, NATIVE + " on " + version);
        System.out.println("Matrix batch shapes checked on ExtendedAE " + version + ": "
                + (cached ? "cached batch" : "pre-cache batch"));
    }

    private static String version(String path) throws IOException {
        try (ZipFile zip = new ZipFile(path)) {
            String toml = new String(zip.getInputStream(zip.getEntry("META-INF/mods.toml")).readAllBytes(),
                    StandardCharsets.UTF_8);
            int at = toml.indexOf("version=\"");
            return toml.substring(at + 9, toml.indexOf('"', at + 9));
        }
    }

    private static Function<String, InputStream> jar(String path) {
        check(!path.isBlank(), "a jar path");
        return name -> {
            try (ZipFile zip = new ZipFile(path)) {
                var entry = zip.getEntry(name);
                return entry == null ? null : new ByteArrayInputStream(zip.getInputStream(entry).readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static InputStream bytes(Class<?> type) {
        return type.getResourceAsStream(type.getSimpleName() + ".class");
    }

    private static List<String> all() {
        List<String> all = new ArrayList<>(GROUP);
        all.add(NATIVE);
        return all;
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
