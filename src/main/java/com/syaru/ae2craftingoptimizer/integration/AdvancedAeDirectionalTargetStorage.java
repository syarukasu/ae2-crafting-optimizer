package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.CompositeStorage;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublicationAccess;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalAdmission;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.network.chat.Component;

/** Uses the wrappers from one provider lookup. A stack read uses AE2's original composite. */
public final class AdvancedAeDirectionalTargetStorage implements MEStorage, MekanismPatternReceipt.Lanes {
    private final IdentityHashMap<AEKeyType, MEStorage> storages;
    private CompositeStorage aggregate;
    private boolean resolvedType;
    private AEKeyType lastType;
    private MEStorage lastStorage;
    private boolean previousResolved;
    private AEKeyType previousType;
    private MEStorage previousStorage;
    private boolean lanesExposed;

    public AdvancedAeDirectionalTargetStorage(IdentityHashMap<AEKeyType, MEStorage> storages) {
        this.storages = storages;
    }

    @Override public Map<AEKeyType, MEStorage> aco$receiptLanes() {
        if (aggregate != null) return null;
        lanesExposed = true;
        return storages;
    }

    @Override
    public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
        var current = aggregate;
        if (current != null) return current.insert(what, amount, mode, source);

        var storage = lane(what.getType());
        long inserted = storage == null ? 0 : storage.insert(what, amount, mode, source);
        // An insertion callback can trigger a read before it reports its result.
        if (inserted > 0 && mode == Actionable.MODULATE && aggregate != null
                && !(aggregate instanceof CompositeStoragePublicationAccess access
                        && access.aco$markSynchronousRebuild())) {
            aggregate = null;
        }
        return inserted;
    }

    public long simulateAdmission(AEKey what, long amount, IActionSource source) {
        var current = aggregate;
        if (current != null) return current.insert(what, amount, Actionable.SIMULATE, source);
        var storage = lane(what.getType());
        if (storage == null) return 0;
        long admitted = MekanismPatternReceipt.inspectLiveItemLane(storage, what, amount);
        if (admitted != MekanismPatternReceipt.USE_NATIVE_LANE) return admitted;
        if (storage.getClass().getName().equals(MekanismChemicalAdmission.FACADE)) {
            long chemical = MekanismChemicalAdmission.preview(storage, what, amount);
            if (chemical != MekanismChemicalAdmission.NATIVE) return chemical;
        }
        return storage.insert(what, amount, Actionable.SIMULATE, source);
    }

    private MEStorage lane(AEKeyType type) {
        if (lanesExposed) return storages.get(type);
        if (resolvedType && type == lastType) return lastStorage;
        // Item and chemical rows can alternate. Resolve both channels without evicting either.
        if (previousResolved && type == previousType) return previousStorage;
        previousResolved = resolvedType;
        previousType = lastType;
        previousStorage = lastStorage;
        lastType = type;
        lastStorage = storages.get(type);
        resolvedType = true;
        return lastStorage;
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
        return aggregate().extract(what, amount, mode, source);
    }

    @Override
    public boolean isPreferredStorageFor(AEKey what, IActionSource source) {
        return aggregate().isPreferredStorageFor(what, source);
    }

    @Override
    public KeyCounter getAvailableStacks() {
        return aggregate().getAvailableStacks();
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        aggregate().getAvailableStacks(out);
    }

    @Override
    public Component getDescription() {
        return aggregate().getDescription();
    }

    private CompositeStorage aggregate() {
        if (aggregate == null) aggregate = new CompositeStorage(storages);
        return aggregate;
    }
}
