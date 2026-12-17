package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;
import org.objectweb.asm.Opcodes;

/**
 * Structural checks of the LDLib sync skip ({@link LdlibSync}) and the ApoEx tile context ({@link TileContext}); see
 * {@link ClassShape}. Audited against LDLib 1.0.40.b and 1.0.50; ApoEx's classes are checked by what the mixin and
 * {@code TileContext} rely on alone (a plain thread-local field set up once, used by ApoEx's tick hooks).
 */
final class SyncShapes {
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

    private SyncShapes() {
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
