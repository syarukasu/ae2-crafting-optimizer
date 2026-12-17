package com.syaru.ae2craftingoptimizer.compat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraftforge.fml.loading.LoadingModList;

/**
 * Forge's discovered mod IDs and versions, not jar names. Version selects the implementation;
 * each selected feature must also pass its own member checks. A setting can opt out, never force
 * an incompatible implementation. Read once before transforming classes.
 */
final class CompatOptions {
    private static final String EXTENDED = "expatternprovider";
    private static final String OVERCLOCK = "ae2_overclocked";
    /**
     * Features that stay off unless the settings turn them on by name: each must first show, in its own
     * A/B run, that it shortens the tick without lowering throughput.
     */
    private static final Set<String> OPT_IN = Set.of("MekOutputsMixin");
    private static final Pattern EAE_VERSION =
            Pattern.compile("^(?:1\\.20(?:\\.1)?-)?[vV]?(\\d{1,6})\\.(\\d{1,6})\\.(\\d{1,6})(?:[-+.].*)?$");
    private final Map<String, String> versions;
    private final Properties settings;
    private final boolean readable;

    private CompatOptions(Map<String, String> versions, Properties settings, boolean readable) {
        this.versions = Map.copyOf(versions);
        this.settings = settings;
        this.readable = readable;
    }

    static CompatOptions unavailable() {
        return new CompatOptions(Map.of(), new Properties(), false);
    }

    static CompatOptions discover(Path file) {
        LoadingModList loaded = LoadingModList.get();
        Map<String, String> versions = new HashMap<>();
        if (loaded != null) {
            for (var mod : loaded.getMods()) {
                versions.put(mod.getModId(), mod.getVersion().toString());
            }
        }
        return read(file, versions);
    }

    static CompatOptions read(Path file, Map<String, String> versions) {
        Properties settings = new Properties();
        if (!Files.notExists(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                settings.load(input);
            } catch (IOException | IllegalArgumentException invalid) {
                return new CompatOptions(versions, settings, false);
            }
        }
        return new CompatOptions(versions, settings, true);
    }

    boolean enabled(String key) {
        String value = settings.getProperty(key, OPT_IN.contains(key) ? "false" : "auto").trim();
        return readable && ("auto".equalsIgnoreCase(value) || Boolean.parseBoolean(value));
    }

    String label(String mixin) {
        String id = modId(mixin);
        String installed = id + "@" + versions.getOrDefault(id, "absent");
        return "CutterLookupMixin".equals(mixin) ? installed + " + " + OVERCLOCK + "@"
                + versions.getOrDefault(OVERCLOCK, "absent") : installed;
    }

    String disabled(String mixin) {
        String id = modId(mixin);
        if (!versions.containsKey(id)) {
            return "not installed";
        }
        if (!enabled(id) || !enabled(feature(mixin)) || !enabled(mixin) || !groupEnabled(mixin)) {
            return "configuration";
        }
        return specialCase(mixin);
    }

    /** The pre-cache matrix batch mixins apply together: turning one off turns off all of them. */
    private boolean groupEnabled(String mixin) {
        if (!MatrixShapes.PRE_CACHE_MIXINS.contains(mixin)) {
            return true;
        }
        for (String member : MatrixShapes.PRE_CACHE_MIXINS) {
            if (!enabled(member)) {
                return false;
            }
        }
        return true;
    }

    private String specialCase(String mixin) {
        return switch (mixin) {
            case "ApoExTileContextMixin" -> dependency("mekanism");
            case "CutterLookupMixin" -> dependency(OVERCLOCK);
            case "MatrixInputsMixin", "MatrixBatchMixin", "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin" ->
                    nativeMatrix(versions.get(EXTENDED)) ? "native matrix cache" : "";
            case "MatrixNativeBatchMixin" -> nativeMatrix(versions.get(EXTENDED)) ? "" : "pre-cache matrix";
            default -> "";
        };
    }

    private String dependency(String modId) {
        return versions.containsKey(modId) && enabled(modId) ? "" : modId + " unavailable";
    }

    /** Some distributions prefix the Minecraft version. A backport is also caught by MATRIX_BASE. */
    static boolean nativeMatrix(String version) {
        Matcher parts = EAE_VERSION.matcher(version);
        if (!parts.matches()) {
            return false;
        }
        int major = Integer.parseInt(parts.group(1));
        int minor = Integer.parseInt(parts.group(2));
        int patch = Integer.parseInt(parts.group(3));
        return major > 1 || major == 1 && (minor > 4 || minor == 4 && patch >= 17);
    }

    private static String modId(String name) {
        return switch (name) {
            case "CutterInputsMixin", "CutterLookupMixin", "ExtendedInscriberWorkMixin", "MatrixInputsMixin",
                    "MatrixBatchMixin", "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin",
                    "MatrixNativeBatchMixin" -> EXTENDED;
            case "OverclockFilterMixin", "EnergyCardLookupMixin" -> OVERCLOCK;
            case "DrawerPeekMixin", "DrawerExtractionMixin" -> "storagedrawers";
            case "HandlerSlotsMixin" -> "mbd2";
            case "CrazyTrackingStorageViewMixin" -> "crazyae2addons";
            case "ApoExTileContextMixin" -> "apoex";
            case "MekanismConfigGenMixin", "MekSlotsMixin", "MekConfigSlotsMixin", "MekOutputsMixin" -> "mekanism";
            case "GtMachineGenMixin", "GtCoverGenMixin", "GtCapabilitiesMixin" -> "gtceu";
            case "LdlibPayloadMixin", "LdlibTrackingSendMixin" -> "ldlib";
            case "AdvDirectionalBatchMixin" -> "advanced_ae";
            default -> "ae2";
        };
    }

    /** Keep the original option names, including the shorter ExtendedAE alias. */
    private static String feature(String name) {
        return switch (name) {
            case "CutterInputsMixin", "CutterLookupMixin", "ExtendedInscriberWorkMixin", "MatrixInputsMixin",
                    "MatrixBatchMixin", "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin",
                    "MatrixNativeBatchMixin" -> "extendedae";
            case "NetworkExtractionMixin" -> "networkExtraction";
            case "CraftingSortOnceMixin" -> "craftingSortOnce";
            case "GridOrderMixin", "PublicGridListMixin" -> "gridOrder";
            case "CompositeStorageViewMixin", "CompositeCacheMixin" -> "compositeLedger";
            case "GtMachineGenMixin", "GtCoverGenMixin" -> "gtceu.target";
            case "MekanismConfigGenMixin" -> "mekanism.target";
            default -> modId(name);
        };
    }
}
