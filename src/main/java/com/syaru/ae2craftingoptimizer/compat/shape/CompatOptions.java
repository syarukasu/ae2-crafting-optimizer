package com.syaru.ae2craftingoptimizer.compat.shape;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import net.minecraftforge.fml.loading.LoadingModList;

/**
 * Forge's discovered mod IDs, not jar names. A mod's version is logged and decides nothing: each feature of an
 * installed mod is selected by its own member checks ({@link ShapeChecks}). A setting can opt out, never force an
 * incompatible implementation. Read once before transforming classes.
 */
public final class CompatOptions {
    private static final String EXTENDED = "expatternprovider";
    private static final String EXTENDED_PLUS = "extendedae_plus";
    private static final String OVERCLOCK = "ae2_overclocked";
    /**
     * Features that stay off unless the settings turn them on by name: each must first show, in its own
     * A/B run, that it shortens the tick without lowering throughput.
     */
    private static final Set<String> OPT_IN = Set.of("MekOutputsMixin");
    /** The factory input answers and the hook that drops them: both or neither. */
    private static final List<String> INPUT_CACHE = List.of("MekInputCacheMixin", "MekRecipeFlushMixin");
    /** A push into GTCEu's pattern buffer for many copies, and its slot that adds them: both or neither. */
    private static final List<String> BUFFER = List.of("GtBufferMixin", "GtBufferSlotMixin");
    /** What a machine tells of its contents, and of how much it may hold: all or none. */
    private static final List<String> CONTENTS = List.of("MekContentsMixin", "MekMergedContentsMixin", "MekUpgradesMixin");
    /** What recipes take together, two inputs or three: both or neither. */
    private static final List<String> ANSWERS = List.of("MekAnswersMixin", "MekGroupAnswersMixin");
    /** The mixins that apply together or not at all. */
    private static final List<List<String>> GROUPS = List.of(MatrixShapes.PRE_CACHE_MIXINS, AdvShapes.Cpu.MIXINS,
            INPUT_CACHE, BUFFER, CONTENTS, ANSWERS, InfinityShapes.LEGACY_MIXINS, InfinityShapes.SPLIT_MIXINS,
            InfinityShapes.EARLY_MIXINS);
    private final Map<String, String> versions;
    private final Properties settings;
    private final boolean readable;

    private CompatOptions(Map<String, String> versions, Properties settings, boolean readable) {
        this.versions = Map.copyOf(versions);
        this.settings = settings;
        this.readable = readable;
    }

    public static CompatOptions unavailable() {
        return new CompatOptions(Map.of(), new Properties(), false);
    }

    public static CompatOptions discover(Path file) {
        LoadingModList loaded = LoadingModList.get();
        Map<String, String> versions = new HashMap<>();
        if (loaded != null) {
            for (var mod : loaded.getMods()) {
                versions.put(mod.getModId(), mod.getVersion().toString());
            }
        }
        return read(file, versions);
    }

