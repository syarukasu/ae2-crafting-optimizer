package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.BigWorld.proxy;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.blockentity.crafting.CraftingBlockEntity;
import appeng.crafting.CraftingPlan;
import appeng.hooks.ticking.TickHandler;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.google.common.collect.ImmutableSet;
import com.google.gson.internal.UnsafeAllocator;
import com.syaru.ae2craftingoptimizer.api.KeyVariants;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.LiveRegistry;
import net.minecraftforge.server.ServerLifecycleHooks;

/**
 * AE2's own crafting service and crafting CPUs, as the running game has them (loaded with their mixins, {@code
 * live.LiveMixins}), on a grid of plain storage and energy: orders are submitted, ticked and ended by AE2's code, and
 * a machine gives a push's outputs back a tick later.
 */
final class LiveWorld {
    final Map<AEKey, Long> stock = new LinkedHashMap<>();
    final List<GenericStack> machine = new ArrayList<>();
    final List<CraftingCPUCluster> cpus = new ArrayList<>();
    final List<IPatternDetails> pushed = new ArrayList<>();
    /** Machines of other mods on the grid, by their class. */
    final Map<Object, Set<?>> machines = new HashMap<>();
    /** CPUs of other mods, each asked whether it is busy. */
    final List<BooleanSupplier> others = new ArrayList<>();
    final CraftingService service;
    final IGrid grid;
    final IActionSource player = proxy(IActionSource.class, (m, a) -> Optional.empty());
    private final Set<CraftingBlockEntity> cores = new java.util.LinkedHashSet<>();
    final Level level;
    /** What the grid's storage service gives as its inventory. */
    MEStorage network;
    /** What the grid's cached inventory shows beyond what there is. */
    final Map<AEKey, Long> phantom = new HashMap<>();
    double energyUsed;
    /** The network has no power. */
    boolean dark;
    /** The grid nodes that stand in the world. */
    final List<IGridNode> nodes = new ArrayList<>();
    private int made;

    /** The key types a tracker counts, as AE2's registry lists them. */
    private static void keyTypes() throws Exception {
        LiveRegistry<AEKeyType> registry = LiveRegistry.of(
                List.of(AEKeyType.items(), BigWorld.ITEMS, BigWorld.FLUIDS), AEKeyType::getId);
        set(Class.forName("appeng.api.stacks.AEKeyTypesInternal"), "registry", null, (Supplier<?>) () -> registry);
    }

    /** A level of a running server, whose thread is this one. */
    private static Level level() throws Exception {
        MinecraftServer running = ServerLifecycleHooks.getCurrentServer();
        MinecraftServer server = running != null ? running : UnsafeAllocator.INSTANCE.newInstance(DedicatedServer.class);
        ServerLevel level = UnsafeAllocator.INSTANCE.newInstance(ServerLevel.class);
        set(MinecraftServer.class, "serverThread", server, Thread.currentThread());
        set(MinecraftServer.class, "levels", server, Map.of(Level.OVERWORLD, level));
        set(ServerLevel.class, "server", level, server);
        set(ServerLifecycleHooks.class, "currentServer", null, server);
        return level;
    }

