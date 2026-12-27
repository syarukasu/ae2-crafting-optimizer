package com.syaru.ae2craftingoptimizer.compat.shape;

import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.Opcodes;

/**
 * Every optional mixin's check, by class structure ({@link ClassShape}): AE2's own and the lighter add-on hooks here,
 * the others in {@link InfinityShapes}, {@link IndustrialShapes}, {@link IndustrialShapes.Sync}, {@link MatrixShapes},
 * {@link MachineShapes} and {@link AdvShapes}. A mixin with no shape is unknown and stays off. AE2's classes were audited against 15.4.10, 15.4.12 and AE2-UELM 15.5.0; AE2 Overclocked
 * 1.2.2-fix1 to 1.2.3-fix3, Multiblocked2 1.0.39.a and 1.0.40, Crazy AE2 Addons 3.2.4 and 3.2.5.
 */
public final class ShapeChecks {
    /** What earlier builds of a mod look like where one mixin serves both, by mixin ({@link #earlier}). */
    private static final Map<String, List<ClassShape>> EARLIER = Map.of(
            "DrawerExtractionMixin", MachineShapes.DRAWER_EARLY,
            "MatrixBatchMixin", MatrixShapes.EARLY_BATCH, "MatrixClusterMixin", MatrixShapes.EARLY_BATCH,
            "MatrixCrafterMixin", MatrixShapes.EARLY_BATCH, "MatrixThreadMixin", MatrixShapes.EARLY_BATCH,
            "MatrixInputsMixin", MatrixShapes.EARLY_INPUTS);

    private static final String STORAGE = "appeng/api/storage/MEStorage";
    private static final String COUNTER = "appeng/api/stacks/KeyCounter";
    private static final String COUNTED = "(L" + COUNTER + ";)V";
    private static final String KEY = "(Lappeng/api/stacks/AEKey;)Z";
    private static final String NETWORK = "appeng/me/storage/NetworkStorage";
    private static final String MOUNT = "(ILappeng/api/storage/MEStorage;)V";
    private static final String UNMOUNT = "(Lappeng/api/storage/MEStorage;)V";
    private static final String REPO = "appeng/hooks/ticking/ServerGridRepo";
    private static final String GRIDS = "it/unimi/dsi/fastutil/objects/ObjectSet";
    private static final String COMPOSITE = "appeng/me/storage/CompositeStorage";
    private static final String CACHE = COMPOSITE + "$InventoryCache";
    private static final String HANDLER = "appeng/me/storage/MEInventoryHandler";
    private static final String DELEGATING = "appeng/me/storage/DelegatingMEInventory";
    private static final String OVERCLOCK = "moakiee/Ae2OcConfig";
    private static final String CLASS = "java/lang/Class";
    private static final String TRACKING = "net/oktawia/crazyae2addons/tracking/TrackingMEStorage";
    private static final String SLOTS = "com/lowdragmc/mbd2/common/trait/item/ItemHandlerList";

