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
 * Selection and fingerprint lock of the matrix batch mixins.
 * <ul>
 *   <li>The pre-cache group (four mixins) applies before ExtendedAE 1.4.17 only, together: one turned off by
 *       name turns off all four; the cached batch applies from 1.4.17 only; each is off by its own name, the
 *       {@code extendedae} alias or the mod id.</li>
 *   <li>Every slice fails closed on a missing class or other bytes. The AE2 slices match AE2's production
 *       jar ({@code aco.ae2Jar}) and every AE2 release jar given ({@code aco.releaseAe2Jars}: {@code libs/}
 *       and {@code -PacoLocalModsDir}, as packs load them); each AE2 fingerprint is printed. ExtendedAE jars
 *       put in {@code libs/} ({@code aco.eaeJars}) select exactly their implementation: 1.4.12 (= the pack's
 *       1.4.15 matrix) the pre-cache group, 1.4.18 the cached one.</li>
 * </ul>
 */
public final class MatrixCompatProbe {
    private static final String EAE = "expatternprovider";
    private static final List<String> GROUP = MatrixChecks.PRE_CACHE_MIXINS;
    private static final String NATIVE = MatrixChecks.NATIVE_MIXIN;

    private MatrixCompatProbe() {
    }

    public static void verify() throws IOException {
        selection();
        Function<String, InputStream> none = name -> null;
        for (String mixin : all()) {
            check(!CompatChecks.of(mixin).isEmpty(), mixin + " is audited");
            check(!AcoCompatMixinPlugin.compatible(mixin, none), mixin + " fails closed without its classes");
            check(!AcoCompatMixinPlugin.compatible(mixin, name -> bytes(MatrixCompatProbe.class)),
                    mixin + " fails closed on other bytes");
        }
        for (String member : GROUP) {
            check(CompatChecks.of(member).equals(CompatChecks.of(GROUP.get(0))), "one slice list for the group");
        }
        String jars = System.getProperty("aco.eaeJars", "");
        String production = System.getProperty("aco.ae2Jar", "");
        Function<String, InputStream> ae2 = jar(production);
        check(ae2Slices(production) == 2, "both AE2 slices checked against the production jar");
        String releases = System.getProperty("aco.releaseAe2Jars", "");
        for (String path : releases.isBlank() ? new String[0] : releases.split(java.io.File.pathSeparator)) {
            ae2Slices(path);
        }
        for (String path : jars.isBlank() ? new String[0] : jars.split(java.io.File.pathSeparator)) {
            release(path, ae2);
        }
    }

    /** Every AE2 slice of the pre-cache group matches AE2 jar {@code path}; returns how many were checked. */
    private static int ae2Slices(String path) {
        Function<String, InputStream> ae2 = jar(path);
        int audited = 0;
        for (CompatSlice slice : CompatChecks.of(GROUP.get(0))) {
            if (slice.owner().startsWith("appeng/")) {
                System.out.println("AE2 slice " + slice.owner() + " on " + Path.of(path).getFileName() + ": "
                        + signature(ae2, slice));
                check(slice.matches(ae2), "AE2 slice " + slice.owner() + " [" + slice.members() + "] on " + path);
                audited++;
            }
        }
        return audited;
    }

    private static String signature(Function<String, InputStream> lookup, CompatSlice slice) {
        try (InputStream raw = lookup.apply(slice.owner() + ".class")) {
            return raw == null ? "missing" : CompatSlice.signature(raw, slice.members());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
        System.out.println("Matrix batch fingerprints checked on ExtendedAE " + version + ": "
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
