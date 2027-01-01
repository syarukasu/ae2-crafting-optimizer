package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.List;
import org.objectweb.asm.Opcodes;

/**
 * Structural checks of the Mekanism and GTCEu integrations (see {@link ClassShape}). Only mod-owned names are
 * checked, never a Minecraft member, so a production jar (SRG names) and a development jar (official names) of the
 * same build qualify alike. Audited against Mekanism 1.20.1-10.4.16.80 and GTCEu 1.20.1-7.5.3.
 */
final class IndustrialShapes {
    private static final String DIRECTION = "Lnet/minecraft/core/Direction;";
    private static final String SIDE = "Lmekanism/api/RelativeSide;";
    private static final String SIDES = "mekanism/api/RelativeSide";
    private static final String MAP = "java/util/Map";
    private static final String TILE_CONFIG = "mekanism/common/tile/component/TileComponentConfig";
    private static final String CONFIG_INFO = "mekanism/common/tile/component/config/ConfigInfo";
    private static final String DATA_TYPE = "Lmekanism/common/tile/component/config/DataType;";
    private static final String TRANSMISSION = "Lmekanism/common/lib/transmitter/TransmissionType;";
    private static final String BASIC = "mekanism/common/capabilities/holder/BasicHolder";
    private static final String CONFIG_HOLDER = "mekanism/common/capabilities/holder/ConfigHolder";
    private static final String FROM_DIRECTIONS = "(" + DIRECTION + DIRECTION + ")" + SIDE;
    private static final String SIDED = "mekanism/api/inventory/ISidedItemHandler";
    private static final String SLOT = "mekanism/common/inventory/slot/BasicInventorySlot";
    private static final String CONTAINS = "(Ljava/lang/Object;)Z";
    private static final String HANDLERS = "com/gregtechceu/gtceu/api/machine/trait/RecipeHandlerList";
    private static final String CAPABILITY = "com/gregtechceu/gtceu/api/capability/recipe/RecipeCapability";
    private static final String LEVEL = "()Lnet/minecraft/world/level/Level;";
    private static final String POS = "()Lnet/minecraft/core/BlockPos;";