    /** AE2 15.4.10's extraction: the mount lock, the priority order, queued removals, then the queue flush. */
    private static final ClassShape EXTRACTION = new ClassShape(NETWORK)
            .field("priorityInventory", "Ljava/util/NavigableMap;")
            .field("mountsInUse", "Z")
            .method("mount", MOUNT, Need.reads(NETWORK, "priorityInventory"))
            .method("unmount", UNMOUNT, Need.reads(NETWORK, "priorityInventory"))
            .method("isQueuedForRemoval", "(L" + STORAGE + ";)Z")
            .method("flushQueuedOperations", "()V", Need.calls(NETWORK, "mount", MOUNT),
                    Need.calls(NETWORK, "unmount", UNMOUNT))
            .method("extract", "(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;"
                    + "Lappeng/api/networking/security/IActionSource;)J", Need.reads(NETWORK, "mountsInUse"),
                    Need.stores("mountsInUse", Opcodes.ICONST_1), Need.reads(NETWORK, "priorityInventory"),
                    Need.calls("java/util/NavigableMap", "descendingMap", null),
                    Need.calls(NETWORK, "isQueuedForRemoval", null), Need.calls(STORAGE, "extract", null),
                    Need.calls(NETWORK, "flushQueuedOperations", "()V"),
                    Need.callsOnly(NETWORK, "isQueuedForRemoval", "flushQueuedOperations"))
            .confine("changes priorityInventory", Need.changes(NETWORK, "priorityInventory", "java/util/Map",
                    "java/util/NavigableMap", "java/util/List", "java/util/Iterator", "java/util/Collection"),
                    "mount", "unmount", "<init>");
    /** Grid membership: queued by add and remove, committed only by {@code updateNetworks} (or a clear). */
    private static final ClassShape ORDER = new ClassShape(REPO)
            .field("networks", "L" + GRIDS + ";")
            .field("toAdd", "L" + GRIDS + ";")
            .field("toRemove", "L" + GRIDS + ";")
            .method("getNetworks", "()Ljava/lang/Iterable;", Need.reads(REPO, "networks"))
            .method("updateNetworks", "()V", Need.reads(REPO, "networks"))
            .method("clear", "()V")
            .method("addNetwork", "(Lappeng/me/Grid;)V", Need.reads(REPO, "toAdd"))
            .method("removeNetwork", "(Lappeng/me/Grid;)V", Need.reads(REPO, "toRemove"))
            .confine("changes networks", Need.changes(REPO, "networks", GRIDS, "java/util/Set", "java/util/Collection"),
                    "updateNetworks", "clear", "<init>");
    private static final ClassShape GRID = new ClassShape("appeng/hooks/ticking/TickHandler")
            .method("getGridList", "()Ljava/lang/Iterable;",
                    Need.calls(REPO, "getNetworks", "()Ljava/lang/Iterable;"));
    /** A composite lists its cache's front buffer, swapped by {@code update}; {@code setStorages} is hooked. */
    private static final ClassShape COMPOSITE_STORAGE = new ClassShape(COMPOSITE)
            .field("forceCacheRebuild", "Z")
            .field("cache", "L" + CACHE + ";")
            .method("setStorages", "(Ljava/util/Map;)V", Need.writes(COMPOSITE, "storages"))
            .method("getAvailableStacks", COUNTED, Need.calls(CACHE, "update", "()Z"),
                    Need.calls(CACHE, "getAvailableKeys", COUNTED))
            .method("onTick", "()Lappeng/api/networking/ticking/TickRateModulation;", Need.calls(CACHE, "update", "()Z"))
            .confine("assigns storages", Need.writes(COMPOSITE, "storages"), "setStorages", "<init>");
    private static final ClassShape COMPOSITE_CACHE = new ClassShape(CACHE)
            .field("frontBuffer", "L" + COUNTER + ";")
            .method("<init>", "(L" + COMPOSITE + ";)V")
            .method("update", "()Z", Need.writes(CACHE, "frontBuffer"), Need.calls(STORAGE, "getAvailableStacks", COUNTED),
                    Need.calls(COUNTER, "removeZeros", "()V"))
            .method("getAvailableKeys", COUNTED, Need.reads(CACHE, "frontBuffer"), Need.calls(COUNTER, "addAll", COUNTED))
            .confine("assigns frontBuffer", Need.writes(CACHE, "frontBuffer"), "<init>", "update");
    private static final ClassShape INVENTORY_HANDLER = new ClassShape(HANDLER)
            .method("getAvailableStacks", COUNTED, Need.calls(HANDLER, "canExtract", KEY),
                    Need.calls(COUNTER, "add", "(Lappeng/api/stacks/AEKey;J)V"))
            .method("canExtract", KEY, Need.calls(HANDLER, "passesBlackOrWhitelist", KEY))
            .method("passesBlackOrWhitelist", KEY);
    private static final ClassShape DELEGATE = new ClassShape(DELEGATING)
            .field("delegate", "L" + STORAGE + ";")
            .method("getDelegate", "()L" + STORAGE + ";", Need.reads(DELEGATING, "delegate"))
            .method("getAvailableStacks", COUNTED, Need.reads(DELEGATING, "delegate"),
                    Need.calls(STORAGE, "getAvailableStacks", COUNTED));
    private static final ClassShape BUS = new ClassShape("appeng/parts/storagebus/StorageBusPart$StorageBusInventory")
            .method("getDelegate", "()L" + STORAGE + ";")
            .method("setDelegate", "(L" + STORAGE + ";)V")
            .absent("getAvailableStacks", COUNTED);
    private static final ClassShape KEY_COUNTER = new ClassShape(COUNTER)
            .method("addAll", COUNTED)
            .method("get", "(Lappeng/api/stacks/AEKey;)J")
            .method("add", "(Lappeng/api/stacks/AEKey;J)V")
            .method("removeZeros", "()V")
            .method("iterator", "()Ljava/util/Iterator;");
    private static final List<ClassShape> COMPOSITE_LEDGER = List.of(COMPOSITE_STORAGE, COMPOSITE_CACHE,
            INVENTORY_HANDLER, DELEGATE, BUS, KEY_COUNTER);
    /** An empty disabled-machine list matches no block: the check walks the configured list. */
    private static final ClassShape FILTER = new ClassShape(OVERCLOCK)
            .field("SPEC", "Lnet/minecraftforge/common/ForgeConfigSpec;")
            .field("DISABLED_MACHINE_IDS", "Lnet/minecraftforge/common/ForgeConfigSpec$ConfigValue;")
            .method("isBlockIdDisabled", "(Ljava/lang/Object;)Z", Need.readsStatic(OVERCLOCK, "DISABLED_MACHINE_IDS"),
                    Need.calls("net/minecraftforge/common/ForgeConfigSpec$ConfigValue", "get", null),
                    Need.calls("java/util/List", "iterator", null));
    /** Reflective lookups that answer null for a missing member: public methods and the declared field. */
    private static final ClassShape ENERGY = new ClassShape("moakiee/support/EnergyCardRuntime")
            .method("tryGetInstalledFromGetUpgrades", "(Ljava/lang/Object;)Ljava/lang/Integer;",
                    Need.text("getUpgrades"), Need.calls(CLASS, "getMethod", null), Need.catches())
            .method("tryInvokeNoArg", "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",
                    Need.calls(CLASS, "getMethod", null), Need.catches())
            .method("tryGetField", "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",
                    Need.calls(CLASS, "getDeclaredField", null), Need.catches());
    /** The slot count: the sum of the child handlers' live sizes. */
    private static final ClassShape HANDLER_SLOTS = new ClassShape(SLOTS)
            .field("handlers", "[Lnet/minecraftforge/items/IItemHandler;")
            .method("getSlots", "()I", Need.reads(SLOTS, "handlers"),
                    Need.calls("net/minecraftforge/items/IItemHandler", "getSlots", "()I"));
    /** Lists its delegate unchanged. */
    private static final ClassShape TRACKED = new ClassShape(TRACKING)
            .field("delegate", "L" + STORAGE + ";")
            .method("getAvailableStacks", COUNTED, Need.reads(TRACKING, "delegate"),
                    Need.calls(STORAGE, "getAvailableStacks", COUNTED), Need.callsNone(COUNTER));

