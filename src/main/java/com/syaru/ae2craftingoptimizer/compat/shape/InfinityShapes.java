package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.List;

/**
 * Structural checks of the ExtendedAE Plus infinity cell hooks ({@link ClassShape}). Three builds keep the cell rows
 * differently, and each has its own mixins, applied together or not at all ({@link CompatOptions}):
 * <ul>
 *   <li>Early ({@code InfinityEarlyCellTrackingMixin}, 1.5.1 to 1.5.3): each cell inventory holds its rows itself
 *       ({@code AEKey2AmountsMap}), filled from the table once and changed by its own insert and extract alone.</li>
 *   <li>Legacy ({@code InfinityCellTrackingMixin}, {@code InfinityStorageManagerGenMixin}, ExtendedAE Plus up to 1.6.2):
 *       one BigInteger map ({@code amounts}, no {@code longAmounts}); the cell reads its storage through
 *       {@code getCellStoredMap}, and the UUID table's {@code Map} changes only in {@code updateCell} and
 *       {@code removeCell} ({@code getOrCreateCell} creates through {@code updateCell}).</li>
 *   <li>Split ({@code InfinitySplitCellTrackingMixin}, {@code InfinitySplitStorageManagerGenMixin}, from 1.6.3): rows of up
 *       to 63 bits in {@code longAmounts}, larger ones in {@code bigAmounts} (no {@code amounts}); the cell keeps its UUID
 *       in {@code cellUuid}, written only by its constructor, {@code assignNewUUID} and {@code clearCellData}; the
 *       table ({@code Object2ObjectMap}) and its revision change only in {@code updateCell}, {@code removeCell} and
 *       {@code getOrCreateCell}.</li>
 * </ul>
 * The shapes exclude each other, so at most one set applies; any other build (a field renamed or retyped, a
 * constructor changed) matches none, and the cells keep ExtendedAE Plus's own listing. Audited against the
 * ExtendedAE Plus sources of 1.5.5 and 1.6.4, checked on the releases 1.5.1 to 1.6.4 ({@code GaLicn/ExtendedAE_Plus}).
 */
final class InfinityShapes {
    /** The pair of 1.5.x to 1.6.2. */
    static final List<String> LEGACY_MIXINS = List.of("InfinityCellTrackingMixin", "InfinityStorageManagerGenMixin");
    /** The one of 1.5.1 to 1.5.3. */
    static final List<String> EARLY_MIXINS = List.of("InfinityEarlyCellTrackingMixin");
    /** The pair from 1.6.3 on. */
    static final List<String> SPLIT_MIXINS =
            List.of("InfinitySplitCellTrackingMixin", "InfinitySplitStorageManagerGenMixin");
    private static final String ROOT = "com/extendedae_plus/";
    private static final String CELL = ROOT + "api/storage/InfinityBigIntegerCellInventory";
    private static final String DATA = ROOT + "util/storage/InfinityDataStorage";
    private static final String MANAGER = ROOT + "util/storage/InfinityStorageManager";
    private static final String COUNTER = "appeng/api/stacks/KeyCounter";
    private static final String OBJECTS = "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;";
    private static final String LONGS = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;";
    private static final String MOVE = "(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;"
            + "Lappeng/api/networking/security/IActionSource;)J";
    private static final String STORAGE = "()L" + DATA + ";";
    private static final String BY_UUID = "(Ljava/util/UUID;)L" + DATA + ";";
    private static final String UPDATE = "(Ljava/util/UUID;L" + DATA + ";)V";
    private static final String UUID = "()Ljava/util/UUID;";
    private static final Need LISTS = Need.calls(COUNTER, "get", "(Lappeng/api/stacks/AEKey;)J");
    private static final Need SATURATES = Need.calls(COUNTER, "set", "(Lappeng/api/stacks/AEKey;J)V");
    private static final Need ADDS = Need.calls(COUNTER, "add", "(Lappeng/api/stacks/AEKey;J)V");

