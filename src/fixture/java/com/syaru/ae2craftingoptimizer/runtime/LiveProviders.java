package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.BigWorld.proxy;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeService;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.helpers.patternprovider.FixtureTargetCache;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.InWorldGridNode;
import appeng.util.ConfigManager;
import appeng.util.inv.AppEngInternalInventory;
import com.google.gson.internal.UnsafeAllocator;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import net.pedroksl.advanced_ae.common.logic.FixtureAdvTargetCache;

/** AE2's own pattern providers of a {@link LiveWorld}, each before one machine, and providers of other mods. */
final class LiveProviders {
    static final Direction SIDE = Direction.UP;
    private final LiveWorld world;
    private final Level level = make(Place.class);

    LiveProviders(LiveWorld world) {
        this.world = world;
    }

    /** The block beside the providers. */
    void beside(BlockEntity block) {
        ((Place) level).beside = block;
    }

    /** How much an earlier push left in the provider. */
    static long kept(PatternProviderLogic logic) throws Exception {
        long kept = 0L;
        for (GenericStack stack : list(logic, "sendList")) {
            kept += stack.amount();
        }
        return kept;
    }

    /** AE2's own try to hand on what an earlier push left, as at each of the provider's ticks. */
    static void send(PatternProviderLogic logic) throws Exception {
        java.lang.reflect.Method send = PatternProviderLogic.class.getDeclaredMethod("sendStacksOut");
        send.setAccessible(true);
        send.invoke(logic);
    }

    /** The level the providers stand in: all of it loaded, no block entity but what their caches find and the one set. */
    static class Place extends ServerLevel {
        private BlockEntity beside;

        private Place() {
            super(null, null, null, null, null, null, null, false, 0L, null, false, null);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return beside;
        }

        /** No air: the providers' caches find a target there. */
        @Override
        public BlockState getBlockState(BlockPos pos) {
            return Blocks.STONE.defaultBlockState();
        }

        @Override
        public boolean isLoaded(BlockPos pos) {
            return true;
        }

        @Override
        public ResourceKey<Level> dimension() {
            return Level.NETHER;
        }
    }

    /** A machine: takes what it has {@link #room} for, and shows what it {@link #got}. */
    static final class Machine implements PatternProviderTarget {
        long room;
        long got;

        Machine(long room) {
            this.room = room;
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            long taken = Math.min(amount, room);
            if (mode == Actionable.MODULATE) {
                room -= taken;
                got += taken;
            }
            return taken;
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            return got > 0L;
        }
    }

    /** What a fixture changes of one of AE2's providers. */
    record Provider(PatternProviderLogic logic, Machine machine, ConfigManager config, boolean[] online) {

        /** An earlier push's remainder waits in the provider. */
        void holds(GenericStack stack) throws Exception {
            list(logic, "sendList").add(stack);
            set(PatternProviderLogic.class, "sendDirection", logic, SIDE);
        }
    }

    /** AE2's provider of {@code pattern} at {@code pos}, below {@code machine}; null: below nothing. */
    Provider ae2(BlockPos pos, IPatternDetails pattern, Machine machine) throws Exception {
        return ae2(pos, pattern, machine, 0);
    }

    /** AE2's provider of {@code pattern} at {@code pos}, below a block with {@code target} for its adapter. */
    Provider over(BlockPos pos, IPatternDetails pattern, PatternProviderTarget target) throws Exception {
        Provider provider = ae2(pos, pattern, null);
        set(PatternProviderLogic.class, "targetCaches", provider.logic(), caches(target));
        return provider;
    }

    /** The same with a priority. */
    Provider ae2(BlockPos pos, IPatternDetails pattern, Machine machine, int priority) throws Exception {
        return ae2(pos, pattern, machine, priority, PatternProviderLogic.class);
    }

    /** The same of a class of its own. */
    Provider ae2(BlockPos pos, IPatternDetails pattern, Machine machine, int priority,
            Class<? extends PatternProviderLogic> type) throws Exception {
        PatternProviderBlockEntity block = block(pos);
        boolean[] online = {true};
        PatternProviderLogicHost host = proxy(PatternProviderLogicHost.class, (m, a) -> switch (m.getName()) {
            case "getBlockEntity" -> block;
            case "getTargets" -> EnumSet.of(SIDE);
            default -> null;
        });
        ConfigManager config = config();
        PatternProviderLogic logic = make(type);
        Set<AEKey> inputs = new HashSet<>();
        inputs.add(pattern.getInputs()[0].getPossibleInputs()[0].what());
        Map<String, Object> state = Map.of("host", host, "mainNode", node(online), "configManager", config, "patterns",
                new ArrayList<>(List.of(pattern)), "patternInputs", inputs, "sendList", new ArrayList<GenericStack>(),
                "redstoneState", YesNo.UNDECIDED, "patternInventory", new AppEngInternalInventory(null, 9), "targetCaches",
                caches(machine));
        for (Map.Entry<String, Object> field : state.entrySet()) {
            set(PatternProviderLogic.class, field.getKey(), logic, field.getValue());
        }
        set(PatternProviderLogic.class, "priority", logic, priority);
        world.provide(logic);
        return new Provider(logic, machine, config, online);
    }