    /** Relative sides: pure functions of the facing, so one table of the 36 orientations serves every machine. */
    private static final ClassShape MEK_FACES = new ClassShape(SIDES)
            .method("fromDirections", FROM_DIRECTIONS, Need.pure())
            .method("getDirection", "(" + DIRECTION + ")" + DIRECTION, Need.pure());
    /** The side configuration changes through {@code sideChanged} and {@code read}, both hooked. */
    private static final ClassShape MEK_CONFIG = new ClassShape(TILE_CONFIG)
            .field("tile", "Lmekanism/common/tile/base/TileEntityMekanism;")
            .method("sideChanged", "(" + TRANSMISSION + SIDE + ")V")
            .method("read", "(Lnet/minecraft/nbt/CompoundTag;)V")
            .method("getTransmissions", "()Ljava/util/List;")
            .method("getConfig", "(" + TRANSMISSION + ")L" + CONFIG_INFO + ";");
    private static final ClassShape MEK_DATA = new ClassShape(CONFIG_INFO)
            .method("getDataType", "(" + SIDE + ")" + DATA_TYPE, Need.reads(CONFIG_INFO, "sideConfig"), Need.pure());
    /** {@code getSlots(side)}: the slots its directional map holds for the side relative to the facing. */
    private static final ClassShape MEK_BASIC = new ClassShape(BASIC)
            .field("directionalSlots", "Ljava/util/Map;")
            .field("facingSupplier", "Ljava/util/function/Supplier;")
            .method("getSlots", "(" + DIRECTION + ")Ljava/util/List;", Need.reads(BASIC, "directionalSlots"),
                    Need.reads(BASIC, "facingSupplier"), Need.calls(SIDES, "fromDirections", FROM_DIRECTIONS),
                    Need.calls(MAP, "get", null), Need.pure())
            .method("addSlotInternal", "(Ljava/lang/Object;[" + SIDE + ")V", Need.reads(BASIC, "directionalSlots"))
            .confine("changes directionalSlots", Need.changes(BASIC, "directionalSlots", MAP, "java/util/List"),
                    "addSlotInternal", "<init>");
    /** {@code getSlotInfo}: the facing check clears the cache, then one {@code containsKey} answers from it. */
    private static final ClassShape MEK_CACHE = new ClassShape(CONFIG_HOLDER)
            .field("cachedSlotInfo", "Ljava/util/Map;")
            .method("getSlotInfo", "(" + DIRECTION + ")Lmekanism/common/tile/component/config/slot/ISlotInfo;",
                    Need.reads(CONFIG_HOLDER, "cachedSlotInfo"), Need.once(Need.calls(MAP, "containsKey", CONTAINS)),
                    Need.before(Need.calls(MAP, "clear", "()V"), Need.calls(MAP, "containsKey", CONTAINS)),
                    Need.calls(MAP, "get", null), Need.calls(MAP, "put", null));
    /** An item into a slot of a face: the handler passes it to the machine unless the face is closed. */
    private static final ClassShape MEK_PROXY = new ClassShape("mekanism/common/capabilities/proxy/ProxyItemHandler")
            .field("inventory", "L" + SIDED + ";")
            .method("insertItem", null, Need.calls(SIDED, "insertItem", null),
                    Need.calls("java/util/function/BooleanSupplier", "getAsBoolean", "()Z"));
    private static final ClassShape MEK_CLOSED = new ClassShape("mekanism/common/capabilities/proxy/ProxyHandler")
            .field("side", DIRECTION)
            .field("readOnly", "Z")
            .field("readOnlyInsert", "Ljava/util/function/BooleanSupplier;");
    /** The machine gives it to the slot of that number among the face's. */
    private static final ClassShape MEK_INVENTORY = new ClassShape("mekanism/api/inventory/IMekanismInventory")
            .method("getInventorySlots", "(" + DIRECTION + ")Ljava/util/List;")
            .method("insertItem", null, Need.calls("mekanism/api/inventory/IInventorySlot", "insertItem", null));
    /** The slot takes what its two checks let in up to its limit, and tells of it; so does a change of its count. */
    private static final ClassShape MEK_SLOT = new ClassShape(SLOT)
            .method("insertItem", null, Need.calls(SLOT, "isItemValid", null), Need.calls(SLOT, "getLimit", null),
                    Need.calls(SLOT, "getCount", "()I"), Need.calls("java/util/function/BiPredicate", "test", null),
                    Need.calls(SLOT, "onContentsChanged", "()V"))
            .method("isItemValidForInsertion", null, Need.calls("java/util/function/Predicate", "test", null),
                    Need.calls("java/util/function/BiPredicate", "test", null))
            .method("setStackSize", null, Need.calls(SLOT, "getLimit", null), Need.calls(SLOT, "onContentsChanged", "()V"));
    private static final String FLUID_TANK = "mekanism/common/capabilities/fluid/BasicFluidTank";
    private static final String CHEMICAL_TANK = "mekanism/api/chemical/BasicChemicalTank";
    private static final String MERGED = "mekanism/api/chemical/merged/ChemicalTankWrapper";
    private static final String TILE = "mekanism/common/tile/base/TileEntityMekanism";
    /** Every method that changes what a slot or a tank holds tells of it there; the machine hears of it, and of its upgrades. */
    private static final List<ClassShape> MEK_CONTENTS = List.of(MEK_SLOT,
            new ClassShape(FLUID_TANK).method("onContentsChanged", "()V").method("setStackSize", null, tells(FLUID_TANK))
                    .method("growStack", null).method("insert", null).method("extract", null),
            new ClassShape(CHEMICAL_TANK).method("onContentsChanged", "()V").method("setStackSize", null, tells(CHEMICAL_TANK))
                    .method("insert", null),
            new ClassShape(MERGED).field("internal", "Lmekanism/api/chemical/IChemicalTank;")
                    .method("insert", null, Need.reads(MERGED, "internal")).method("getNeeded", "()J", Need.reads(MERGED, "internal")),
            new ClassShape(TILE).method("onContentsChanged", "()V").method("recalculateUpgrades", "(Lmekanism/api/Upgrade;)V"));
    private static final String CACHES = "mekanism/common/recipe/lookup/cache/";
    private static final String ABSTRACT = CACHES + "AbstractInputRecipeCache";
    private static final String TABLE = "Ljava/lang/Object;Ljava/util/function/Function;L" + CACHES + "type/IInputCache;Ljava/util/Set;";
    /** Whether recipes take inputs together goes by the recipes in the cache's tables, which every cache clears there. */
    private static final List<ClassShape> MEK_ANSWERS = List.of(
            new ClassShape(ABSTRACT).method("clear", "()V")
                    .method("containsInput", "(Lnet/minecraft/world/level/Level;" + TABLE + ")Z")
                    .method("containsPairing", "(Lnet/minecraft/world/level/Level;" + TABLE + TABLE + ")Z"),
            clears("SingleInputRecipeCache"), clears("DoubleInputRecipeCache"),
            clears("TripleInputRecipeCache")
                    .method("containsGrouping", "(Lnet/minecraft/world/level/Level;" + TABLE + TABLE + TABLE + ")Z"));
    /** Supported types: NONE plus the slot info keys; sides: those whose data type is the one asked for. */
    private static final ClassShape MEK_OUTPUTS = new ClassShape(CONFIG_INFO)
            .field("slotInfo", "Ljava/util/Map;")
            .field("sideConfig", "Ljava/util/Map;")
            .field("facingSupplier", "Ljava/util/function/Supplier;")
            .method("getSupportedDataTypes", "()Ljava/util/Set;", Need.calls("java/util/EnumSet", "of", null),
                    Need.reads(CONFIG_INFO, "slotInfo"), Need.calls(MAP, "keySet", null))
            .method("getSidesForData", "(" + DATA_TYPE + ")Ljava/util/Set;",
                    Need.calls(CONFIG_INFO, "getSides", "(Ljava/util/function/Predicate;)Ljava/util/Set;"))
            .method("lambda$getSidesForData$*", "(" + DATA_TYPE + DATA_TYPE + ")Z", Need.opcode(Opcodes.IF_ACMPNE))
            .method("getSides", "(Ljava/util/function/Predicate;)Ljava/util/Set;",
                    Need.reads(CONFIG_INFO, "facingSupplier"), Need.reads(CONFIG_INFO, "sideConfig"),
                    Need.calls(SIDES, "getDirection", null), Need.calls("java/util/EnumSet", "noneOf", null),
                    Need.calls("java/util/Collections", "emptySet", null))
            .method("addSlotInfo", "(" + DATA_TYPE + "Lmekanism/common/tile/component/config/slot/ISlotInfo;)V",
                    Need.calls(MAP, "put", null))
            .confine("changes slotInfo", Need.changes(CONFIG_INFO, "slotInfo", MAP), "addSlotInfo", "<init>");
    /** Facing changes go through these setters, both hooked; the shadowed level getter exists. */
    private static final ClassShape GT_MACHINE = new ClassShape("com/gregtechceu/gtceu/api/machine/MetaMachine")
            .method("getLevel", LEVEL)
            .method("getPos", POS)
            .method("setFrontFacing", "(" + DIRECTION + ")V")
            .method("setUpwardsFacing", "(" + DIRECTION + ")V");
    private static final ClassShape GT_COVER = new ClassShape("com/gregtechceu/gtceu/api/machine/MachineCoverContainer")
            .method("getLevel", LEVEL)
            .method("getPos", POS)
            .method("setCoverAtSide", "(Lcom/gregtechceu/gtceu/api/cover/CoverBehavior;" + DIRECTION + ")V",
                    Need.writes("com/gregtechceu/gtceu/api/machine/MachineCoverContainer", null));
    /** Whether any capability of the list bypasses distinct inputs, asked of each key of the handler map. */
    private static final ClassShape GT_DISTINCT = new ClassShape(HANDLERS)
            .field("handlerMap", "Ljava/util/Map;")
            .method("getHandlerMap", "()Ljava/util/Map;", Need.reads(HANDLERS, "handlerMap"))
            .method("getCapabilities", "()Ljava/util/Set;", Need.calls(HANDLERS, "getHandlerMap", "()Ljava/util/Map;"),
                    Need.calls(MAP, "keySet", null))
            .method("doesCapabilityBypassDistinct", "()Z", Need.calls(HANDLERS, "getCapabilities", "()Ljava/util/Set;"),
                    Need.calls(CAPABILITY, "shouldBypassDistinct", "()Z"));
    private static final ClassShape GT_BASE_RULE = new ClassShape(CAPABILITY)
            .method("shouldBypassDistinct", "()Z", Need.constant());
    private static final List<ClassShape> GT_RULES = List.of(GT_DISTINCT, GT_BASE_RULE, rule("ItemRecipeCapability"),
            rule("FluidRecipeCapability"), rule("EURecipeCapability"));

