package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.List;
import org.objectweb.asm.Opcodes;

/**
 * Structural checks of the ExtendedAE assembler matrix integrations ({@code MatrixBatch}, {@link MatrixViews.Inputs});
 * see {@link ClassShape}. The mixins of one implementation share one list, so they apply together or not at all.
 * <ul>
 *   <li>Pre-cache ({@code MatrixBatchMixin} and its views, before 1.4.17): the push path pattern core, cluster,
 *       crafter, thread; the cluster's crafter sets, changed only where its own refile changes them; the thread's
 *       {@code acceptJob}, its grid fill through {@code setItemDirect}, whose change event reaches
 *       {@code recalculatePlan} (which sets {@code reboot} before it tests {@code forcePlan}); AE2's inventory event
 *       and the one save per tick ({@code setChangedQueued}). The matrix thread inherits all of these but
 *       {@code hasMats}: a build that overrides its grid fill (the 1.4.17 recipe cache) fails here.</li>
 *   <li>Native cache ({@code MatrixNativeBatchMixin}, from 1.4.17): the same push path; the matrix thread fills its
 *       grid from the {@code SingleThreadLRU} without reading the inputs, and otherwise through the thread's own fill,
 *       which consumes them whole or throws. A build without the cache fails here.</li>
 *   <li>Inputs ({@code MatrixInputsMixin}, pre-cache): the push path ends in that whole-consuming fill, and AE2's
 *       {@code KeyCounter} keeps its variant tables in {@code lists}, unlinked by {@code removeZeros} when empty.</li>
 * </ul> 1.4.2 has no {@code CraftingMatrixThread}: its crafters make the thread itself and count it by its grid alone.
 * Audited against ExtendedAE 1.4.2, 1.4.9 to 1.4.12 and 1.4.18 with AE2 15.4.10, 15.4.12 and AE2-UELM 15.5.0.
 */
public final class MatrixShapes {
    /**
     * A crafter core's threads, ExtendedAE's {@code TileAssemblerMatrixCrafter.MAX_THREAD}: {@code addCrafter} files a
     * crafter as available below it (the constant is inlined there).
     */
    public static final int CRAFTER_THREADS = 8;
    private static final String ROOT = "com/glodblock/github/extendedae/";
    private static final String MATRIX = ROOT + "common/tileentities/matrix/";
    private static final String PATTERN = MATRIX + "TileAssemblerMatrixPattern";
    private static final String BASE = MATRIX + "TileAssemblerMatrixBase";
    private static final String CRAFTER = MATRIX + "TileAssemblerMatrixCrafter";
    private static final String CLUSTER = ROOT + "common/me/matrix/ClusterAssemblerMatrix";
    private static final String THREAD = ROOT + "common/me/CraftingThread";
    private static final String MATRIX_THREAD = ROOT + "common/me/CraftingMatrixThread";
    private static final String LRU = ROOT + "util/SingleThreadLRU";
    private static final String INVENTORY = "appeng/util/inv/AppEngInternalInventory";
    private static final String COUNTER = "appeng/api/stacks/KeyCounter";
    private static final String VARIANTS = "appeng/api/stacks/VariantCounter";
    private static final String SETS = "it/unimi/dsi/fastutil/objects/ReferenceSet";
    private static final String STATUS = "it/unimi/dsi/fastutil/objects/Reference2IntMap";
    private static final String PUSH = "(Lappeng/api/crafting/IPatternDetails;[L" + COUNTER + ";)Z";
    private static final String ACCEPT = "(Lappeng/api/crafting/IPatternDetails;[L" + COUNTER
            + ";Lnet/minecraft/core/Direction;)Z";
    private static final String PLAN = "Lappeng/blockentity/crafting/IMolecularAssemblerSupportedPattern;";
    private static final String FILL = "([L" + COUNTER + ";" + PLAN + ")V";
    private static final String ONE_CRAFTER = "(L" + CRAFTER + ";)V";
    private static final Need FILLS = Need.calls(THREAD, "fillGrid", FILL);