    /**
     * The cell: storage lookup, listing from {@code getCellStoredMap}, moves, UUID changes. Its UUID is read off the
     * stack each time (1.5.5) or kept in a field the two UUID changes write (1.6.0 to 1.6.2).
     */
    private static final ClassShape LEGACY_CELL = new ClassShape(CELL)
            .field("self", "Lnet/minecraft/world/item/ItemStack;")
            .method("getExistingCellStorage", STORAGE, Need.calls(CELL, "getUUID", UUID),
                    Need.calls(MANAGER, "hasUUID", null), Need.calls(MANAGER, "getOrCreateCell", BY_UUID))
            .method("getUUID", UUID, Need.readsOnly(CELL, "self", "cellUuid"))
            .confine("writes cellUuid", Need.writes(CELL, "cellUuid"), "<init>", "assignNewUUID", "clearCellData")
            .method("getCellStoredMap", "()" + OBJECTS, Need.calls(CELL, "getExistingCellStorage", STORAGE),
                    Need.reads(DATA, "amounts"))
            .method("getAvailableStacks", "(L" + COUNTER + ";)V", Need.calls(CELL, "getCellStoredMap", null),
                    LISTS, SATURATES, ADDS)
            .method("insert", MOVE, Need.reads(DATA, "amounts"))
            .method("extract", MOVE, Need.calls(CELL, "getExistingCellStorage", STORAGE), Need.reads(DATA, "amounts"),
                    Need.calls(CELL, "clearCellData", "()V"))
            .method("clearCellData", "()V", Need.calls(MANAGER, "removeCell", null))
            .method("assignNewUUID", UUID);
    /** One BigInteger map, no split long map. */
    private static final ClassShape LEGACY_DATA = new ClassShape(DATA)
            .field("amounts", OBJECTS)
            .absent("longAmounts", LONGS);
    /** The UUID table: a {@code Map} changed only by {@code updateCell} and {@code removeCell}. */
    private static final ClassShape LEGACY_MANAGER = new ClassShape(MANAGER)
            .field("cells", "Ljava/util/Map;")
            .method("<init>", "()V")
            .method("<init>", "(Ljava/util/Map;)V")
            .method("updateCell", UPDATE)
            .method("removeCell", "(Ljava/util/UUID;)V")
            .method("getOrCreateCell", BY_UUID, Need.calls(MANAGER, "updateCell", UPDATE))
            .confine("changes cells", Need.changes(MANAGER, "cells", "java/util/Map"), "updateCell", "removeCell",
                    "<init>");
    private static final List<ClassShape> LEGACY = List.of(LEGACY_CELL, LEGACY_DATA, LEGACY_MANAGER);