    public static CompatOptions read(Path file, Map<String, String> versions) {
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

    public boolean enabled(String key) {
        String value = settings.getProperty(key, OPT_IN.contains(key) ? "false" : "auto").trim();
        return readable && ("auto".equalsIgnoreCase(value) || Boolean.parseBoolean(value));
    }

    public String label(String mixin) {
        String id = modId(mixin);
        String installed = id + "@" + versions.getOrDefault(id, "absent");
        return "CutterLookupMixin".equals(mixin) ? installed + " + " + OVERCLOCK + "@"
                + versions.getOrDefault(OVERCLOCK, "absent") : installed;
    }

    public String disabled(String mixin) {
        String id = modId(mixin);
        if (!versions.containsKey(id)) {
            return "not installed";
        }
        if (!enabled(id) || !enabled(feature(mixin)) || !enabled(mixin) || !groupEnabled(mixin)) {
            return "configuration";
        }
        return specialCase(mixin);
    }

    /**
     * The pre-cache matrix batch mixins apply together, and so do the factory input answers and their flush, the
     * AdvancedAE quantum computer's mixins, and each ExtendedAE Plus pair (1.5.5, 1.6.4): turning one off turns off all
     * of its group.
     */
    private boolean groupEnabled(String mixin) {
        for (String member : group(mixin)) {
            if (!enabled(member)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> group(String mixin) {
        for (List<String> group : GROUPS) {
            if (group.contains(mixin)) {
                return group;
            }
        }
        return List.of(mixin);
    }

    private String specialCase(String mixin) {
        return switch (mixin) {
            case "ApoExTileContextMixin", "MekTanksMixin" -> dependency("mekanism");
            case "CutterLookupMixin" -> dependency(OVERCLOCK);
            default -> "";
        };
    }

    private String dependency(String modId) {
        return versions.containsKey(modId) && enabled(modId) ? "" : modId + " unavailable";
    }

    private static String modId(String name) {
        return switch (name) {
            case "CutterInputsMixin", "CutterLookupMixin", "ExtendedInscriberWorkMixin", "MatrixInputsMixin",
                    "MatrixBatchMixin", "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin",
                    "MatrixNativeBatchMixin" -> EXTENDED;
            case "OverclockFilterMixin", "EnergyCardLookupMixin" -> OVERCLOCK;
            case "DrawerPeekMixin", "DrawerPeekEarlyMixin", "DrawerExtractionMixin" -> "storagedrawers";
            case "HandlerSlotsMixin" -> "mbd2";
            case "CrazyTrackingStorageViewMixin" -> "crazyae2addons";
            case "ApoExTileContextMixin" -> "apoex";
            case "MekanismConfigGenMixin", "MekSlotsMixin", "MekConfigSlotsMixin", "MekProxySlotsMixin", "MekOutputsMixin",
                    "MekContentsMixin", "MekMergedContentsMixin", "MekUpgradesMixin", "MekAnswersMixin",
                    "MekGroupAnswersMixin",
                    "MekInputCacheMixin", "MekRecipeFlushMixin", "MekEjectorMixin",
                    "MekFactorySortMixin" -> "mekanism";
            case "MekTanksMixin" -> "appmek";
            case "GtMachineGenMixin", "GtCoverGenMixin", "GtCapabilitiesMixin", "GtSplitTanksMixin",
                    "GtBufferMixin", "GtBufferSlotMixin" -> "gtceu";
            case "LdlibPayloadMixin", "LdlibTrackingSendMixin" -> "ldlib";
            case "AdvDirectionalBatchMixin" -> "advanced_ae";
            case "InfinityCellTrackingMixin", "InfinityStorageManagerGenMixin", "InfinitySplitCellTrackingMixin",
                    "InfinitySplitStorageManagerGenMixin", "InfinityEarlyCellTrackingMixin" -> EXTENDED_PLUS;
            default -> AdvShapes.Cpu.MIXINS.contains(name) ? "advanced_ae" : "ae2";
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
            case "CraftingByproductsMixin" -> "craftingByproducts";
            case "GridOrderMixin", "PublicGridListMixin" -> "gridOrder";
            case "CompositeStorageViewMixin", "CompositeCacheMixin" -> "compositeLedger";
            case "GtMachineGenMixin", "GtCoverGenMixin" -> "gtceu.target";
            case "GtSplitTanksMixin" -> "compat.gtceu.splitTanks";
            case "GtBufferMixin", "GtBufferSlotMixin" -> "compat.gtceu.bufferBatch";
            case "MekanismConfigGenMixin" -> "mekanism.target";
            case "MekTanksMixin" -> "compat.mekanism.tanks";
            case "MekInputCacheMixin", "MekRecipeFlushMixin" -> "compat.mekanism.inputCache";
            case "MekEjectorMixin" -> "compat.mekanism.machineTick";
            case "MekFactorySortMixin" -> "compat.mekanism.factorySort";
            default -> modId(name);
        };
    }
}
