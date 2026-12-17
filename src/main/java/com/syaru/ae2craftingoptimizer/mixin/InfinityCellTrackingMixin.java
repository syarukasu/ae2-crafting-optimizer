package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.extendedae_plus.util.storage.InfinityDataStorage;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import com.syaru.ae2craftingoptimizer.runtime.InfinityData;
import com.syaru.ae2craftingoptimizer.runtime.InfinityStores;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCellState;
import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M3: ExtendedAE Plus 1.6.4 infinity cells journal the keys their MODULATE insert and extract moved,
 * and keep the {@code InfinityDataStorage} their UUID resolves to. The cell's own lookup
 * ({@code getExistingCellStorage}) runs again only when the registry generation, the stack's tag object, or
 * the cell's own UUID changed, or when the cell moved a key while it held no storage.
 * The rows are read through {@link InfinityData}.
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory", remap = false)
public abstract class InfinityCellTrackingMixin implements TrackedCell, InfinityCellView {
    @Shadow
    @Final
    private ItemStack self;

    @Unique
    private final TrackedCellState aco$state = new TrackedCellState();
    @Unique
    private InfinityDataStorage aco$data;
    @Unique
    private CompoundTag aco$dataTag;
    @Unique
    private long aco$dataGeneration = InfinityStores.UNSEEN;

    @Shadow
    protected abstract InfinityDataStorage getExistingCellStorage();

    @Unique
    private InfinityDataStorage aco$storage() {
        long generation = InfinityStores.generation();
        CompoundTag tag = self.getTag();
        if (aco$dataGeneration != generation || aco$dataTag != tag) {
            aco$data = getExistingCellStorage();
            aco$dataGeneration = generation;
            aco$dataTag = tag;
        }
        return aco$data;
    }

    @Override
    public TrackedCellState aco$trackState() {
        return aco$state;
    }

    @Override
    public long aco$listedAmount(AEKey key) {
        return InfinityData.listed(aco$storage(), key);
    }

    @Override
    public long aco$listInto(long listed, AEKey key) {
        return InfinityData.listInto(listed, aco$storage(), key);
    }

    @Override
    public Object aco$storeIdentity() {
        InfinityDataStorage data = aco$storage();
        return data == null ? this : data;
    }

    @Override
    public boolean aco$holds(AEKey key) {
        return InfinityData.holds(aco$storage(), key);
    }

    @Override
    public BigInteger aco$exactAmount(AEKey key) {
        return InfinityData.exact(aco$storage(), key);
    }

    @Override
    public Map<AEKey, BigInteger> aco$uncachedRows() {
        return InfinityData.rows(getExistingCellStorage());
    }

    @Inject(method = {"insert", "extract"}, at = @At("RETURN"), require = 2)
    private void aco$moved(AEKey what, long amount, Actionable mode, IActionSource source,
            CallbackInfoReturnable<Long> cir) {
        if (mode == Actionable.MODULATE && cir.getReturnValue() > 0) {
            aco$lookAgainIfEmpty();
            aco$state.onMutation(what);
        }
    }

    /**
     * The cell creates its storage with its first move, and no registry write told the generation.
     */
    @Unique
    private void aco$lookAgainIfEmpty() {
        if (aco$data == null) {
            aco$dataGeneration = InfinityStores.UNSEEN;
        }
    }

    /** The cell removes its own UUID: the cached storage is dropped before anything reads it. */
    @Inject(method = "clearCellData", at = @At("HEAD"), require = 1)
    private void aco$uuidCleared(CallbackInfo ci) {
        aco$dataGeneration = InfinityStores.UNSEEN;
    }

    /** The cell writes a new UUID: the cached storage is dropped before anything reads it. */
    @Inject(method = "assignNewUUID", at = @At("HEAD"), require = 1)
    private void aco$uuidAssigned(CallbackInfoReturnable<UUID> cir) {
        aco$dataGeneration = InfinityStores.UNSEEN;
    }
}