    /** The cell: storage lookup by {@code cellUuid} and revision, listing of both maps, moves, UUID changes. */
    private static final ClassShape SPLIT_CELL = new ClassShape(CELL)
            .field("self", "Lnet/minecraft/world/item/ItemStack;")
            .field("cellUuid", "Ljava/util/UUID;")
            .method("getExistingCellStorage", STORAGE, Need.reads(CELL, "cellUuid"),
                    Need.calls(MANAGER, "getStorageRevision", "()J"), Need.calls(MANAGER, "getCell", BY_UUID))
            .method("getAvailableStacks", "(L" + COUNTER + ";)V", Need.calls(CELL, "getExistingCellStorage", STORAGE),
                    Need.reads(DATA, "longAmounts"), Need.reads(DATA, "bigAmounts"),
                    Need.calls(COUNTER, "isEmpty", "()Z"), LISTS, SATURATES, ADDS)
            .method("insert", MOVE, Need.calls(DATA, "insert", "(Lappeng/api/stacks/AEKey;J)V"))
            .method("extract", MOVE, Need.calls(CELL, "getExistingCellStorage", STORAGE),
                    Need.calls(DATA, "getExtractableAmount", "(Lappeng/api/stacks/AEKey;J)J"),
                    Need.calls(DATA, "extract", "(Lappeng/api/stacks/AEKey;JZ)J"),
                    Need.calls(CELL, "clearCellData", "()V"))
            .method("clearCellData", "()V", Need.calls(MANAGER, "removeCell", null), Need.writes(CELL, "cellUuid"))
            .method("assignNewUUID", UUID, Need.writes(CELL, "cellUuid"))
            .confine("writes cellUuid", Need.writes(CELL, "cellUuid"), "<init>", "assignNewUUID", "clearCellData");
    /** Two maps, no single BigInteger map; the rows change only by {@code insert} and {@code extract}. */
    private static final ClassShape SPLIT_DATA = new ClassShape(DATA)
            .field("longAmounts", LONGS)
            .field("bigAmounts", OBJECTS)
            .absent("amounts", OBJECTS)
            .method("getExtractableAmount", "(Lappeng/api/stacks/AEKey;J)J", Need.reads(DATA, "longAmounts"),
                    Need.reads(DATA, "bigAmounts"))
            .confine("changes longAmounts", Need.changes(DATA, "longAmounts", "it/unimi/dsi/fastutil/objects/Object2LongMap"),
                    "insert", "extract")
            .confine("changes bigAmounts", Need.changes(DATA, "bigAmounts", "it/unimi/dsi/fastutil/objects/Object2ObjectMap"),
                    "insert", "extract");
    /** The UUID table ({@code Object2ObjectMap}) and its revision: changed only by the three table writes. */
    private static final ClassShape SPLIT_MANAGER = new ClassShape(MANAGER)
            .field("cells", OBJECTS)
            .field("storageRevision", "J")
            .method("<init>", "()V")
            .method("<init>", "(" + OBJECTS + ")V")
            .method("updateCell", UPDATE)
            .method("removeCell", "(Ljava/util/UUID;)V")
            .method("getOrCreateCell", BY_UUID)
            .method("getCell", BY_UUID, Need.reads(MANAGER, "cells"))
            .method("getStorageRevision", "()J", Need.reads(MANAGER, "storageRevision"))
            .confine("changes cells", Need.changes(MANAGER, "cells", "it/unimi/dsi/fastutil/objects/Object2ObjectMap",
                    "java/util/Map"), "updateCell", "removeCell", "getOrCreateCell", "<init>")
            .confine("writes storageRevision", Need.writes(MANAGER, "storageRevision"), "updateCell", "removeCell",
                    "getOrCreateCell");
    private static final List<ClassShape> SPLIT = List.of(SPLIT_CELL, SPLIT_DATA, SPLIT_MANAGER);

    private static final String ROWS = "AEKey2AmountsMap";
    /** The cell holds its rows itself, read from the table once; only its own moves change them. */
    private static final ClassShape EARLY_CELL = new ClassShape(CELL)
            .field(ROWS, OBJECTS)
            .method("getCellStoredMap", "()" + OBJECTS, Need.reads(CELL, ROWS), Need.calls(CELL, "loadCellStoredMap", "()V"))
            .method("getAvailableStacks", "(L" + COUNTER + ";)V", Need.calls(CELL, "getCellStoredMap", null),
                    LISTS, SATURATES, ADDS)
            .method("insert", MOVE, Need.calls(CELL, "getCellStoredMap", null))
            .method("extract", MOVE, Need.calls(CELL, "getCellStoredMap", null))
            .absent("getExistingCellStorage", STORAGE)
            .confine("writes " + ROWS, Need.writes(CELL, ROWS), "<init>", "getCellStoredMap")
            .confine("changes " + ROWS, Need.changes(CELL, ROWS, "it/unimi/dsi/fastutil/objects/Object2ObjectMap",
                    "java/util/Map"), "loadCellStoredMap");
    /** The table keeps the rows as tags. */
    private static final ClassShape EARLY_DATA = new ClassShape(DATA)
            .field("keys", "Lnet/minecraft/nbt/ListTag;")
            .field("amounts", "Lnet/minecraft/nbt/ListTag;");
    private static final List<ClassShape> EARLY = List.of(EARLY_CELL, EARLY_DATA);

    private InfinityShapes() {
    }

    static List<ClassShape> of(String mixin) {
        if (LEGACY_MIXINS.contains(mixin)) {
            return LEGACY;
        }
        if (EARLY_MIXINS.contains(mixin)) {
            return EARLY;
        }
        return SPLIT_MIXINS.contains(mixin) ? SPLIT : IndustrialShapes.of(mixin);
    }
}
