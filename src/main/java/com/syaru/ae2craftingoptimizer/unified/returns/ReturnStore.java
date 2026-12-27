package com.syaru.ae2craftingoptimizer.unified.returns;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.InWorldGridNode;
import appeng.me.cluster.IAEMultiBlock;
import com.syaru.ae2craftingoptimizer.unified.codec.UnifiedStorage;
import com.syaru.ae2craftingoptimizer.unified.exec.JobPlace;
import com.syaru.ae2craftingoptimizer.unified.exec.SinkContext;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Items an ended job could not store, saved with the world ({@code data/aco_returns.dat}): a finished
 * or cancelled job, or a CPU broken while its network was full, moves what is left here at once, so
 * the CPU is free in the same tick and nothing is lost or dropped. Every {@link #RETRY_PERIOD} ticks an
 * entry is offered to its grid again, but only when that grid's storage changed since the last try;
 * {@code /aco returns} lists the entries and returns one into a grid the player names.
 */
public final class ReturnStore extends SavedData {
    /** Ticks between automatic returns. */
    static final int RETRY_PERIOD = 100;
    static final int MAX_POSITIONS = 8;
    private static final String NAME = "aco_returns";
    private static final int MAX_NODES = 512;
    private final Int2ObjectLinkedOpenHashMap<ReturnEntry> entries = new Int2ObjectLinkedOpenHashMap<>();
    private MinecraftServer server;
    private int nextId = 1;

    /** The server's store, saved with the overworld. */
    static ReturnStore of(MinecraftServer started) {
        ReturnStore store = started.overworld().getDataStorage().computeIfAbsent(ReturnStore::load,
                ReturnStore::new, NAME);
        store.server = started;
        return store;
    }

    /** Moves {@code leftovers} of a job on {@code grid} here; they are empty afterwards. */
    void stash(IGrid grid, Level level, BigCountTable leftovers) {
        if (leftovers.nonZeroCount() == 0) {
            return;
        }
        ReturnEntry entry = add(grid, level);
        leftovers.forEachNonZero(id -> entry.items().setExact(id, leftovers.getBig(id)));
        leftovers.clearAll();
    }

    private ReturnEntry add(IGrid grid, Level level) {
        ReturnEntry entry = level == null ? new ReturnEntry(nextId++, Level.OVERWORLD, new long[0])
                : new ReturnEntry(nextId++, level.dimension(), positions(grid));
        entries.put(entry.id(), entry);
        setDirty();
        return entry;
    }

    /** An empty entry for what {@code holder} takes out of {@code grid}: saved like any other, returned once released. */
    ReturnEntry hold(IGrid grid, Level level, HeldStock holder) {
        ReturnEntry entry = add(grid, level);
        entry.holder(holder);
        return entry;
    }

    /** The items of a held {@code entry} go back into {@code grid}, what it does not take as any other return. */
    void release(ReturnEntry entry, IGrid grid) {
        if (entry.held()) {
            entry.holder(null);
            offer(entry, grid);
        }
    }

    /** Up to {@link #MAX_POSITIONS} blocks of {@code grid} that are not crafting CPUs. */
    private static long[] positions(IGrid grid) {
        LongArrayList found = new LongArrayList();
        int seen = 0;
        for (IGridNode node : grid == null ? ObjectArrayList.<IGridNode>of() : grid.getNodes()) {
            if (found.size() >= MAX_POSITIONS || ++seen > MAX_NODES) {
                break;
            }
            add(found, location(node));
        }
        return found.toLongArray();
    }

    private static void add(LongArrayList found, long pos) {
        if (pos != Long.MIN_VALUE && !found.contains(pos)) {
            found.add(pos);
        }
    }

    /** The block of an in-world node outside any crafting CPU, or {@link Long#MIN_VALUE}. */
    private static long location(IGridNode node) {
        boolean onCpu = node.getOwner() instanceof IAEMultiBlock<?> block
                && JobPlace.of(block.getCluster()) != null;
        return node instanceof InWorldGridNode placed && !onCpu ? placed.getLocation().asLong() : Long.MIN_VALUE;
    }

    Collection<ReturnEntry> entries() {
        return entries.values();
    }

    /** Every {@link #RETRY_PERIOD} ticks: each entry whose grid's storage changed since its last try. */
    void retry(long serverTick) {
        if (server == null || serverTick % RETRY_PERIOD != 0 || entries.isEmpty()) {
            return;
        }
        for (ReturnEntry entry : new ObjectArrayList<>(entries.values())) {
            if (!entry.held()) {
                retry(entry, server, serverTick);
            }
        }
    }

    private void retry(ReturnEntry entry, MinecraftServer running, long serverTick) {
        ServerLevel level = running.getLevel(entry.dimension());
        IGrid grid = level == null ? null : gridOf(level, entry.positions());
        if (grid != null && !entry.triedAt(SinkContext.storageVersion(grid, serverTick))) {
            offer(entry, grid);
            entry.tried(SinkContext.storageVersion(grid, serverTick));
        }
    }

    private static IGrid gridOf(ServerLevel level, long[] positions) {
        for (long packed : positions) {
            BlockPos pos = BlockPos.of(packed);
            IGrid grid = level.isLoaded(pos) ? GridLookup.at(level, pos) : null;
            if (grid != null) {
                return grid;
            }
        }
        return null;
    }

    /**
     * Returns entry {@code id} into {@code grid} (a player's {@code /aco returns claim}); what the grid
     * does not take stays, now aimed at the grid at {@code pos}. Returns the entry, or null if none (or one still held).
     */
    public ReturnEntry claim(int id, IGrid grid, ResourceKey<Level> level, BlockPos pos) {
        ReturnEntry entry = entries.get(id);
        if (entry == null || entry.held()) {
            return null;
        }
        entry.retarget(level, pos);
        offer(entry, grid);
        return entry;
    }

    /** Stores what {@code grid} takes, {@link UnifiedStorage#MAX_CALLS} long calls per key at most. */
    void offer(ReturnEntry entry, IGrid grid) {
        IActionSource src = IActionSource.empty();
        MEStorage inventory = grid.getStorageService().getInventory();
        BigCountTable items = entry.items();
        items.forEachNonZero(id -> {
            AEKey key = KeyIndex.GLOBAL.keyOf(id);
            if (key != null) {
                items.setExact(id, UnifiedStorage.insert(inventory, key, items.getBig(id), src));
            }
        });
        if (items.nonZeroCount() == 0) {
            entries.remove(entry.id());
        }
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (ReturnEntry entry : entries.values()) {
            list.add(entry.write());
        }
        tag.put("entries", list);
        tag.putInt("next", nextId);
        return tag;
    }

    private static ReturnStore load(CompoundTag tag) {
        ReturnStore store = new ReturnStore();
        for (Tag element : tag.getList("entries", Tag.TAG_COMPOUND)) {
            ReturnEntry entry = ReturnEntry.read((CompoundTag) element);
            if (entry.items().nonZeroCount() > 0) {
                store.entries.put(entry.id(), entry);
            }
        }
        store.nextId = Math.max(1, tag.getInt("next"));
        return store;
    }
}