    private static final String TANK = "com/gregtechceu/gtceu/api/transfer/fluid/CustomFluidTank";
    private static final String IO = "com/gregtechceu/gtceu/api/capability/recipe/IO";
    private static final String PROVIDER = "appeng/helpers/patternprovider/PatternProviderLogic";
    private static final String INPUTS = "[Lappeng/api/stacks/KeyCounter;)Z";
    /** A recipe drains every tank in turn; a push asks the adapter once and then gives it every input. */
    private static final List<ClassShape> GT_SPLIT = List.of(
            new ClassShape("com/gregtechceu/gtceu/api/machine/trait/NotifiableFluidTank")
                    .method("getStorages", "()[L" + TANK + ";")
                    .method("handleRecipeInner", "(L" + IO + ";Lcom/gregtechceu/gtceu/api/recipe/GTRecipe;Ljava/util/List;Z)"
                            + "Ljava/util/List;", Need.calls(TANK, "drain", null)),
            new ClassShape("com/gregtechceu/gtceu/api/machine/MetaMachine")
                    .method("getTraits", "()Ljava/util/List;")
                    .method("getCoverContainer", "()Lcom/gregtechceu/gtceu/api/machine/MachineCoverContainer;")
                    .method("getFluidHandlerCap", "(" + DIRECTION + "Z)"
                            + "Lcom/gregtechceu/gtceu/api/transfer/fluid/IFluidHandlerModifiable;"),
            new ClassShape("com/gregtechceu/gtceu/api/misc/IOFluidHandlerList").method("getIo", "()L" + IO + ";"),
            new ClassShape(PROVIDER)
                    .field("host", "Lappeng/helpers/patternprovider/PatternProviderLogicHost;")
                    .method("findAdapter", "(" + DIRECTION + ")Lappeng/helpers/patternprovider/PatternProviderTarget;")
                    .method("adapterAcceptsAll", "(Lappeng/helpers/patternprovider/PatternProviderTarget;" + INPUTS)
                    .method("pushPattern", "(Lappeng/api/crafting/IPatternDetails;" + INPUTS,
                            Need.calls(PROVIDER, "findAdapter", null), Need.calls(PROVIDER, "adapterAcceptsAll", null)));

