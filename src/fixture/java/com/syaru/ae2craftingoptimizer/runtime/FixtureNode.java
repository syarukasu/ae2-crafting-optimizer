package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeService;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AEColor;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * A provider's grid node in the fixtures: only {@link #isActive} answers. A plain class, not a reflection proxy, since
 * a proxy initializes every class its methods name ({@code Level} among them), which needs a bootstrapped registry.
 */
final class FixtureNode implements IManagedGridNode {
    private final BooleanSupplier active;

    FixtureNode(BooleanSupplier active) {
        this.active = active;
    }

    @Override
    public boolean isActive() {
        return active.getAsBoolean();
    }

    private static AssertionError unused() {
        return new AssertionError("the fixture classifies lanes itself");
    }

    @Override
    public void destroy() {
        throw unused();
    }

    @Override
    public void create(Level level, BlockPos pos) {
        throw unused();
    }

    @Override
    public void loadFromNBT(CompoundTag tag) {
        throw unused();
    }

    @Override
    public void saveToNBT(CompoundTag tag) {
        throw unused();
    }

    @Override
    public IManagedGridNode setFlags(GridFlags... flags) {
        throw unused();
    }

    @Override
    public IManagedGridNode setExposedOnSides(Set<Direction> sides) {
        throw unused();
    }

    @Override
    public IManagedGridNode setIdlePowerUsage(double usage) {
        throw unused();
    }

    @Override
    public IManagedGridNode setVisualRepresentation(AEItemKey key) {
        throw unused();
    }

    @Override
    public IManagedGridNode setInWorldNode(boolean inWorld) {
        throw unused();
    }

    @Override
    public IManagedGridNode setTagName(String name) {
        throw unused();
    }

    @Override
    public IManagedGridNode setGridColor(AEColor color) {
        throw unused();
    }

    @Override
    public <T extends IGridNodeService> IManagedGridNode addService(Class<T> type, T service) {
        throw unused();
    }

    @Override
    public boolean isReady() {
        throw unused();
    }

    @Override
    public boolean isOnline() {
        throw unused();
    }

    @Override
    public boolean isPowered() {
        throw unused();
    }

    @Override
    public boolean hasGridBooted() {
        throw unused();
    }

    @Override
    public void setOwningPlayerId(int id) {
        throw unused();
    }

    @Override
    public void setOwningPlayer(Player player) {
        throw unused();
    }

    @Override
    public IGridNode getNode() {
        throw unused();
    }
}
