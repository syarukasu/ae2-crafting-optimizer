package com.syaru.ae2craftingoptimizer.compat;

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

    private IndustrialShapes() {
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
            case "MekOutputsMixin" -> List.of(MEK_OUTPUTS, MEK_FACES);
            case "GtMachineGenMixin", "GtCoverGenMixin" -> List.of(GT_COVER, GT_MACHINE);
            case "GtCapabilitiesMixin" -> GT_RULES;
            default -> MekanismShapes.of(mixin);
        };
    }
}
