package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.ISubMenuHost;
import appeng.api.storage.MEStorage;
import appeng.core.AEConfig;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.storage.NetworkStorage;
import appeng.menu.AEBaseMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.google.gson.internal.UnsafeAllocator;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.server.ServerLifecycleHooks;

/** AE2's confirm menu as a player has it open at a terminal of a {@link LiveWorld}, whose network others take from too. */
class LiveTerminal {
    /** What each item is worth, counted in the least of them: no craft changes the {@link #total}. */
    final Map<AEKey, Long> worth = new LinkedHashMap<>();
    final LiveWorld world = new LiveWorld();
    final CraftingCPUCluster cpu = world.cpu(7);
    final Queue<Runnable> server = new ConcurrentLinkedQueue<>();
    /** A thread that never runs: the server's while the test must not run the server's work itself. */
    private static final Thread ELSEWHERE = new Thread(() -> { }, "elsewhere");
    final Person player = UnsafeAllocator.INSTANCE.newInstance(Person.class);
    final CraftConfirmMenu menu = UnsafeAllocator.INSTANCE.newInstance(CraftConfirmMenu.class);
    /** How many times the menu went back to the terminal. */
    int left;
    /** The cells take nothing more. */
    boolean full;
    /** Nothing may be taken from the cells now. */
    boolean broken;
    /** Another mod's storage throws when this is taken from it. */
    AEKey poisoned;
    /** The worth of what others took. */
    long gone;
    private final MEStorage cells;

    LiveTerminal() throws Exception {
        ReturnStores.detach();
        cells = world.network;
        NetworkStorage network = new NetworkStorage();
        network.mount(0, new Cells());
        world.network = network;
        MinecraftServer running = ServerLifecycleHooks.getCurrentServer();
        set(BlockableEventLoop.class, "pendingRunnables", running, server);
        set(AEConfig.class, "instance", null, UnsafeAllocator.INSTANCE.newInstance(AEConfig.class));
        player.messages = new ArrayList<>();
        player.where = world.level;
        Inventory inventory = UnsafeAllocator.INSTANCE.newInstance(Inventory.class);
        set(Inventory.class, "player", inventory, player);
        LiveWorld.Core terminal = UnsafeAllocator.INSTANCE.newInstance(LiveWorld.Core.class);
        set(LiveWorld.Core.class, "node", terminal, world.node(terminal, null));
        set(AEBaseMenu.class, "playerInventory", menu, inventory);
        set(AEBaseMenu.class, "blockEntity", menu, terminal);
        set(AEBaseMenu.class, "mySrc", menu, new appeng.me.helpers.PlayerSource(player, terminal));
        set(CraftConfirmMenu.class, "host", menu, BigWorld.proxy(ISubMenuHost.class, (m, a) -> {
            left += "returnToMainMenu".equals(m.getName()) ? 1 : 0;
            return null;
        }));
        set(CraftConfirmMenu.class, "selectedCpu", menu, cpu);
    }

    /** What waits for the server thread is done here, one task at a time: what a task hands the server waits its turn. */
    final void serve() throws Exception {
        for (Runnable task = server.poll(); task != null; task = server.poll()) {
            queued(task::run);
        }
    }

    /** The player presses start: what that hands the server waits for the next {@link #serve}. */
    final void start() throws Exception {
        queued(menu::startJob);
    }

    /**
     * Runs {@code step} with no thread the server's, so that what it hands the server waits in the queue as the work of the
     * next tick does, however soon a planning ends: the test then changes the network before that work, as others would.
     */
    final void queued(Step step) throws Exception {
        MinecraftServer running = ServerLifecycleHooks.getCurrentServer();
        Field thread = field(MinecraftServer.class, "serverThread");
        Object own = thread.get(running);
        thread.set(running, ELSEWHERE);
        try {
            step.run();
        } finally {
            thread.set(running, own);
        }
    }

    /** A step of the test that may throw. */
    interface Step {
        void run() throws Exception;
    }

    /** Another order takes up to {@code amount} of {@code key}. */
    final long steal(AEKey key, long amount) {
        long got = world.network.extract(key, amount, Actionable.MODULATE, world.player);
        gone += got * worth.get(key);
        return got;
    }

    /** Everything in the cells, the store and with the thieves, by its worth. */
    final long total() {
        long sum = gone;
        for (Map.Entry<AEKey, Long> entry : worth.entrySet()) {
            BigInteger waits = ReturnStores.pending(entry.getKey());
            sum += entry.getValue() * (world.stock(entry.getKey()) + waits.longValueExact());
        }
        return sum;
    }

    final void nothingHeld(long total, String when) {
        check(ReturnStores.ids().length == 0, when + ": nothing is held, " + ReturnStores.ids().length + " entries");
        check(total() == total, when + ": every item is back, " + total() + " of " + total);
    }

    static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static void set(Class<?> owner, String name, Object object, Object value) throws Exception {
        field(owner, name).set(object, value);
    }

    /** The drives of the network. */
    private final class Cells implements MEStorage {
        @Override
        public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
            return full ? 0L : cells.insert(what, amount, mode, source);
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            check(!broken, "a plan all of whose items are held takes nothing from the cells");
            if (what.equals(poisoned)) {
                throw new IllegalStateException("another mod's storage");
            }
            return cells.extract(what, amount, mode, source);
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            cells.getAvailableStacks(out);
        }

        @Override
        public Component getDescription() {
            return Component.literal("cells");
        }
    }

    /** A player who remembers what they are told. */
    static final class Person extends Player {
        List<String> messages;
        private Level where;

        private Person() {
            super(null, null, 0F, null);
        }

        @Override
        public Level level() {
            return where;
        }

        @Override
        public Level getCommandSenderWorld() {
            return where;
        }

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(((TranslatableContents) message.getContents()).getKey());
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isCreative() {
            return false;
        }
    }
}