    /** AE2-UELM's pause of a CPU's job: the two methods its screen and menu call, and the CPU's saved state. */
    private static final ClassShape PAUSE = new ClassShape("appeng/crafting/execution/CraftingCpuLogic")
            .method("isJobSuspended", "()Z")
            .method("setJobSuspended", "(Z)V")
            .method("writeToNBT", "(Lnet/minecraft/nbt/CompoundTag;)V")
            .method("readFromNBT", "(Lnet/minecraft/nbt/CompoundTag;)V");

    private static final String INDEX = "appeng/me/service/helpers/NetworkCraftingProviders";
    private static final String NODE = "(Lappeng/api/networking/IGridNode;)V";
    /** AE2's pattern index lists a pattern under its first output alone. */
    private static final List<ClassShape> BYPRODUCTS = List.of(new ClassShape(INDEX)
            .field("craftingMethods", "Ljava/util/Map;")
            .method("addProvider", NODE)
            .method("removeProvider", NODE)
            .method("getCraftingFor", "(Lappeng/api/stacks/AEKey;)Ljava/util/Collection;")
            .method("getCraftables", "(Lappeng/api/storage/AEKeyFilter;)Ljava/util/Set;")
            .method("getCraftableKeys", "()Ljava/util/Set;")
            .method("getFuzzyCraftable", "(Lappeng/api/stacks/AEKey;Lappeng/api/storage/AEKeyFilter;)Lappeng/api/stacks/AEKey;"),
            new ClassShape(INDEX + "$ProviderState").method("mount", "(L" + INDEX + ";)V",
                    Need.calls("appeng/api/crafting/IPatternDetails", "getPrimaryOutput", null)));

    private ShapeChecks() {
    }