    private static void set(Class<?> owner, String name, Object object, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    LiveWorld() throws Exception {
        keyTypes();
        KeyVariants.install(new TearCards.Rules());
        level = level();
        MEStorage inventory = proxy(MEStorage.class, (m, a) -> switch (m.getName()) {
            case "insert" -> insert((AEKey) a[0], (Long) a[1], (Actionable) a[2]);
            case "extract" -> extract((AEKey) a[0], (Long) a[1], (Actionable) a[2]);
            case "getAvailableStacks" -> list(a == null ? new KeyCounter() : (KeyCounter) a[0]);
            default -> throw new AssertionError(m.getName());
        });
        network = inventory;
        IStorageService storage = proxy(IStorageService.class,
                (m, a) -> switch (m.getName()) {
                    case "getInventory" -> network;
                    case "getCachedInventory" -> {
                        KeyCounter shown = list(new KeyCounter());
                        phantom.forEach(shown::add);
                        yield shown;
                    }
                    default -> null;
                });
        IEnergyService energy = proxy(IEnergyService.class, (m, a) -> {
            energyUsed += a[1] == Actionable.MODULATE ? (Double) a[0] : 0;
            return dark ? 0.0 : a[0];
        });
        CraftingService[] made = new CraftingService[1];
        grid = proxy(IGrid.class, (m, a) -> switch (m.getName()) {
            case "getCraftingService" -> made[0];
            case "getStorageService" -> storage;
            case "getEnergyService" -> energy;
            case "getMachines" -> a[0] == CraftingBlockEntity.class ? cores : machines.getOrDefault(a[0], Set.of());
            case "postEvent", "getPivot" -> null;
            case "getMachineClasses" -> List.of();
            case "getNodes" -> nodes;
            case "getService" -> null;
            default -> throw new AssertionError(m.getName());
        });
        service = new CraftingService(grid, storage, energy);
        // AE2 keeps its CPUs in no order; the fixtures compare two runs of it.
        set(CraftingService.class, "craftingCPUClusters", service, new LinkedHashSet<>());
        made[0] = service;
    }

    /** A CPU of its own on the grid, with {@code coprocessors}. */
    CraftingCPUCluster cpu(int coprocessors) throws Exception {
        CraftingCPUCluster cluster = new CraftingCPUCluster(BlockPos.ZERO, BlockPos.ZERO);
        Core core = UnsafeAllocator.INSTANCE.newInstance(Core.class);
        core.node = node(core, null);
        core.where = level;
        core.threads = Math.min(coprocessors, 16);
        core.cpu = cluster;
        Method add = CraftingCPUCluster.class.getDeclaredMethod("addBlockEntity", CraftingBlockEntity.class);
        add.setAccessible(true);
        add.invoke(cluster, core);
        set(CraftingCPUCluster.class, "accelerator", cluster, coprocessors);
        cores.add(core);
        cpus.add(cluster);
        service.addNode(core.node, null);
        return cluster;
    }

    /** A provider of {@code patterns} that takes every push whole. */
    void provide(IPatternDetails... patterns) {
        provide(proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> List.of(patterns);
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy" -> false;
            case "pushPattern" -> take((IPatternDetails) a[0], true);
            default -> throw new AssertionError(m.getName());
        }));
    }

    void provide(ICraftingProvider provider) {
        service.addNode(node(this, provider), null);
    }

    /** A push taken whole; the machine gives its outputs back a tick later, or never. */
    boolean take(IPatternDetails details, boolean gives) {
        pushed.add(details);
        machine.addAll(gives ? List.of(details.getOutputs()) : List.of());
        return true;
    }

    IGridNode node(Object owner, ICraftingProvider provider) {
        int id = made++;
        return proxy(IGridNode.class, (m, a) -> switch (m.getName()) {
            case "getOwner" -> owner;
            case "getService" -> a[0] == ICraftingProvider.class ? provider : null;
            case "getGrid" -> grid;
            case "isActive", "isOnline", "isPowered", "meetsChannelRequirements" -> true;
            case "toString" -> "node " + id;
            default -> throw new AssertionError(m.getName());
        });
    }

    ICraftingSubmitResult submit(ICraftingPlan plan, ICraftingRequester requester, CraftingCPUCluster cpu) {
        return service.submitJob(plan, requester, cpu, false, player);
    }

    /** AE2's plan of {@code crafts} for {@code amount} of {@code what}, {@code used} taken from storage. */
    static CraftingPlan plan(AEKey what, long amount, Map<AEKey, Long> used, Map<IPatternDetails, Long> crafts) {
        KeyCounter items = new KeyCounter();
        used.forEach(items::add);
        return new CraftingPlan(new GenericStack(what, amount), 0L, false, false, items, new KeyCounter(),
                new KeyCounter(), crafts);
    }

    /** One server tick: the machine's outputs come back, then the crafting service ticks. */
    void tick() throws Exception {
        Field counter = TickHandler.class.getDeclaredField("tickCounter");
        counter.setAccessible(true);
        counter.setLong(TickHandler.instance(), counter.getLong(TickHandler.instance()) + 1L);
        List<GenericStack> out = List.copyOf(machine);
        machine.clear();
        for (GenericStack stack : out) {
            insert(stack.what(), stack.amount(), Actionable.MODULATE);
        }
        service.onServerEndTick();
    }

    /** Ticks until no CPU is busy, {@code most} ticks at most; whether all are idle. */
    boolean run(int most) throws Exception {
        for (int i = 0; i < most; i++) {
            tick();
            if (cpus.stream().noneMatch(CraftingCPUCluster::isBusy)
                    && others.stream().noneMatch(BooleanSupplier::getAsBoolean) && machine.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** As AE2's network: the CPUs first, then the cells. */
    long insert(AEKey key, long amount, Actionable mode) {
        long taken = service.insertIntoCpus(key, amount, mode);
        if (mode == Actionable.MODULATE) {
            stock.merge(key, amount - taken, Long::sum);
        }
        return amount;
    }

    private long extract(AEKey key, long amount, Actionable mode) {
        long taken = Math.min(stock.getOrDefault(key, 0L), amount);
        if (mode == Actionable.MODULATE) {
            stock.merge(key, -taken, Long::sum);
        }
        return taken;
    }

    private KeyCounter list(KeyCounter out) {
        stock.forEach((key, amount) -> out.add(key, amount));
        out.removeZeros();
        return out;
    }

    long stock(AEKey key) {
        return stock.getOrDefault(key, 0L);
    }

    /** The CPU's core block, as far as its cluster asks it. */
    static final class Core extends CraftingBlockEntity {
        private IGridNode node;
        private Level where;
        private int threads;
        private CraftingCPUCluster cpu;

        private Core() {
            super(null, null, null);
        }

        @Override
        public IGridNode getActionableNode() {
            return node;
        }

        @Override
        public CraftingCPUCluster getCluster() {
            return cpu;
        }

        @Override
        public Level getLevel() {
            return where;
        }

        @Override
        public boolean isCoreBlock() {
            return true;
        }

        @Override
        public void setCoreBlock(boolean core) {
            // The fixture's CPU has the one block.
        }

        @Override
        public void saveChanges() {
            // Nothing is saved to a chunk.
        }

        @Override
        public long getStorageBytes() {
            return 1L << 40;
        }

        @Override
        public int getAcceleratorThreads() {
            return threads;
        }
    }
}