    private static final String BUFFER = "com/gregtechceu/gtceu/integration/ae2/machine/MEPatternBufferPartMachine";
    private static final String BUFFER_SLOT = BUFFER + "$InternalSlot";
    private static final String MAPS = "it/unimi/dsi/fastutil/objects/Object2LongOpen";
    /** A push asks whether the pattern is the buffer's, then hands it to its slot, which adds each input to its amounts. */
    private static final List<ClassShape> GT_BUFFER = List.of(buffer(new ClassShape(BUFFER)
                    .method("pushPattern", "(Lappeng/api/crafting/IPatternDetails;" + INPUTS).method("isBusy", "()Z")),
            new ClassShape(BUFFER_SLOT)
                    .field("itemInventory", "L" + MAPS + "CustomHashMap;")
                    .field("fluidInventory", "L" + MAPS + "HashMap;")
                    .method("pushPattern", "(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)V", Need.pure(),
                            Need.once(Need.calls("appeng/api/crafting/IPatternDetails", "pushInputsToExternalInventory", null)),
                            Need.callsAmong("pushInputsToExternalInventory", "onContentsChanged"))
                    .method("add", "(Lappeng/api/stacks/AEKey;J)V", Need.pure(),
                            Need.calls("appeng/api/stacks/AEItemKey", "toStack", "()Lnet/minecraft/world/item/ItemStack;"),
                            Need.calls("appeng/api/stacks/AEFluidKey", "toStack", "(I)Lnet/minecraftforge/fluids/FluidStack;"),
                            Need.once(Need.calls(MAPS + "CustomHashMap", "addTo", null)),
                            Need.once(Need.calls(MAPS + "HashMap", "addTo", null)), Need.callsAmong("toStack", "addTo"))
                    .method("onContentsChanged", "()V", Need.callsAmong("run")));

    private IndustrialShapes() {
    }