    /**
     * The methods of the class {@code owner} (its name with dots) the integration of {@code mixin} counts on: those its
     * shapes require, forbid or allow alone to change a field. A foreign mixin that changes none of them leaves the
     * integration as it was checked.
     */
    public static Set<String> methods(String mixin, String owner) {
        Set<String> names = new HashSet<>();
        for (ClassShape shape : of(mixin)) {
            if (shape.owner().equals(owner.replace('.', '/'))) {
                shape.collectMethods(names);
            }
        }
        return names;
    }

    /**
     * The shapes of the earlier builds {@code mixin} also serves, or none: it applies where these or {@link #of} match.
     */
    public static List<ClassShape> earlier(String mixin) {
        return EARLIER.getOrDefault(mixin, List.of());
    }

    /**
     * Why one push of {@code owner} (its name with dots), which extends GTCEu's ME pattern buffer, may not stand for many
     * ({@code GtBufferMixin}), or "": its own push, if it has one, only asks and hands on to the buffer's slot.
     */
    public static String bufferProblem(String owner, Function<String, InputStream> lookup) {
        return IndustrialShapes.buffer(new ClassShape(owner.replace('.', '/'))).problem(lookup);
    }

    /** The shapes {@code mixin} needs, or an empty list for an unknown mixin. */
    public static List<ClassShape> of(String mixin) {
        return switch (mixin) {
            case "NetworkExtractionMixin" -> List.of(EXTRACTION);
            case "CraftingCpuLogicPauseMixin" -> List.of(PAUSE);
            case "CraftingByproductsMixin" -> BYPRODUCTS;
            case "GridOrderMixin", "PublicGridListMixin" -> List.of(ORDER, GRID);
            case "CompositeStorageViewMixin", "CompositeCacheMixin" -> COMPOSITE_LEDGER;
            case "OverclockFilterMixin" -> List.of(FILTER);
            case "EnergyCardLookupMixin" -> List.of(ENERGY);
            case "HandlerSlotsMixin" -> List.of(HANDLER_SLOTS);
            case "CrazyTrackingStorageViewMixin" -> List.of(TRACKED);
            default -> InfinityShapes.of(mixin);
        };
    }

    /**
     * AE2's own classes that more than one add-on integration relies on (see {@link ClassShape}). Only AE2's members
     * are named: {@code AEBaseBlockEntity.saveChanges} also marks the chunk through Minecraft members, whose names
     * differ between a production jar (SRG) and a development jar, so the check stops at AE2's own queue.
     */
    static final class Common {
        private static final String BLOCK_ENTITY = "appeng/blockentity/AEBaseBlockEntity";
        private static final String PROCESSING = "appeng/crafting/pattern/AEProcessingPattern";
        private static final String DETAILS = "appeng/api/crafting/IPatternDetails";
        private static final String PUSH_INPUTS =
                "([Lappeng/api/stacks/KeyCounter;L" + DETAILS + "$PatternInputSink;)V";
        private static final Need SINKS = Need.calls(DETAILS + "$PatternInputSink", "pushInput", null);

        /** One save per tick: queued once while {@code setChangedQueued} is clear, which the queued save clears. */
        static final ClassShape SAVE_ONCE = new ClassShape(BLOCK_ENTITY)
                .field("setChangedQueued", "Z")
                .method("saveChanges", "()V", Need.before(Need.reads(BLOCK_ENTITY, "setChangedQueued"),
                        Need.calls("appeng/hooks/ticking/TickHandler", "addCallable", null)),
                        Need.stores("setChangedQueued", Opcodes.ICONST_1))
                .any("clears setChangedQueued", Need.stores("setChangedQueued", Opcodes.ICONST_0));
        /** A processing pattern's inputs go to the sink key by key, each row's whole amount. */
        static final ClassShape PROCESSING_PUSH = new ClassShape(PROCESSING)
                .method("pushInputsToExternalInventory", PUSH_INPUTS, SINKS,
                        Need.calls("appeng/api/stacks/KeyCounter", "remove", null))
                .method("getInputs", "()[L" + DETAILS + "$IInput;")
                .absent("supportsPushInputsToExternalInventory", "()Z");
        static final ClassShape DETAILS_PUSH = new ClassShape(DETAILS)
                .method("pushInputsToExternalInventory", PUSH_INPUTS, SINKS)
                .method("supportsPushInputsToExternalInventory", "()Z", Need.constant());

        private Common() {
        }
    }
}