    /** Advanced AE's provider of {@code pattern} at {@code pos}, below a block with {@code faces} (null: its default one). */
    ConfigManager advanced(BlockPos pos, IPatternDetails pattern, Function<Direction, PatternProviderTarget> faces)
            throws Exception {
        boolean[] online = {true};
        PatternProviderBlockEntity block = block(pos);
        AdvPatternProviderLogicHost host = proxy(AdvPatternProviderLogicHost.class, (m, a) -> switch (m.getName()) {
            case "getBlockEntity" -> block;
            case "getTargets" -> EnumSet.of(SIDE);
            default -> null;
        });
        ConfigManager config = config();
        FixtureAdvTargetCache cache = make(FixtureAdvTargetCache.class);
        cache.faces = faces;
        Object caches = Array.newInstance(FixtureAdvTargetCache.class.getSuperclass(), Direction.values().length);
        Array.set(caches, SIDE.get3DDataValue(), cache);
        AdvPatternProviderLogic logic = make(AdvPatternProviderLogic.class);
        Map<String, Object> state = Map.of("host", host, "mainNode", node(online), "configManager", config, "patterns",
                new ArrayList<>(List.of(pattern)), "patternInputs", new HashSet<AEKey>(), "sendList",
                new ArrayList<GenericStack>(), "redstoneState", YesNo.UNDECIDED, "targetCaches", caches);
        for (Map.Entry<String, Object> field : state.entrySet()) {
            set(AdvPatternProviderLogic.class, field.getKey(), logic, field.getValue());
        }
        placed(pos, logic);
        return config;
    }

    /** A provider of another mod at {@code pos}, which refuses every push and does not say why. */
    void foreign(BlockPos pos, IPatternDetails pattern) {
        ICraftingProvider provider = proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> List.of(pattern);
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy", "pushPattern" -> false;
            default -> throw new AssertionError(m.getName());
        });
        placed(pos, provider);
    }

    private void placed(BlockPos pos, ICraftingProvider provider) {
        Node node = make(Node.class);
        node.pos = pos;
        node.level = level;
        node.provider = provider;
        world.nodes.add(node);
        world.provide(provider);
    }

    /** A grid node in the world with a crafting provider. */
    static final class Node extends InWorldGridNode {
        private BlockPos pos;
        private Level level;
        private ICraftingProvider provider;

        private Node() {
            super(null, null, null, null, null);
        }

        @Override
        public <T extends IGridNodeService> T getService(Class<T> type) {
            return type.isInstance(provider) ? type.cast(provider) : null;
        }

        @Override
        public BlockPos getLocation() {
            return pos;
        }

        @Override
        public ServerLevel getLevel() {
            return (ServerLevel) level;
        }
    }

    private PatternProviderBlockEntity block(BlockPos pos) throws Exception {
        PatternProviderBlockEntity block = make(PatternProviderBlockEntity.class);
        set(BlockEntity.class, "level", block, level);
        set(BlockEntity.class, "worldPosition", block, pos);
        return block;
    }

    private IManagedGridNode node(boolean[] online) {
        IGridNode node = proxy(IGridNode.class, (m, a) -> switch (m.getName()) {
            case "getInWorldConnections" -> Map.of();
            case "getGrid" -> world.grid;
            default -> null;
        });
        return proxy(IManagedGridNode.class, (m, a) -> switch (m.getName()) {
            case "isActive", "isOnline", "isReady", "isPowered" -> online[0];
            case "getNode" -> node;
            case "getGrid" -> world.grid;
            case "ifPresent" -> false;
            default -> null;
        });
    }

    private static ConfigManager config() {
        ConfigManager config = new ConfigManager(() -> { });
        config.registerSetting(Settings.BLOCKING_MODE, YesNo.NO);
        config.registerSetting(Settings.PATTERN_ACCESS_TERMINAL, YesNo.YES);
        config.registerSetting(Settings.LOCK_CRAFTING_MODE, LockCraftingMode.NONE);
        return config;
    }

    private static Object caches(PatternProviderTarget machine) throws Exception {
        Object caches = Array.newInstance(FixtureTargetCache.class.getSuperclass(), Direction.values().length);
        FixtureTargetCache cache = make(FixtureTargetCache.class);
        cache.target = machine;
        Array.set(caches, SIDE.ordinal(), cache);
        return caches;
    }

    private static <T> T make(Class<T> type) {
        try {
            return UnsafeAllocator.INSTANCE.newInstance(type);
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<GenericStack> list(PatternProviderLogic logic, String name) throws Exception {
        Field field = PatternProviderLogic.class.getDeclaredField(name);
        field.setAccessible(true);
        return (List<GenericStack>) field.get(logic);
    }

    private static void set(Class<?> owner, String name, Object object, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }
}