    /** {@code shape} of a buffer: where it has a push of its own, that only asks and hands on, and it is never busy. */
    static ClassShape buffer(ClassShape shape) {
        return shape
                .optional("pushPattern", "(Lappeng/api/crafting/IPatternDetails;" + INPUTS, Need.pure(),
                        Need.once(Need.calls(BUFFER_SLOT, "pushPattern", null)), Need.callsAmong("isFormed", "getMainNode",
                                "isActive", "containsKey", "checkInput", "get", "pushPattern"))
                .optional("isBusy", "()Z", Need.constant());
    }

    private static ClassShape clears(String cache) {
        return new ClassShape(CACHES + cache).method("clear", "()V", Need.calls(ABSTRACT, "clear", "()V"));
    }

    private static Need tells(String container) {
        return Need.calls(container, "onContentsChanged", "()V");
    }

    /** A built-in capability: its answer is a constant, its own or the base class's. */
    private static ClassShape rule(String name) {
        return new ClassShape("com/gregtechceu/gtceu/api/capability/recipe/" + name)
                .optional("shouldBypassDistinct", "()Z", Need.constant());
    }

    static List<ClassShape> of(String mixin) {
        return switch (mixin) {
            case "MekanismConfigGenMixin" -> List.of(MEK_CONFIG, MEK_DATA, MEK_FACES);
            case "MekSlotsMixin" -> List.of(MEK_BASIC, MEK_FACES);
            case "MekConfigSlotsMixin" -> List.of(MEK_CACHE);
            case "MekProxySlotsMixin" -> List.of(MEK_PROXY, MEK_CLOSED, MEK_INVENTORY, MEK_SLOT);
            case "MekContentsMixin", "MekMergedContentsMixin", "MekUpgradesMixin" -> MEK_CONTENTS;
            case "MekAnswersMixin", "MekGroupAnswersMixin" -> MEK_ANSWERS;
            case "MekOutputsMixin" -> List.of(MEK_OUTPUTS, MEK_FACES);
            case "GtMachineGenMixin", "GtCoverGenMixin" -> List.of(GT_COVER, GT_MACHINE);
            case "GtCapabilitiesMixin" -> GT_RULES;
            case "GtSplitTanksMixin" -> GT_SPLIT;
            case "GtBufferMixin", "GtBufferSlotMixin" -> GT_BUFFER;
            default -> MekanismShapes.of(mixin);
        };
    }

    /**
     * Structural checks of the LDLib sync skip ({@code LdlibSync}) and the ApoEx tile context ({@code TileContext});
     * see {@link ClassShape}. Audited against LDLib 1.0.40.b and 1.0.50; ApoEx's classes are checked by what the mixin
     * and {@code TileContext} rely on alone (a plain thread-local field set up once, used by ApoEx's tick hooks).
     */
    static final class Sync {
        private static final String PAYLOAD = "com/lowdragmc/lowdraglib/networking/s2c/SPacketManagedPayload";
        private static final String SYNCED = "com/lowdragmc/lowdraglib/syncdata/blockentity/IAutoSyncBlockEntity";
        private static final String REF = "com/lowdragmc/lowdraglib/syncdata/managed/IRef";
        private static final String MANAGED = "com/lowdragmc/lowdraglib/syncdata/managed/ManagedRef";
        private static final String NETWORKING = "com/lowdragmc/lowdraglib/networking/forge/Networking";
        private static final String TAG = "Lnet/minecraft/nbt/CompoundTag;";
        private static final String OF = "(L" + SYNCED + ";Z)L" + PAYLOAD + ";";
        private static final String NEW_PAYLOAD = "(Lnet/minecraft/world/level/block/entity/BlockEntityType;"
                + "Lnet/minecraft/core/BlockPos;Ljava/util/BitSet;[Lcom/lowdragmc/lowdraglib/syncdata/payload/ITypedPayload;"
                + TAG + ")V";
        private static final String TO_CHUNK = "(Lcom/lowdragmc/lowdraglib/networking/IPacket;"
                + "Lnet/minecraft/world/level/chunk/LevelChunk;)V";
        private static final String CONTEXT = "com/youtyan/apoex/util/ApoExContext";
        private static final Need BUILDS = Need.calls(PAYLOAD, "of", OF);
        private static final Need SENDS = Need.calls("com/lowdragmc/lowdraglib/networking/INetworking",
                "sendToTrackingChunk", TO_CHUNK);

