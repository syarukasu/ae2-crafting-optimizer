package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeService;
import appeng.api.networking.IGridVisitor;
import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AEColor;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.CrashReportCategory;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/**
 * A grid node whose only service is a storage watcher, for AE2's {@code StorageService.addNode}: AE2 makes the
 * watcher of its interests and hands it to the service ({@code updateWatcher}). A plain class, not a reflection proxy,
 * since a proxy initializes every class its methods name ({@code ServerLevel} among them), which needs a bootstrapped
 * registry.
 */
final class WatcherNode implements IGridNode {
    private final IStorageWatcherNode watcher;

    WatcherNode(IStorageWatcherNode watcher) {
        this.watcher = watcher;
    }

    @Override
    public <T extends IGridNodeService> T getService(Class<T> type) {
        return type == IStorageWatcherNode.class ? type.cast(watcher) : null;
    }

    private static AssertionError unused() {
        return new AssertionError("only the watcher service is asked for");
    }

    @Override
    public Object getOwner() {
        throw unused();
    }

    @Override
    public void beginVisit(IGridVisitor visitor) {
        throw unused();
    }

    @Override
    public IGrid getGrid() {
        throw unused();
    }

    @Override
    public ServerLevel getLevel() {
        throw unused();
    }

    @Override
    public Set<Direction> getConnectedSides() {
        throw unused();
    }

    @Override
    public Map<Direction, IGridConnection> getInWorldConnections() {
        throw unused();
    }

    @Override
    public List<IGridConnection> getConnections() {
        throw unused();
    }

    @Override
    public boolean hasGridBooted() {
        throw unused();
    }

    @Override
    public boolean isPowered() {
        throw unused();
    }

    @Override
    public boolean meetsChannelRequirements() {
        throw unused();
    }

    @Override
    public boolean hasFlag(GridFlags flag) {
        throw unused();
    }

    @Override
    public int getOwningPlayerId() {
        throw unused();
    }

    @Override
    public UUID getOwningPlayerProfileId() {
        throw unused();
    }

    @Override
    public double getIdlePowerUsage() {
        throw unused();
    }

    @Override
    public AEItemKey getVisualRepresentation() {
        throw unused();
    }

    @Override
    public AEColor getGridColor() {
        throw unused();
    }

    @Override
    public void fillCrashReportCategory(CrashReportCategory category) {
        throw unused();
    }

    @Override
    public int getMaxChannels() {
        throw unused();
    }

    @Override
    public int getUsedChannels() {
        throw unused();
    }
}
