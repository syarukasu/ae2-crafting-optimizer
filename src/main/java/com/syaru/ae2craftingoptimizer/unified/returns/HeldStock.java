package com.syaru.ae2craftingoptimizer.unified.returns;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/**
 * Items taken out of a grid's network for an order that is about to start, so that nothing else takes them while the
 * order is planned again. They are an entry of the {@link ReturnStore} from the first one on: a server that stops, or a
 * holder that is forgotten, leaves them there and they go back to the grid as any other return does. The order's submit
 * finds them in the network, where they are mounted for that one call ({@link #mount}), so that whichever CPU runs the
 * order draws them as AE2 draws a job's items. Server thread only.
 */
public final class HeldStock implements MEStorage {
    private final IGrid grid;
    private final IActionSource source;
    private final ReturnStore store;
    private final ReturnEntry entry;

    /** Holds nothing yet: items of {@code grid}, whose blocks are in {@code level}, taken as {@code source}. */
    public HeldStock(IGrid grid, Level level, IActionSource source) {
        this.grid = grid;
        this.source = source;
        this.store = ReturnStores.active();
        this.entry = store.hold(grid, level, this);
    }

    /** How much of {@code key} is held. */
    public long amount(AEKey key) {
        int id = KeyIndex.GLOBAL.lookup(key);
        return id < 0 ? 0L : entry.items().getLongClamped(id);
    }

    /**
     * Takes what is not held yet of {@code amount} out of the network; whether all of it is held then. AE2 reads its stock once
     * a tick at most: it reads it anew after this, so that a planning in the same tick does not find there what is held.
     */
    public boolean take(AEKey key, long amount) {
        long missing = amount - amount(key);
        if (missing <= 0L) {
            return true;
        }
        long got = grid.getStorageService().getInventory().extract(key, missing, Actionable.MODULATE, source);
        if (got > 0L) {
            entry.items().addLong(KeyIndex.GLOBAL.idOf(key), got);
            store.setDirty();
            grid.getStorageService().invalidateCache();
        }
        return got >= missing;
    }

    /**
     * Takes what is not held yet of {@code used} out of the network; the keys not all of which is held then, each with what
     * is. At most a long of a key can be held: one {@code used} lists more of is among them.
     */
    public Object2LongMap<AEKey> takeAll(BigCounter used) {
        Object2LongOpenHashMap<AEKey> lacking = new Object2LongOpenHashMap<>();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : used.entries()) {
            AEKey key = entry.getKey();
            long most = AmountMath.minBigAndLong(entry.getValue(), Long.MAX_VALUE);
            if (!take(key, most) || entry.getValue().bitLength() >= Long.SIZE) {
                lacking.put(key, amount(key));
            }
        }
        return lacking;
    }

    /** Gives {@code to} each held key and its amount. */
    public void forEach(BiConsumer<AEKey, BigInteger> to) {
        BigCountTable items = entry.items();
        items.forEachNonZero(id -> to.accept(KeyIndex.GLOBAL.keyOf(id), items.getBig(id)));
    }

    /** The end of the hold: the network gets everything back, and what it does not store waits in the store. */
    public void giveBack() {
        store.release(entry, grid);
    }

    /** {@code submit} with the held items in the network; what it leaves of them goes back, however it ends. */
    public <T> T spend(Supplier<T> submit) {
        try (Mount ignored = mount()) {
            return submit.get();
        } finally {
            giveBack();
        }
    }

    /**
     * Shows the held items to the network, first to be taken, until the result is closed. A network that is not AE2's own
     * takes no mounts: it gets the items back at once instead.
     */
    private Mount mount() {
        if (grid.getStorageService().getInventory() instanceof NetworkStorage network) {
            network.mount(Integer.MIN_VALUE, this);
            return () -> network.unmount(this);
        }
        giveBack();
        return () -> { };
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode, IActionSource by) {
        long taken = Math.min(amount(what), amount);
        if (taken > 0L && mode == Actionable.MODULATE) {
            entry.items().subtractUpToLong(KeyIndex.GLOBAL.idOf(what), taken);
            store.setDirty();
        }
        return taken;
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        BigCountTable items = entry.items();
        items.forEachNonZero(id -> out.add(KeyIndex.GLOBAL.keyOf(id), items.getLongClamped(id)));
    }

    @Override
    public Component getDescription() {
        return Component.literal("ACO");
    }

    /** The held items as part of the network, until closed. */
    @FunctionalInterface
    private interface Mount extends AutoCloseable {
        @Override
        void close();
    }
}