        /** {@code of(entity, force)} clears each dirty field's flag as it reads it and builds the payload. */
        private static final ClassShape LDLIB_PAYLOAD = new ClassShape(PAYLOAD)
                .method("<init>", NEW_PAYLOAD)
                .method("of", OF, Need.calls(SYNCED, "getRootStorage", null),
                        Need.calls("com/lowdragmc/lowdraglib/syncdata/IManagedStorage", "getSyncFields", null),
                        Need.calls(REF, "isSyncDirty", "()Z"), Need.calls(REF, "clearSyncDirty", "()V"),
                        Need.calls(SYNCED, "writeCustomSyncData", "(" + TAG + ")V"),
                        Need.calls(SYNCED, "getBlockEntityType", null), Need.calls(SYNCED, "getCurrentPos", null),
                        Need.calls(PAYLOAD, "<init>", NEW_PAYLOAD))
                .method("encode", "(Lnet/minecraft/network/FriendlyByteBuf;)V");
        /** The callers with {@code force = false} send the payload to the chunk's trackers at once. */
        private static final ClassShape LDLIB_ASYNC = new ClassShape(
                "com/lowdragmc/lowdraglib/syncdata/blockentity/IAsyncAutoSyncBlockEntity")
                .method("asyncTick", "(J)V")
                .any("sends a payload to the chunk's trackers", BUILDS, SENDS);
        private static final ClassShape LDLIB_SYNC = new ClassShape(SYNCED)
                .method("syncNow", "(Z)V", BUILDS, SENDS)
                .method("defaultServerTick", "()V", BUILDS, SENDS)
                .method("writeCustomSyncData", "(" + TAG + ")V", Need.empty());
        /** A chunk's new tracker gets every sync field ({@code of(entity, true)}) in the block entity's update tag. */
        private static final ClassShape LDLIB_UPDATE_TAG = new ClassShape("com/lowdragmc/lowdraglib/core/mixins/BlockEntityMixin")
                .method("injectGetUpdateTag", "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V",
                        BUILDS, Need.calls(PAYLOAD, "serializeNBT", null));
        private static final ClassShape LDLIB_FLAGS = new ClassShape(REF)
                .method("isSyncDirty", "()Z")
                .method("clearSyncDirty", "()V");
        private static final ClassShape LDLIB_REF = new ClassShape(MANAGED)
                .method("isSyncDirty", "()Z", Need.reads(MANAGED, "isSyncDirty"))
                .method("clearSyncDirty", "()V", Need.stores("isSyncDirty", Opcodes.ICONST_0))
                .method("markAsDirty", "()V", Need.stores("isSyncDirty", Opcodes.ICONST_1));
        /** Forge's tracking-chunk target, LDLib's only use of it here. */
        private static final ClassShape LDLIB_TRACKING = new ClassShape(NETWORKING)
                .method("sendToTrackingChunk", TO_CHUNK,
                        Need.readsStatic("net/minecraftforge/network/PacketDistributor", "TRACKING_CHUNK"),
                        Need.calls(NETWORKING, "send", null));
        /** A plain thread-local created once by the static initializer and never replaced. */
        private static final ClassShape APO_LOCAL = new ClassShape(CONTEXT)
                .field("MEKANISM_TILE", "Ljava/lang/ThreadLocal;")
                .method("<clinit>", "()V", Need.creates("java/lang/ThreadLocal"),
                        Need.writesStatic(CONTEXT, "MEKANISM_TILE"))
                .confine("replaces MEKANISM_TILE", Need.writesStatic(CONTEXT, "MEKANISM_TILE"), "<clinit>");
        /** ApoEx's Mekanism tick hooks, which set and clear the context around a tile's tick. */
        private static final ClassShape APO_CALLER = new ClassShape(
                "com/youtyan/apoex/mixin/mekanism/tile/MixinTileEntityMekanism")
                .method("apoex_tickServer", null, Need.uses(CONTEXT))
                .method("apoex_tickServerTail", null, Need.uses(CONTEXT));

        private Sync() {
        }

        static List<ClassShape> of(String mixin) {
            return switch (mixin) {
                case "LdlibPayloadMixin" ->
                        List.of(LDLIB_PAYLOAD, LDLIB_ASYNC, LDLIB_SYNC, LDLIB_UPDATE_TAG, LDLIB_FLAGS, LDLIB_REF);
                case "LdlibTrackingSendMixin" -> List.of(LDLIB_TRACKING);
                case "ApoExTileContextMixin" -> List.of(APO_LOCAL, APO_CALLER);
                default -> MatrixShapes.of(mixin);
            };
        }
    }
}