    /** The pattern core's gate (formed, active, listed), then its cluster's push. */
    private static final ClassShape PATTERN_PUSH = new ClassShape(PATTERN)
            .field("patterns", "Ljava/util/List;")
            .method("pushPattern", PUSH, Need.calls(null, "isFormed", "()Z"),
                    Need.calls("appeng/api/networking/IManagedGridNode", "isActive", "()Z"),
                    Need.reads(PATTERN, "patterns"), Need.calls("java/util/List", "contains", null),
                    Need.calls(CLUSTER, "pushCraftingJob", PUSH));
    /** The cluster's push: its first available crafter's push, nothing else. */
    private static final ClassShape CLUSTER_PUSH = new ClassShape(CLUSTER)
            .method("getAvailableCrafter", "()L" + CRAFTER + ";", Need.reads(CLUSTER, "availableCrafters"),
                    Need.calls(SETS, "iterator", null))
            .method("pushCraftingJob", PUSH, Need.calls(CLUSTER, "getAvailableCrafter", null),
                    Need.calls(CRAFTER, "pushJob", PUSH), Need.callsOnly(CLUSTER, "getAvailableCrafter"));
    /** The crafter's push: the first thread whose {@code acceptJob} takes the job, then its refile. */
    private static final ClassShape CRAFTER_PUSH = new ClassShape(CRAFTER)
            .field("threads", "[L" + THREAD + ";")
            .method("pushJob", PUSH, Need.reads(CRAFTER, "threads"), Need.calls(THREAD, "acceptJob", ACCEPT),
                    Need.calls(CLUSTER, "updateCrafter", ONE_CRAFTER));
    /** The thread's fill from the inputs: every row consumed whole, or an exception. */
    private static final ClassShape THREAD_FILL = new ClassShape(THREAD)
            .method("acceptJob", ACCEPT, FILLS)
            .method("fillGrid", FILL, Need.calls(null, "fillCraftingGrid", null),
                    Need.calls(COUNTER, "removeZeros", "()V"), Need.calls(COUNTER, "isEmpty", "()Z"),
                    Need.creates("java/lang/RuntimeException"));
    private static final ClassShape PRE_BASE = new ClassShape(BASE)
            .field("cluster", "L" + CLUSTER + ";")
            .method("isFormed", "()Z", Need.reads(BASE, "cluster"))
            .method("getCluster", "()L" + CLUSTER + ";", Need.reads(BASE, "cluster"))
            .absent("saveChanges", "()V");
    private static final ClassShape PRE_FUNCTION = new ClassShape(MATRIX + "TileAssemblerMatrixFunction")
            .parent(BASE)
            .absent("saveChanges", "()V")
            .absent("isFormed", "()Z");
    /** The cluster's refile ({@code updateCrafter}, {@code addCrafter}), the only changes of its crafter sets. */
    private static final ClassShape PRE_CLUSTER = new ClassShape(CLUSTER)
            .field("availableCrafters", "L" + SETS + ";")
            .field("busyCrafters", "L" + SETS + ";")
            .field("crafterStatusCache", "L" + STATUS + ";")
            .method("updateCrafter", ONE_CRAFTER, Need.calls(STATUS, "containsKey", null),
                    Need.calls(STATUS, "getInt", null), Need.calls(CRAFTER, "usedThread", "()I"),
                    Need.before(Need.calls(STATUS, "containsKey", null), Need.calls(STATUS, "put", null)),
                    Need.calls(SETS, "remove", null), Need.calls(CLUSTER, "addCrafter", ONE_CRAFTER))
            .method("addCrafter", ONE_CRAFTER, Need.calls(CRAFTER, "usedThread", "()I"),
                    Need.number(CRAFTER_THREADS), Need.reads(CLUSTER, "availableCrafters"),
                    Need.reads(CLUSTER, "busyCrafters"), Need.calls(SETS, "add", null))
            .confine("changes availableCrafters", Need.changes(CLUSTER, "availableCrafters", SETS),
                    "addCrafter", "updateCrafter", "<init>")
            .confine("changes busyCrafters", Need.changes(CLUSTER, "busyCrafters", SETS),
                    "addCrafter", "updateCrafter", "<init>")
            .confine("changes crafterStatusCache", Need.changes(CLUSTER, "crafterStatusCache", STATUS),
                    "updateCrafter", "<init>");
    /** The crafter: no gate but its threads; {@code usedThread} by plan or grid stack; the inventory event. */
    private static final ClassShape PRE_CRAFTER = new ClassShape(CRAFTER)
            .method("pushJob", PUSH, Need.readsOnly(CRAFTER, "threads", "cluster"))
            .method("usedThread", "()I", Need.reads(CRAFTER, "threads"), Need.calls(THREAD, "getCurrentPattern", null),
                    Need.calls(THREAD, "getInternalInventory", null),
                    Need.calls("appeng/api/inventories/InternalInventory", "isEmpty", "()Z"))
            .method("onChangeInventory", "(Lappeng/api/inventories/InternalInventory;I)V",
                    Need.calls(THREAD, "getInternalInventory", null), Need.calls(THREAD, "recalculatePlan", "()V"))
            .absent("saveChanges", "()V");
    /** The thread's job: plan, side, {@code forcePlan}, fill, wake, save; its change event sets {@code reboot}. */
    private static final ClassShape PRE_THREAD = new ClassShape(THREAD)
            .field("myPattern", "Lnet/minecraft/world/item/ItemStack;")
            .field("gridInv", "L" + INVENTORY + ";")
            .field("myPlan", PLAN)
            .field("forcePlan", "Z")
            .field("pushDirection", "Lnet/minecraft/core/Direction;")
            .field("reboot", "Z")
            .method("acceptJob", ACCEPT, Need.reads(THREAD, "gridInv"), Need.calls(INVENTORY, "isEmpty", "()Z"),
                    Need.stores("forcePlan", Opcodes.ICONST_1), Need.writes(THREAD, "myPlan"),
                    Need.writes(THREAD, "pushDirection"), Need.before(FILLS, Need.calls(THREAD, "updateSleepiness", "()V")),
                    Need.calls(THREAD, "saveChanges", "()V"))
            .method("fillGrid", FILL, Need.calls(INVENTORY, "setItemDirect", null))
            .method("recalculatePlan", "()V", Need.before(Need.stores("reboot", Opcodes.ICONST_1),
                    Need.reads(THREAD, "forcePlan")))
            .method("updateSleepiness", "()V", Need.calls(THREAD, "hasMats", "()Z"), Need.calls(THREAD, "canPush", "()Z"),
                    Need.writes(THREAD, "isAwake"))
            .method("getInternalInventory", "()Lappeng/api/inventories/InternalInventory;", Need.reads(THREAD, "gridInv"))
            .method("getCurrentPattern", "()" + PLAN, Need.reads(THREAD, "myPlan"))
            .method("saveChanges", "()V", Need.calls("appeng/blockentity/AEBaseBlockEntity", "saveChanges", "()V"));
    private static final ClassShape PRE_MATRIX_THREAD = new ClassShape(MATRIX_THREAD)
            .parent(THREAD)
            .method("hasMats", "()Z", Need.calls(INVENTORY, "isEmpty", "()Z"))
            .absent("acceptJob", ACCEPT)
            .absent("fillGrid", FILL)
            .absent("recalculatePlan", "()V")
            .absent("updateSleepiness", "()V")
            .absent("saveChanges", "()V")
            .absent("getInternalInventory", "()Lappeng/api/inventories/InternalInventory;")
            .absent("canPush", "()Z");
    /** A slot set directly reports one change; the host hears it once, not again while it is being reported. */
    private static final ClassShape PRE_INVENTORY = new ClassShape(INVENTORY)
            .field("stacks", "Lnet/minecraft/core/NonNullList;")
            .field("notifyingChanges", "Z")
            .method("setItemDirect", "(ILnet/minecraft/world/item/ItemStack;)V", Need.reads(INVENTORY, "stacks"),
                    Need.calls(INVENTORY, "notifyContentsChanged", "(I)V"))
            .method("notifyContentsChanged", "(I)V", Need.calls(INVENTORY, "onContentsChanged", "(I)V"))
            .method("onContentsChanged", "(I)V", Need.calls(INVENTORY, "eventsEnabled", "()Z"),
                    Need.reads(INVENTORY, "notifyingChanges"), Need.stores("notifyingChanges", Opcodes.ICONST_1),
                    Need.calls("appeng/util/inv/InternalInventoryHost", "onChangeInventory", null),
                    Need.stores("notifyingChanges", Opcodes.ICONST_0))
            .method("eventsEnabled", "()Z")
            .absent("isEmpty", "()Z");
    /** 1.4.2 and like it: no thread class of the matrix's own, and {@code usedThread} by grid stack alone. */
    private static final ClassShape EARLY_CRAFTER = new ClassShape(CRAFTER)
            .method("pushJob", PUSH, Need.readsOnly(CRAFTER, "threads", "cluster"))
            .method("usedThread", "()I", Need.reads(CRAFTER, "threads"), Need.callsOnly(THREAD, "getInternalInventory"),
                    Need.calls("appeng/api/inventories/InternalInventory", "isEmpty", "()Z"))
            .method("onChangeInventory", "(Lappeng/api/inventories/InternalInventory;I)V",
                    Need.calls(THREAD, "getInternalInventory", null), Need.calls(THREAD, "recalculatePlan", "()V"))
            .method("<init>", "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
                    Need.creates(THREAD))
            .absent("saveChanges", "()V");
    static final List<ClassShape> EARLY_BATCH = List.of(PATTERN_PUSH, CLUSTER_PUSH, CRAFTER_PUSH, THREAD_FILL,
            PRE_BASE, PRE_FUNCTION, PRE_CLUSTER, EARLY_CRAFTER, PRE_THREAD, PRE_INVENTORY,
            ShapeChecks.Common.SAVE_ONCE);
    private static final List<ClassShape> PRE_CACHE = List.of(PATTERN_PUSH, CLUSTER_PUSH, CRAFTER_PUSH, THREAD_FILL,
            PRE_BASE, PRE_FUNCTION, PRE_CLUSTER, PRE_CRAFTER, PRE_THREAD, PRE_MATRIX_THREAD, PRE_INVENTORY,
            ShapeChecks.Common.SAVE_ONCE);
    /** The cached fill: the LRU's result without the inputs, else (or for substitutes) the thread's own fill. */
    private static final ClassShape NATIVE_MATRIX_THREAD = new ClassShape(MATRIX_THREAD)
            .parent(THREAD)
            .field("LRU", "L" + LRU + ";")
            .method("fillGrid", FILL, Need.readsStatic(MATRIX_THREAD, "LRU"), Need.calls(LRU, "get", null),
                    Need.calls(MATRIX_THREAD, "fillGridFromArray", null), FILLS,
                    Need.reads("appeng/crafting/pattern/AECraftingPattern", "canSubstitute"), Need.callsNone(COUNTER))
            .method("fillGridFromArray", "(L" + MATRIX_THREAD + "$SearchResult;)V", Need.callsNone(COUNTER))
            .method("makeResult", "([L" + COUNTER + ";Lappeng/crafting/pattern/AECraftingPattern;)L" + MATRIX_THREAD
                    + "$SearchResult;", FILLS);
    private static final ClassShape NATIVE_LRU = new ClassShape(LRU)
            .method("get", "(Ljava/lang/Object;)Ljava/lang/Object;")
            .method("put", "(Ljava/lang/Object;Ljava/lang/Object;)V");
    private static final List<ClassShape> NATIVE = List.of(PATTERN_PUSH, CLUSTER_PUSH, CRAFTER_PUSH, THREAD_FILL,
            NATIVE_MATRIX_THREAD, NATIVE_LRU);
    /** AE2's counter: a variant table per primary key in {@code lists}, unlinked once empty. */
    private static final ClassShape KEY_COUNTER = new ClassShape(COUNTER)
            .field("lists", "Lit/unimi/dsi/fastutil/objects/Reference2ObjectMap;")
            .method("getSubIndex", "(Lappeng/api/stacks/AEKey;)L" + VARIANTS + ";", Need.reads(COUNTER, "lists"),
                    Need.calls(null, "computeIfAbsent", null))
            .method("set", "(Lappeng/api/stacks/AEKey;J)V", Need.calls(COUNTER, "getSubIndex", null),
                    Need.calls(VARIANTS, "set", null))
            .method("add", "(Lappeng/api/stacks/AEKey;J)V", Need.calls(COUNTER, "getSubIndex", null),
                    Need.calls(VARIANTS, "add", null))
            .method("removeZeros", "()V", Need.reads(COUNTER, "lists"), Need.calls(VARIANTS, "removeZeros", "()V"),
                    Need.calls(VARIANTS, "isEmpty", "()Z"), Need.calls(null, "remove", "()V"))
            .any("creates an unordered table", Need.creates(VARIANTS + "$UnorderedVariantMap"));
    private static final ClassShape VARIANT_COUNTER = new ClassShape(VARIANTS)
            .method("set", "(Lappeng/api/stacks/AEKey;J)V")
            .method("add", "(Lappeng/api/stacks/AEKey;J)V")
            .method("removeZeros", "()V")
            .method("isEmpty", "()Z");
    private static final ClassShape UNORDERED = new ClassShape(VARIANTS + "$UnorderedVariantMap")
            .method("<init>", "()V", Need.writes(VARIANTS + "$UnorderedVariantMap", "records"))
            .method("getRecords", "()Lappeng/api/stacks/AEKey2LongMap;");
    private static final List<ClassShape> INPUTS = List.of(PATTERN_PUSH, CLUSTER_PUSH, CRAFTER_PUSH, THREAD_FILL,
            new ClassShape(MATRIX_THREAD).parent(THREAD).absent("acceptJob", ACCEPT).absent("fillGrid", FILL),
            KEY_COUNTER, VARIANT_COUNTER, UNORDERED);
    static final List<ClassShape> EARLY_INPUTS = List.of(PATTERN_PUSH, CLUSTER_PUSH, CRAFTER_PUSH, THREAD_FILL,
            EARLY_CRAFTER, KEY_COUNTER, VARIANT_COUNTER, UNORDERED);
    /** The mixins of the pre-cache batch: they apply together or not at all. */
    static final List<String> PRE_CACHE_MIXINS =
            List.of("MatrixBatchMixin", "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin");

    private MatrixShapes() {
    }

    static List<ClassShape> of(String mixin) {
        if (PRE_CACHE_MIXINS.contains(mixin)) {
            return PRE_CACHE;
        }
        return switch (mixin) {
            case "MatrixNativeBatchMixin" -> NATIVE;
            case "MatrixInputsMixin" -> INPUTS;
            default -> MachineShapes.of(mixin);
        };
    }
}
